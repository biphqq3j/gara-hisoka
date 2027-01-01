use anyhow::{bail, ensure, Result};
use futures::{pin_mut, StreamExt};
use presage::{
    libsignal_service::{
        content::{Content, ContentBody, DataMessage},
        protocol::ServiceId,
    },
    manager::Registered,
    model::messages::Received,
    store::{ContentsStore, Thread},
    Manager,
};
use presage_store_sqlite::SqliteStore;

use std::sync::{
    atomic::{AtomicI32, Ordering},
    Arc,
};
use std::time::{SystemTime, UNIX_EPOCH};

pub type Delivery = Arc<AtomicI32>;

fn upload_code(error: &presage::libsignal_service::sender::AttachmentUploadError) -> i32 {
    use presage::libsignal_service::{
        prelude::ServiceError as E, sender::AttachmentUploadError as U,
    };
    let (step, reason) = match error {
        U::Form(e) => (-52, e),
        U::Session(e) => (-53, e),
        U::Transfer(e) => (-54, e),
        _ => return -51,
    };
    match reason {
        E::RateLimitExceeded { .. } => -59,
        E::AttachmentTooLarge => -60,
        E::Unauthorized => -61,
        E::Http(e) if e.status().is_some_and(|s| s.as_u16() == 413) => -60,
        E::Http(e) if e.status().is_some_and(|s| s.as_u16() == 429) => -59,
        _ => step,
    }
}

pub struct Incoming {
    pub peer: ServiceId,
    pub timestamp: u64,
    pub text: String,
    pub images: Vec<i32>,
}
pub fn extract(content: &Content, me: ServiceId, pni: ServiceId) -> Option<Incoming> {
    let meta = &content.metadata;
    if meta.was_plaintext
        || meta.sender == me
        || (meta.destination != me && meta.destination != pni)
        || !matches!(meta.sender, ServiceId::Aci(_))
    {
        return None;
    }
    let ContentBody::DataMessage(d) = &content.body else {
        return None;
    };
    if !Registered::supported_message(d) {
        return None;
    }
    Some(Incoming {
        peer: meta.sender,
        timestamp: meta.client_timestamp.timestamp_millis().try_into().ok()?,
        text: d.body.clone().unwrap_or_default(),
        images: crate::photo::sizes(d),
    })
}
async fn existing(
    db: &SqliteStore,
    me: ServiceId,
    pni: ServiceId,
    peer: ServiceId,
    ts: u64,
) -> Result<Option<Incoming>> {
    let Some(c) = db.contact_by_id(&peer).await? else {
        return Ok(None);
    };
    if c.expire_timer != 0 || db.is_blocked(&Thread::Contact(peer)).await? {
        return Ok(None);
    }
    Ok(db
        .message(&Thread::Contact(peer), ts)
        .await?
        .as_ref()
        .and_then(|msg| extract(msg, me, pni))
        .filter(|x| x.peer == peer && x.timestamp == ts))
}

pub async fn receive(db: SqliteStore, mut notify: impl FnMut(Incoming)) -> Result<usize> {
    let mut manager = Manager::load_registered(db.clone()).await?;
    ensure!(manager.registration_data().device_name.is_none());
    let me = ServiceId::Aci(manager.registration_data().service_ids.aci());
    let pni = ServiceId::Pni(manager.registration_data().service_ids.pni());
    let stream = manager.receive_messages().await?;
    pin_mut!(stream);
    let mut skipped = 0;
    let mut seen = std::collections::HashSet::new();
    while let Some(event) = stream.next().await {
        match event {
            Received::QueueEmpty => {
                manager.finish_primary_receive().await?;
                return Ok(skipped);
            }
            Received::DecryptionError(_) => bail!("decrypt"),
            Received::Content(c) => {
                if let Some(x) = extract(&c, me, pni) {
                    if let Some(saved) = existing(&db, me, pni, x.peer, x.timestamp).await? {
                        if saved.text == x.text && seen.insert((x.peer, x.timestamp)) {
                            notify(saved)
                        }
                        continue;
                    }
                }
                skipped += 1;
            }
        }
    }
    bail!("incomplete")
}

// The caller must treat cancellation or failure after dispatch as unknown.
pub async fn reply(
    db: SqliteStore,
    original: Incoming,
    text: String,
    photo: Option<crate::photo::Photo>,
    stage: Delivery,
) -> Result<()> {
    let mut manager = Manager::load_registered(db.clone()).await?;
    ensure!(manager.registration_data().device_name.is_none());
    let me = ServiceId::Aci(manager.registration_data().service_ids.aci());
    let pni = ServiceId::Pni(manager.registration_data().service_ids.pni());
    ensure!(existing(&db, me, pni, original.peer, original.timestamp)
        .await?
        .is_some_and(|x| x.text == original.text));
    send(&db, &mut manager, original.peer, text, photo, stage).await
}

pub async fn new_message(
    db: SqliteStore,
    peer: ServiceId,
    text: String,
    photo: Option<crate::photo::Photo>,
    stage: Delivery,
) -> Result<()> {
    let mut manager = Manager::load_registered(db.clone()).await?;
    let reg = manager.registration_data();
    ensure!(
        reg.device_name.is_none()
            && peer != ServiceId::Aci(reg.service_ids.aci())
            && peer != ServiceId::Pni(reg.service_ids.pni())
    );
    ensure!(!db.is_blocked(&Thread::Contact(peer)).await?);
    ensure!(db
        .expire_timer(&Thread::Contact(peer))
        .await?
        .is_none_or(|(t, _)| t == 0));
    send(&db, &mut manager, peer, text, photo, stage).await
}

async fn send(
    db: &SqliteStore,
    manager: &mut Manager<SqliteStore, Registered>,
    peer: ServiceId,
    text: String,
    photo: Option<crate::photo::Photo>,
    stage: Delivery,
) -> Result<()> {
    ensure!((!text.trim().is_empty() || photo.is_some()) && text.len() <= 1000);
    let mut attachments = Vec::new();
    let mut original = None;
    if let Some(photo) = photo {
        stage.store(-51, Ordering::SeqCst);
        let pointer = manager
            .upload_attachment(photo.spec, photo.bytes.clone())
            .await?
            .map_err(|e| {
                stage.store(upload_code(&e), Ordering::SeqCst);
                e
            })?;
        stage.store(-55, Ordering::SeqCst);
        ensure!(crate::photo::size(&pointer) == photo.bytes.len() as i32);
        attachments.push(pointer);
        original = Some(photo.bytes);
    }
    let ts = SystemTime::now()
        .duration_since(UNIX_EPOCH)?
        .as_millis()
        .try_into()?;
    let message = DataMessage {
        body: (!text.trim().is_empty()).then_some(text),
        attachments,
        timestamp: Some(ts),
        ..Default::default()
    };
    stage.store(-50, Ordering::SeqCst);
    let progress = Arc::new(move |phase| {
        stage.store(
            match phase {
                1 => -56, // Dispatch may have started.
                2 => -57, // Recipient accepted, own-device synchronization is pending.
                _ => -58, // Local history is pending.
            },
            Ordering::SeqCst,
        )
    });
    let sent = manager
        .send_tracked(peer, message, ts, Some(progress))
        .await?;
    if let (Some(bytes), ContentBody::DataMessage(d)) = (original, sent.body) {
        if let Some(pointer) = d.attachments.first() {
            let _ = crate::photo::cache(db, pointer, &bytes).await;
        }
    }
    Ok(())
}

#[test]
fn filters() {
    let text = DataMessage {
        body: Some("あい".into()),
        ..Default::default()
    };
    assert!(Registered::supported_message(&text));
    for excluded in [
        DataMessage {
            group_v2: Some(Default::default()),
            ..text.clone()
        },
        DataMessage {
            expire_timer: Some(60),
            ..text.clone()
        },
        DataMessage {
            flags: Some(2),
            ..text.clone()
        },
        DataMessage {
            is_view_once: Some(true),
            ..text.clone()
        },
        DataMessage {
            story_context: Some(Default::default()),
            ..text.clone()
        },
        DataMessage {
            body: Some(" ".into()),
            ..text.clone()
        },
    ] {
        assert!(!Registered::supported_message(&excluded))
    }
}

#[tokio::test]
async fn cancellation_and_timeout() {
    use crate::bounded;
    use futures::channel::oneshot;
    use std::time::Duration;
    let (tx, rx) = oneshot::channel();
    tx.send(()).unwrap();
    assert_eq!(
        bounded(rx, Duration::from_secs(2), async {
            panic!("cancelled job started")
        })
        .await
        .unwrap(),
        -98
    );
    let (_tx, rx) = oneshot::channel();
    assert_eq!(
        bounded(rx, Duration::from_millis(5), std::future::pending())
            .await
            .unwrap(),
        -99
    );
}

#[test]
fn incoming_only_from_peer() {
    use presage::libsignal_service::content::Metadata;
    let me =
        ServiceId::parse_from_service_id_string("00000000-0000-4000-8000-000000000001").unwrap();
    let peer =
        ServiceId::parse_from_service_id_string("00000000-0000-4000-8000-000000000002").unwrap();
    let mut msg = Content {
        metadata: Metadata {
            sender: peer,
            destination: me,
            sender_device: 1u8.try_into().unwrap(),
            pni_verified: None,
            client_timestamp: UNIX_EPOCH.into(),
            server_timestamp: UNIX_EPOCH.into(),
            needs_receipt: false,
            unidentified_sender: false,
            was_plaintext: false,
            server_guid: None,
        },
        body: ContentBody::DataMessage(DataMessage {
            body: Some("あい".into()),
            ..Default::default()
        }),
    };
    assert_eq!(extract(&msg, me, me).unwrap().text, "あい");
    msg.body = ContentBody::DataMessage(DataMessage {
        attachments: vec![crate::photo::example(123), crate::photo::example(456)],
        ..Default::default()
    });
    let received = extract(&msg, me, me).unwrap();
    assert!(received.text.is_empty());
    assert_eq!(received.images, [123, 456]);
    msg.metadata.sender = me;
    assert!(extract(&msg, me, me).is_none());
    msg.metadata.sender = peer;
    msg.metadata.was_plaintext = true;
    assert!(extract(&msg, me, me).is_none());
    msg.metadata.was_plaintext = false;
    msg.body = ContentBody::SynchronizeMessage(Default::default());
    assert!(extract(&msg, me, me).is_none());
}

#[test]
fn upload_errors_are_not_dispatch_errors() {
    use presage::libsignal_service::{
        prelude::ServiceError as E, sender::AttachmentUploadError as U,
    };
    let failed = || E::InvalidFrame {
        reason: "synthetic",
    };
    assert_eq!(upload_code(&U::Form(failed())), -52);
    assert_eq!(upload_code(&U::Session(failed())), -53);
    assert_eq!(upload_code(&U::Transfer(failed())), -54);
    assert_eq!(upload_code(&U::Form(E::AttachmentTooLarge)), -60);
}
