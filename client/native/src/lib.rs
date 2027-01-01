use anyhow::Result;
#[cfg(test)]
use anyhow::ensure;
#[cfg(test)]
use presage::{
    model::settings::Settings,
    store::{StateStore, Store},
};
#[cfg(test)]
use presage_store_sqlite::{OnNewIdentity, SqliteStore};
use std::time::Duration;

mod bridge;
mod manual;
mod registration;

// Only synthetic settings are written to the isolated diagnostic database.
#[cfg(test)]
async fn probe(path: &str) -> Result<()> {
    let key = "synthetic-only-no-account";
    let open = || SqliteStore::open_with_passphrase(path, Some(key), OnNewIdentity::Reject);
    let mut db = open().await?;
    let marker = Settings {
        link_previews: false,
        typing_indicators: false,
        ..Settings::default()
    };
    let saved = db.save_settings(&marker).await;
    db.close().await?;
    saved?;
    let db = open().await?;
    let result = db.load_settings().await;
    db.close().await?;
    ensure!(result? == Some(marker));
    Ok(())
}

#[cfg(test)]
fn check(path: &str) -> bool {
    let Ok(rt) = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    else {
        return false;
    };
    let success = rt.block_on(async {
        matches!(
            tokio::time::timeout(Duration::from_secs(60), probe(path)).await,
            Ok(Ok(()))
        )
    });
    rt.shutdown_timeout(Duration::from_secs(2));
    success
}

#[test]
fn encrypted_roundtrip() {
    let path = std::env::temp_dir().join(format!("kyf-test-{}.db", std::process::id()));
    assert!(!path.exists());
    assert!(check(path.to_str().unwrap()));
    let bytes = std::fs::read(&path).unwrap();
    assert!(bytes.len() > 16 && !bytes.starts_with(b"SQLite format 3"));
    std::fs::remove_file(path).unwrap();
}

mod storage;

async fn bounded(
    stop: futures::channel::oneshot::Receiver<()>,
    limit: Duration,
    job: impl std::future::Future<Output = Result<i32>>,
) -> Result<i32> {
    tokio::select! {
        biased;
        _=stop=>Ok(-98),
        result=tokio::time::timeout(limit,job)=>result.unwrap_or(Ok(-99)),
    }
}

mod directory;
mod qr;

mod photo;

mod profile;

mod history;
mod seal;
