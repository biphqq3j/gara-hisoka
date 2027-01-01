// Read-only, manual one-to-one history. No network or attachment fetches.
use anyhow::{ensure, Result};
use presage::{
    libsignal_service::{content::ContentBody, protocol::ServiceId},
    manager::Registered,
    store::{ContentsStore, MessagesQueryParams, StateStore, Thread},
};
use presage_store_sqlite::SqliteStore;
use std::collections::{HashMap, HashSet, VecDeque};

pub struct Person {
    pub id: ServiceId,
    pub alias: Option<ServiceId>,
    pub name: String,
    pub number: String,
}
impl Person {
    pub fn includes(&self, id: ServiceId) -> bool {
        self.id == id || self.alias == Some(id)
    }
}

pub async fn owner(db: &SqliteStore) -> Result<(ServiceId, ServiceId)> {
    let reg = db
        .load_registration_data()
        .await?
        .ok_or_else(|| anyhow::anyhow!("registration"))?;
    ensure!(reg.device_name.is_none());
    Ok((reg.service_ids.aci().into(), reg.service_ids.pni().into()))
}

pub async fn available(db: &SqliteStore, peer: ServiceId) -> Result<bool> {
    let thread = Thread::Contact(peer);
    Ok(!db.is_blocked(&thread).await?
        && db.expire_timer(&thread).await?.is_none_or(|(t, _)| t == 0))
}

pub async fn people(db: &SqliteStore) -> Result<Vec<Person>> {
    let (me, mypni) = owner(db).await?;
    let entries = db
        .hisoka_dialogs(&me.service_id_string(), &mypni.service_id_string())
        .await?;
    let mut ids = Vec::new();
    let mut links: HashMap<ServiceId, HashSet<ServiceId>> = HashMap::new();
    for (address, proof, _) in entries {
        let Some(id) = ServiceId::parse_from_service_id_string(&address) else {
            continue;
        };
        if id == me || id == mypni {
            continue;
        }
        ids.push(id);
        // Never join by name or by a number in the phonebook. Use only a
        // verified PNI signature, and only if the association is unambiguous.
        if let (ServiceId::Aci(_), Some(pni @ ServiceId::Pni(_))) = (
            id,
            proof
                .as_deref()
                .and_then(ServiceId::parse_from_service_id_string),
        ) {
            if pni != mypni {
                links.entry(id).or_default().insert(pni);
                links.entry(pni).or_default().insert(id);
            }
        }
    }
    let book: HashMap<_, _> = crate::directory::load(db)
        .await?
        .into_iter()
        .map(|(n, (name, id))| (id, (name, n)))
        .collect();
    let mut seen = HashSet::new();
    let mut result = Vec::new();
    for id in ids {
        let linked = links
            .get(&id)
            .filter(|s| s.len() == 1)
            .and_then(|s| s.iter().next())
            .copied()
            .filter(|key| links.get(key).is_some_and(|s| s.len() == 1));
        let (id, alias) = match (id, linked) {
            (ServiceId::Pni(_), Some(aci)) => (aci, Some(id)),
            _ => (id, linked),
        };
        if !seen.insert(id) || !available(db, id).await? {
            continue;
        }
        if let Some(other) = alias {
            if !available(db, other).await? {
                continue;
            }
        }
        let (mut name, mut number) = book
            .get(&id.service_id_string())
            .or_else(|| alias.and_then(|a| book.get(&a.service_id_string())))
            .cloned()
            .unwrap_or_default();
        if let Some(contact) = db.contact_by_id(&id).await? {
            if name.is_empty() {
                name = contact.name;
            }
            if number.is_empty() {
                number = contact
                    .phone_number
                    .map(|n| n.to_string())
                    .unwrap_or_default();
            }
        }
        result.push(Person {
            id,
            alias,
            name,
            number,
        });
    }
    Ok(result)
}

pub struct Line {
    pub timestamp: i64,
    pub outgoing: bool,
    pub body: String,
    pub attachments: usize,
}
struct Cursor {
    peer: ServiceId,
    next: u64,
    done: bool,
    rows: VecDeque<Line>,
}
impl Cursor {
    async fn fill(&mut self, db: &SqliteStore, me: ServiceId, pni: ServiceId) -> Result<()> {
        const PAGE: u64 = 32;
        while self.rows.is_empty() && !self.done {
            let params = MessagesQueryParams::from(self.next..)
                .ascending()
                .limit(PAGE);
            let mut count = 0;
            for row in db.messages(&Thread::Contact(self.peer), params).await? {
                let msg = row?;
                let m = msg.metadata;
                let timestamp = m.client_timestamp.timestamp_millis();
                let ts = u64::try_from(timestamp)?;
                ensure!(ts >= self.next);
                self.next = ts + 1;
                count += 1;
                if m.was_plaintext {
                    continue;
                }
                let outgoing =
                    m.sender == me && m.destination == self.peer && u8::from(m.sender_device) == 1;
                let incoming = m.sender == self.peer
                    && matches!(m.sender, ServiceId::Aci(_))
                    && (m.destination == me || m.destination == pni);
                if !outgoing && !incoming {
                    continue;
                }
                if let ContentBody::DataMessage(data) = msg.body {
                    if Registered::supported_message(&data) {
                        self.rows.push_back(Line {
                            timestamp,
                            outgoing,
                            body: data.body.unwrap_or_default(),
                            attachments: data.attachments.len(),
                        });
                    }
                }
            }
            self.done = count < PAGE;
            tokio::task::yield_now().await;
        }
        Ok(())
    }
}

pub async fn export(
    db: &SqliteStore,
    person: &Person,
    mut write: impl FnMut(Line) -> Result<()>,
) -> Result<i32> {
    let (me, pni) = owner(db).await?;
    let mut cursors = Vec::new();
    for peer in std::iter::once(person.id).chain(person.alias) {
        ensure!(peer != me && peer != pni && available(db, peer).await?);
        cursors.push(Cursor {
            peer,
            next: 0,
            done: false,
            rows: VecDeque::new(),
        });
    }
    let mut total = 0i32;
    loop {
        for c in &mut cursors {
            c.fill(db, me, pni).await?;
        }
        let Some(c) = cursors
            .iter_mut()
            .filter(|c| !c.rows.is_empty())
            .min_by_key(|c| c.rows[0].timestamp)
        else {
            break;
        };
        write(c.rows.pop_front().unwrap())?;
        total = total
            .checked_add(1)
            .ok_or_else(|| anyhow::anyhow!("count"))?;
    }
    Ok(total)
}
