use anyhow::{ensure, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use presage::{
    libsignal_service::{
        prelude::AttachmentIdentifier,
        proto::{AttachmentPointer, DataMessage},
        sender::AttachmentSpec,
    },
    manager::Registered,
};
use presage_store_sqlite::SqliteStore;

pub const MAX: usize = 8 * 1024 * 1024;

fn format(bytes: &[u8]) -> Option<(&'static str, &'static str)> {
    if bytes.starts_with(b"\xff\xd8\xff") {
        Some(("image/jpeg", "jpg"))
    } else if bytes.starts_with(b"\x89PNG\r\n\x1a\n") {
        Some(("image/png", "png"))
    } else if bytes.starts_with(b"RIFF") && bytes.get(8..12) == Some(b"WEBP") {
        Some(("image/webp", "webp"))
    } else if bytes.starts_with(b"GIF87a") || bytes.starts_with(b"GIF89a") {
        Some(("image/gif", "gif"))
    } else {
        None
    }
}

pub struct Photo {
    pub bytes: Vec<u8>,
    pub spec: AttachmentSpec,
}
impl Photo {
    pub fn new(bytes: Vec<u8>, w: i32, h: i32) -> Result<Self> {
        ensure!((1..=MAX).contains(&bytes.len()));
        ensure!((1..=16384).contains(&w) && (1..=16384).contains(&h) && w * h <= 48_000_000);
        let (mime, ext) = format(&bytes).ok_or_else(|| anyhow::anyhow!("image format"))?;
        let spec = AttachmentSpec {
            content_type: mime.into(),
            length: bytes.len(),
            file_name: Some(format!("hisoka.{ext}")),
            width: Some(w as u32),
            height: Some(h as u32),
            preview: None,
            voice_note: None,
            borderless: None,
            caption: None,
            blur_hash: None,
        };
        Ok(Self { bytes, spec })
    }
}

// Preserve attachment indices even for mixed messages. Unsupported items never trigger I/O.
pub fn size(a: &AttachmentPointer) -> i32 {
    if !matches!(
        a.content_type().to_ascii_lowercase().as_str(),
        "image/jpeg" | "image/jpg" | "image/png" | "image/webp" | "image/gif"
    ) {
        return -1;
    }
    if a.size() as usize > MAX {
        return -2;
    }
    let valid = match &a.attachment_identifier {
        Some(AttachmentIdentifier::CdnId(id)) => *id != 0,
        Some(AttachmentIdentifier::CdnKey(k)) => {
            (1..=256).contains(&k.len())
                && k.bytes()
                    .all(|c| c.is_ascii_alphanumeric() || b"-_=".contains(&c))
        }
        None => false,
    };
    if !valid
        || a.size() == 0
        || a.key().len() != 64
        || a.digest().len() != 32
        || a.flags() & 1 != 0
    {
        return -1;
    }
    a.size() as i32
}

pub fn sizes(d: &DataMessage) -> Vec<i32> {
    d.attachments.iter().map(size).collect()
}

fn tag(a: &AttachmentPointer) -> String {
    URL_SAFE_NO_PAD.encode(Registered::image_cache_id(a))
}

pub async fn cache(db: &SqliteStore, a: &AttachmentPointer, bytes: &[u8]) -> Result<()> {
    ensure!(size(a) > 0 && bytes.len() == a.size() as usize && format(bytes).is_some());
    db.cache_hisoka_image(&tag(a), bytes).await?;
    Ok(())
}

pub async fn load(
    db: &SqliteStore,
    peer: presage::libsignal_service::protocol::ServiceId,
    ts: u64,
    sent: bool,
    index: usize,
) -> Result<Vec<u8>> {
    use presage::{
        libsignal_service::{content::ContentBody, protocol::ServiceId},
        store::{ContentsStore, Thread},
        Manager,
    };
    let manager = Manager::load_registered(db.clone()).await?;
    let reg = manager.registration_data();
    let me = ServiceId::Aci(reg.service_ids.aci());
    let pni = ServiceId::Pni(reg.service_ids.pni());
    ensure!(reg.device_name.is_none() && peer != me && peer != pni);
    let thread = Thread::Contact(peer);
    ensure!(
        !db.is_blocked(&thread).await?
            && db.expire_timer(&thread).await?.is_none_or(|(t, _)| t == 0)
    );
    let msg = db
        .message(&thread, ts)
        .await?
        .ok_or_else(|| anyhow::anyhow!("missing"))?;
    if sent {
        ensure!(msg.metadata.sender == me && msg.metadata.destination == peer);
    } else {
        ensure!(crate::manual::extract(&msg, me, pni)
            .is_some_and(|x| x.peer == peer && x.timestamp == ts));
    }
    let ContentBody::DataMessage(d) = msg.body else {
        anyhow::bail!("type")
    };
    ensure!(Registered::supported_message(&d));
    let a = d
        .attachments
        .get(index)
        .ok_or_else(|| anyhow::anyhow!("index"))?;
    ensure!(size(a) > 0);
    if let Some(bytes) = db.hisoka_image(&tag(a)).await? {
        ensure!(bytes.len() == a.size() as usize && format(&bytes).is_some());
        return Ok(bytes);
    }
    let bytes = manager.get_attachment(a).await?;
    ensure!(bytes.len() == a.size() as usize && format(&bytes).is_some());
    // Low disk space may prevent caching, but a verified image can still be viewed.
    let _ = cache(db, a, &bytes).await;
    Ok(bytes)
}

#[cfg(test)]
pub(crate) fn example(size: u32) -> AttachmentPointer {
    AttachmentPointer {
        content_type: Some("image/png".into()),
        key: Some(vec![7; 64]),
        digest: Some(vec![2; 32]),
        attachment_identifier: Some(AttachmentIdentifier::CdnKey("test_key-1".into())),
        size: Some(size),
        ..Default::default()
    }
}

#[test]
fn upload_form_keeps_signed_query() {
    use presage::libsignal_service::{
        configuration::{Endpoint, ServiceConfiguration, SignalServers},
        push_service::AttachmentUploadForm,
    };
    let config = ServiceConfiguration::from(SignalServers::Production);
    for cdn in [2, 3] {
        let form: AttachmentUploadForm = serde_json::from_value(serde_json::json!({
            "cdn": cdn, "key": "sample", "headers": {"X-Test": "sample"},
            "signedUploadLocation": "https://example.invalid/setup?first=1"
        }))
        .unwrap();
        let location = form
            .signed_upload_location
            .join("/upload/sample?tag=a%2Bb&v=2")
            .unwrap();
        let transfer = Endpoint::cdn_url(form.cdn, &location)
            .into_url(&config)
            .unwrap();
        assert_ne!(transfer.host_str(), location.host_str());
        assert_eq!(transfer.path(), "/upload/sample");
        assert_eq!(transfer.query(), Some("tag=a%2Bb&v=2"));
    }
}

#[test]
fn attachments() {
    let a = example(123);
    let d = DataMessage {
        attachments: vec![a.clone()],
        ..Default::default()
    };
    assert!(Registered::supported_message(&d));
    assert!(Registered::supported_message(&DataMessage {
        body: Some("写真".into()),
        ..d.clone()
    }));
    assert_eq!(size(&a), 123);
    assert_ne!(
        tag(&a),
        tag(&AttachmentPointer {
            key: Some(vec![8; 64]),
            ..a.clone()
        })
    );
    assert_eq!(size(&example(0)), -1);
    assert_eq!(size(&example(MAX as u32 + 1)), -2);
    assert_eq!(
        size(&AttachmentPointer {
            key: None,
            ..a.clone()
        }),
        -1
    );
    assert_eq!(
        size(&AttachmentPointer {
            attachment_identifier: Some(AttachmentIdentifier::CdnKey("../bad".into())),
            ..a.clone()
        }),
        -1
    );
    for other in [
        DataMessage {
            expire_timer: Some(5),
            ..d.clone()
        },
        DataMessage {
            group_v2: Some(Default::default()),
            ..d.clone()
        },
        DataMessage {
            is_view_once: Some(true),
            ..d.clone()
        },
        DataMessage {
            attachments: vec![AttachmentPointer {
                content_type: Some("text/plain".into()),
                ..a
            }],
            ..d.clone()
        },
    ] {
        assert!(!Registered::supported_message(&other));
    }
    assert!(Photo::new(vec![0; 128], 64, 64).is_err());
    assert!(Photo::new(b"GIF89a".to_vec(), 16000, 16000).is_err());
}

#[tokio::test]
async fn cache_survives_reopen_and_evicts_oldest_only() {
    use presage::store::Store;
    let root = std::env::temp_dir().join(format!("kyf-photo-{}", std::process::id()));
    std::fs::create_dir(&root).unwrap();
    let path = root.join("cache");
    let key = "54".repeat(32);
    let db = crate::storage::open(path.to_str().unwrap(), &key)
        .await
        .unwrap();
    db.replace_hisoka_directory(b"synthetic").await.unwrap();
    let block = vec![33u8; MAX];
    for i in 0..4 {
        db.cache_hisoka_image(&format!("item{i}"), &block)
            .await
            .unwrap();
    }
    assert_eq!(db.hisoka_image("item0").await.unwrap().unwrap().len(), MAX);
    db.cache_hisoka_image("next", b"new").await.unwrap();
    db.close().await.unwrap();
    let db = crate::storage::open(path.to_str().unwrap(), &key)
        .await
        .unwrap();
    assert!(db.hisoka_image("item0").await.unwrap().is_none());
    assert_eq!(db.hisoka_image("item1").await.unwrap().unwrap(), block);
    assert_eq!(db.hisoka_image("next").await.unwrap().unwrap(), b"new");
    assert_eq!(db.hisoka_directory().await.unwrap().unwrap(), b"synthetic");
    db.close().await.unwrap();
    std::fs::remove_dir_all(root).unwrap();
}
