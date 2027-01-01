use super::manual::{self, Incoming};
use super::{registration, storage};
use anyhow::ensure;
use anyhow::Result;
use futures::channel::oneshot;
use jni::objects::{JByteArray, JValue};
use jni::{
    objects::{JObject, JString},
    JNIEnv,
};
use presage::store::Store;
use presage::{
    libsignal_service::protocol::ServiceId,
    store::{ContentsStore, MessagesQueryParams, StateStore, Thread},
};
use presage_store_sqlite::SqliteStore;
use std::{
    sync::{
        atomic::{AtomicI64, Ordering},
        Mutex,
    },
    time::Duration,
};

static CURRENT: Mutex<Option<(i64, oneshot::Sender<()>)>> = Mutex::new(None);
static CANCELLED: AtomicI64 = AtomicI64::new(0);

#[no_mangle]
pub extern "system" fn Java_com_github_biphqq3j_gara_1hisoka_Manual_cancel(_: JNIEnv, _: JObject, id: i64) {
    CANCELLED.fetch_max(id, Ordering::SeqCst);
    if let Ok(mut guard) = CURRENT.lock() {
        if guard.as_ref().is_some_and(|(n, _)| *n == id) {
            if let Some((_, tx)) = guard.take() {
                let _ = tx.send(());
            }
        }
    }
}

async fn inbox(db: &SqliteStore) -> Result<Vec<(String, Incoming)>> {
    let reg = db
        .load_registration_data()
        .await?
        .ok_or_else(|| anyhow::anyhow!("unlinked"))?;
    ensure!(reg.device_name.is_none());
    let me = ServiceId::Aci(reg.service_ids.aci());
    let pni = ServiceId::Pni(reg.service_ids.pni());
    let names = aliases(db).await?;
    let mut items = Vec::new();
    for c in db.contacts().await? {
        let c = c?;
        if c.expire_timer != 0 {
            continue;
        }
        let peer = ServiceId::Aci(c.uuid.into());
        if peer == me || db.is_blocked(&Thread::Contact(peer)).await? {
            continue;
        }
        for row in db
            .messages(
                &Thread::Contact(peer),
                MessagesQueryParams::default().limit(50),
            )
            .await?
        {
            let msg = row?;
            if let Some(item) = manual::extract(&msg, me, pni).filter(|x| x.peer == peer) {
                let local = names.get(&peer.service_id_string()).or_else(|| {
                    msg.metadata
                        .pni_verified
                        .as_ref()
                        .and_then(|p| names.get(&p.service_id_string()))
                });
                items.push((local.cloned().unwrap_or_else(|| c.name.clone()), item));
            }
        }
        items.sort_unstable_by_key(|(_, x)| std::cmp::Reverse(x.timestamp));
        items.truncate(50);
    }
    Ok(items)
}

async fn aliases(db: &SqliteStore) -> Result<std::collections::HashMap<String, String>> {
    Ok(crate::directory::load(db)
        .await?
        .into_iter()
        .map(|(n, (name, id))| (id, if name.is_empty() { n } else { name }))
        .collect())
}

async fn sent(db: &SqliteStore) -> Result<Vec<(String, Incoming)>> {
    use presage::libsignal_service::content::ContentBody;
    let reg = db
        .load_registration_data()
        .await?
        .ok_or_else(|| anyhow::anyhow!("not registered"))?;
    let me = ServiceId::Aci(reg.service_ids.aci());
    let mut items = Vec::new();
    let names = aliases(db).await?;
    for (address, ts) in db.hisoka_sent(&me.service_id_string()).await? {
        let Some(peer) = ServiceId::parse_from_service_id_string(&address) else {
            continue;
        };
        let thread = Thread::Contact(peer);
        if db.is_blocked(&thread).await?
            || db.expire_timer(&thread).await?.is_some_and(|(t, _)| t != 0)
        {
            continue;
        }
        let Some(msg) = db.message(&thread, ts.try_into()?).await? else {
            continue;
        };
        if msg.metadata.sender != me || msg.metadata.destination != peer {
            continue;
        }
        if let ContentBody::DataMessage(d) = msg.body {
            if presage::manager::Registered::supported_message(&d) {
                items.push((
                    names.get(&address).cloned().unwrap_or_default(),
                    Incoming {
                        peer,
                        timestamp: ts as u64,
                        images: crate::photo::sizes(&d),
                        text: d.body.unwrap_or_default(),
                    },
                ));
            }
        }
    }
    Ok(items)
}

async fn records(
    db: &presage_store_sqlite::SqliteStore,
    env: &mut JNIEnv<'_>,
    object: &JObject<'_>,
    id: i64,
    op: i32,
    peer: &str,
    input: &str,
) -> Result<i32> {
    use presage::libsignal_service::protocol::ServiceId;
    let people = crate::history::people(db).await?;
    if op == 28 {
        for p in &people {
            env.with_local_frame(8, |env| -> jni::errors::Result<()> {
                let address = env.new_string(p.id.service_id_string())?;
                let name = env.new_string(&p.name)?;
                let number = env.new_string(&p.number)?;
                env.call_method(
                    object,
                    "person",
                    "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                    &[
                        JValue::Long(id),
                        JValue::Object(&address),
                        JValue::Object(&name),
                        JValue::Object(&number),
                    ],
                )?;
                Ok(())
            })?;
        }
        return Ok(people.len().try_into()?);
    }
    let peer =
        ServiceId::parse_from_service_id_string(peer).ok_or_else(|| anyhow::anyhow!("peer"))?;
    let person = people.iter().find(|p| p.includes(peer));
    if op == 34 {
        let Some(p) = person else {
            return Ok(-75);
        };
        let name = env.new_string(&p.name)?;
        let number = env.new_string(&p.number)?;
        let address = env.new_string(p.id.service_id_string())?;
        const CSV_ROW: &str =
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;JZI)Z";
        return crate::history::export(db, p, |line| {
            let ok = env.with_local_frame(4, |env| -> jni::errors::Result<bool> {
                let body = env.new_string(line.body)?;
                env.call_method(
                    object,
                    "csvRow",
                    CSV_ROW,
                    &[
                        JValue::Object(&name),
                        JValue::Object(&number),
                        JValue::Object(&address),
                        JValue::Object(&body),
                        JValue::Long(line.timestamp),
                        JValue::Bool(line.outgoing.into()),
                        JValue::Int(line.attachments as i32),
                    ],
                )?
                .z()
            })?;
            anyhow::ensure!(ok);
            Ok(())
        })
        .await;
    }
    let address = person.map(|p| p.id).unwrap_or(peer);
    let card = match crate::seal::check(db, address, op, input).await? {
        Ok(v) => v,
        Err(status) => return Ok(status),
    };
    let digits = env.new_string(card.digits)?;
    let qr = env.new_string(card.qr)?;
    let aci = env.new_string(address.service_id_string())?;
    env.call_method(
        object,
        "seal",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;I)V",
        &[
            JValue::Object(&aci),
            JValue::Object(&digits),
            JValue::Object(&qr),
            JValue::Int(card.state),
        ],
    )?;
    Ok(0)
}

#[no_mangle]
pub extern "system" fn Java_com_github_biphqq3j_gara_1hisoka_Manual_perform(
    mut env: JNIEnv,
    _obj: JObject,
    id: i64,
    op: i32,
    path: JString,
    key: JString,
    peer: JString,
    _time: i64,
    _body: JString,
    draft: JString,
    image: JByteArray,
    width: i32,
    height: i32,
) -> i32 {
    let (tx, rx) = oneshot::channel();
    {
        let Ok(mut guard) = CURRENT.lock() else {
            return -1;
        };
        if guard.is_some() || id <= CANCELLED.load(Ordering::SeqCst) {
            return -1;
        }
        *guard = Some((id, tx));
    }
    let stage = manual::Delivery::new(std::sync::atomic::AtomicI32::new(-50));
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| -> Result<i32> {
        let path: String = env.get_string(&path)?.into();
        let key: String = env.get_string(&key)?.into();
        let peer: String = env.get_string(&peer)?.into();
        let text: String = env.get_string(&_body)?.into();
        let draft: String = env.get_string(&draft)?.into();

        let photo = if image.is_null() {
            None
        } else {
            if !matches!(op, 4 | 15 | 26)
                || env.get_array_length(&image)? as usize > crate::photo::MAX
            {
                return Ok(-40);
            }
            let Ok(photo) =
                crate::photo::Photo::new(env.convert_byte_array(&image)?, width, height)
            else {
                return Ok(-40);
            };
            Some(photo)
        };
        let picture = |env: &mut JNIEnv, bytes: &[u8]| -> Result<i32> {
            let data = env.byte_array_from_slice(bytes)?;
            let ok = env
                .call_method(
                    &_obj,
                    "picture",
                    "(J[B)Z",
                    &[JValue::Long(id), JValue::Object(&data)],
                )?
                .z()?;
            Ok(if ok { 0 } else { -41 })
        };
        let rt = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()?;
        let local = tokio::task::LocalSet::new();
        let job = async {
            if op == 5 || op == 6 {
                if let Err(step) = storage::preflight(&path, &key).await {
                    return Ok(step);
                }
            }
            let Ok(db) = storage::open(&path, &key).await else {
                return Ok(-160);
            };
            if matches!(op, 28 | 29 | 31..=34) {
                let outcome = records(&db, &mut env, &_obj, id, op, &peer, &draft).await;
                db.close().await?;
                return outcome;
            }
            let result: Result<i32> = async {
                use registration::live;
                match op {
                    5 => return Ok(live::status(&db, &path).await),
                    6 => return Ok(live::request(db.clone(), &path, &peer, &draft).await),
                    7 => return Ok(live::confirm(db.clone(), &path, &draft).await),
                    8 => {
                        live::forget();
                        return Ok(live::status(&db, &path).await);
                    }
                    12..=19 | 22 | 23 | 25 | 26
                        if live::status(&db, &path).await != registration::READY =>
                    {
                        return Ok(-19)
                    }
                    25 | 26 => {
                        let changes = if op == 26 {
                            match crate::profile::parse(&draft, photo.is_some()) {
                                Ok(v) => Some(v),
                                Err(_) => return Ok(-70),
                            }
                        } else {
                            None
                        };
                        let (data, avatar) =
                            crate::profile::apply(db.clone(), changes, photo).await?;
                        let values = env.new_string(data)?;
                        env.call_method(
                            &_obj,
                            "profile",
                            "(JLjava/lang/String;)V",
                            &[JValue::Long(id), JValue::Object(&values)],
                        )?;
                        if let Some(bytes) = avatar {
                            let _ = picture(&mut env, &bytes)?;
                        }
                    }
                    12 | 13 | 14 | 18 => {
                        if op == 14 && crate::directory::number(&draft).is_none() {
                            return Ok(registration::BAD_PHONE);
                        }
                        let book = if op == 13 {
                            crate::directory::load(&db).await?
                        } else {
                            crate::directory::lookup(&db, op, &draft).await?
                        };
                        let count = book.len();
                        for (number, (name, address)) in book {
                            env.with_local_frame(8, |env| -> jni::errors::Result<()> {
                                let address = env.new_string(address)?;
                                let name = env.new_string(name)?;
                                let number = env.new_string(number)?;
                                env.call_method(
                                    &_obj,
                                    "person",
                                    "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                                    &[
                                        JValue::Long(id),
                                        JValue::Object(&address),
                                        JValue::Object(&name),
                                        JValue::Object(&number),
                                    ],
                                )?;
                                Ok(())
                            })?;
                        }
                        return Ok(count as i32);
                    }
                    15 => {
                        let peer = ServiceId::parse_from_service_id_string(&peer)
                            .ok_or_else(|| anyhow::anyhow!("peer"))?;
                        manual::new_message(db.clone(), peer, draft, photo, stage.clone()).await?;
                    }
                    16 => {
                        let Some(url) = crate::qr::provisioning(&draft) else {
                            return Ok(-30);
                        };
                        let mut manager = presage::Manager::load_registered(db.clone()).await?;
                        manager.link_secondary(url).await?;
                    }
                    17 => {
                        let manager = presage::Manager::load_registered(db.clone()).await?;
                        for device in manager.devices().await? {
                            let index: u8 = device.id.into();
                            if index == 1 {
                                continue;
                            }
                            let name = env.new_string(device.name.unwrap_or_default())?;
                            env.call_method(
                                &_obj,
                                "linked",
                                "(JILjava/lang/String;)V",
                                &[
                                    JValue::Long(id),
                                    JValue::Int(index.into()),
                                    JValue::Object(&name),
                                ],
                            )?;
                        }
                    }
                    22 | 23 => {
                        let peer = ServiceId::parse_from_service_id_string(&peer)
                            .ok_or_else(|| anyhow::anyhow!("peer"))?;
                        let bytes = crate::photo::load(
                            &db,
                            peer,
                            _time.try_into()?,
                            op == 23,
                            draft.parse()?,
                        )
                        .await?;
                        return picture(&mut env, &bytes);
                    }
                    2 | 3 | 19 => {
                        let skipped = if op == 2 {
                            manual::receive(db.clone(), |_| {}).await?
                        } else {
                            0
                        };
                        let items = if op == 19 {
                            sent(&db).await?
                        } else {
                            inbox(&db).await?
                        };
                        for (name, x) in items {
                            env.with_local_frame(8, |env| -> jni::errors::Result<()> {
                                let peer = env.new_string(x.peer.service_id_string())?;
                                let name = env.new_string(name)?;
                                let body = env.new_string(x.text)?;
                                let sizes =
                                    env.new_int_array(x.images.len().try_into().unwrap())?;
                                env.set_int_array_region(&sizes, 0, &x.images)?;
                                env.call_method(
                                    &_obj,
                                    "item",
                                    "(JLjava/lang/String;JLjava/lang/String;Ljava/lang/String;[I)V",
                                    &[
                                        JValue::Long(id),
                                        JValue::Object(&peer),
                                        JValue::Long(x.timestamp as i64),
                                        JValue::Object(&name),
                                        JValue::Object(&body),
                                        JValue::Object(&sizes),
                                    ],
                                )?;
                                Ok(())
                            })?;
                        }
                        return Ok(skipped as i32);
                    }
                    4 => {
                        let peer = ServiceId::parse_from_service_id_string(&peer)
                            .ok_or_else(|| anyhow::anyhow!("peer"))?;
                        manual::reply(
                            db.clone(),
                            Incoming {
                                peer,
                                timestamp: _time.try_into()?,
                                text,
                                images: Vec::new(),
                            },
                            draft,
                            photo,
                            stage.clone(),
                        )
                        .await?;
                    }
                    _ => anyhow::bail!("operation"),
                }
                Ok(0)
            }
            .await;
            if db.close().await.is_err() {
                return Ok(-162);
            }
            if op == 7 && matches!(result, Ok(registration::READY)) {
                let Ok(reopened) = storage::open(&path, &key).await else {
                    return Ok(registration::UNCERTAIN);
                };
                let state = registration::live::status(&reopened, &path).await;
                if reopened.close().await.is_err() || state != registration::READY {
                    return Ok(registration::UNCERTAIN);
                }
            }
            result
        };
        let output = local.block_on(
            &rt,
            crate::bounded(
                rx,
                Duration::from_secs(match op {
                    4 | 15 if !image.is_null() => 180,
                    7 | 22 | 23 | 26 | 34 => 120,
                    _ => 60,
                }),
                job,
            ),
        );
        drop(local);
        rt.shutdown_timeout(Duration::from_secs(1));
        output
    }));
    if let Ok(mut g) = CURRENT.lock() {
        if g.as_ref().is_some_and(|(n, _)| *n == id) {
            g.take();
        }
    }
    let status = result.ok().and_then(Result::ok).unwrap_or(-1);
    if matches!(op, 4 | 15) && status < 0 && status != -40 {
        return match (stage.load(Ordering::SeqCst), status) {
            (-51, -99) => -62,
            (-51, -98) => -63,
            (n, _) => n,
        };
    }
    status
}
