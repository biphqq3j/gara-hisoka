// Use libsignal's ACI safety numbers. The local marker is independent of trust decisions.
use anyhow::{ensure, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use presage::{
    libsignal_service::protocol::{Fingerprint, IdentityKeyStore, ServiceId},
    store::Store,
};
use presage_store_sqlite::SqliteStore;

pub struct Seal {
    pub digits: String,
    pub qr: String,
    pub state: i32, // 0 unseen, 1 confirmed here, 2 no longer matches
}
pub async fn check(
    db: &SqliteStore,
    peer: ServiceId,
    op: i32,
    input: &str,
) -> Result<Result<Seal, i32>> {
    let (me, pni) = crate::history::owner(db).await?;
    ensure!(peer != me && peer != pni && matches!(op, 29 | 31..=33));
    if !matches!(peer, ServiceId::Aci(_)) {
        return Ok(Err(-71));
    }
    let store = db.aci_protocol_store();
    let Some(remote) = store
        .get_identity(&peer.to_protocol_address(1u8.try_into()?))
        .await?
    else {
        return Ok(Err(-71));
    };
    let local = store.get_identity_key_pair().await?;
    // Same algorithm and binary identifiers as SessionStoreExt::compute_safety_number.
    let fp = Fingerprint::new(
        2,
        5200,
        me.raw_uuid().as_bytes(),
        local.identity_key(),
        peer.raw_uuid().as_bytes(),
        &remote,
    )
    .map_err(|_| anyhow::anyhow!("fingerprint"))?;
    let digits = fp.display_string().map_err(|_| anyhow::anyhow!("digits"))?;
    ensure!(digits.len() == 60 && digits.bytes().all(|b| b.is_ascii_digit()));
    let raw = fp
        .scannable
        .serialize()
        .map_err(|_| anyhow::anyhow!("qr"))?;
    let qr = STANDARD.encode(&raw);
    let key = format!("{}.{}", me.service_id_string(), peer.service_id_string());
    match op {
        31 | 32 => {
            // Refuse to save a marker for a key that changed since the screen was drawn.
            if input != qr {
                return Ok(Err(-72));
            }
            db.set_hisoka_seal(&key, (op == 31).then_some(raw.as_slice()))
                .await?;
        }
        33 => {
            if input.len() > 1024 {
                return Ok(Err(-74));
            }
            let Ok(other) = STANDARD.decode(input) else {
                return Ok(Err(-74));
            };
            match fp.scannable.compare(&other) {
                Ok(true) => (),
                Ok(false) => return Ok(Err(-73)),
                Err(_) => return Ok(Err(-74)),
            }
        }
        _ => (),
    }
    let state = match db.hisoka_seal(&key).await? {
        None => 0,
        Some(v) if v == raw => 1,
        Some(_) => 2,
    };
    Ok(Ok(Seal { digits, qr, state }))
}
