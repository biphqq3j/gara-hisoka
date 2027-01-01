use presage::{
    model::settings::Settings,
    store::{StateStore, Store},
};
use presage_store_sqlite::{OnNewIdentity, SqliteConnectOptions, SqliteStore, SqliteStoreError};
use std::io::Read;

// The caller supplies a full random 256-bit key, never a PIN or password.
pub async fn open(path: &str, key: &str) -> Result<SqliteStore, SqliteStoreError> {
    if key.len() != 64 || !key.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(SqliteStoreError::InvalidFormat);
    }
    let opts = SqliteConnectOptions::new()
        .filename(path)
        .create_if_missing(true)
        .thread_stack_size(4 * 1024 * 1024)
        .foreign_keys(true)
        .pragma("key", format!("\"x'{}'\"", key));
    SqliteStore::open_with_options(opts, OnNewIdentity::Reject).await
}

fn kind(e: SqliteStoreError) -> i32 {
    match e {
        SqliteStoreError::Migrate(_) => 2,
        SqliteStoreError::Io(_) => 3,
        SqliteStoreError::Db(err) => {
            let code = err
                .as_database_error()
                .and_then(|e| e.code())
                .and_then(|s| s.parse::<i32>().ok());
            match code.map(|n| n & 255) {
                Some(5 | 6) => 4,
                Some(10 | 13 | 14) => 5,
                Some(26) => 6,
                _ => 1,
            }
        }
        _ => 7,
    }
}

// A separate file and synthetic settings only. Never touches the user's account database.
pub async fn preflight(path: &str, key: &str) -> Result<(), i32> {
    let path = format!("{path}.check");
    let mut db = open(&path, key).await.map_err(|e| -100 - kind(e))?;
    let old = match db.load_settings().await {
        Ok(old) => old,
        Err(e) => {
            let _ = db.close().await;
            return Err(-140 - kind(e));
        }
    };
    let marker = Settings {
        link_previews: false,
        typing_indicators: !old.is_some_and(|s| s.typing_indicators),
        ..Default::default()
    };
    let write = db.save_settings(&marker).await;
    db.close().await.map_err(|_| -120)?;
    write.map_err(|e| -110 - kind(e))?;
    let mut header = [0u8; 16];
    std::fs::File::open(&path)
        .and_then(|mut f| f.read_exact(&mut header))
        .map_err(|_| -121)?;
    if &header == b"SQLite format 3\0" {
        return Err(-122);
    }
    let db = open(&path, key).await.map_err(|e| -130 - kind(e))?;
    let result = db.load_settings().await;
    db.close().await.map_err(|_| -150)?;
    if result.map_err(|e| -140 - kind(e))? != Some(marker) {
        return Err(-151);
    }
    Ok(())
}

#[cfg(test)]
#[tokio::test]
async fn keyed_store() {
    let root = std::env::temp_dir().join(format!("kyf-keyed-{}", std::process::id()));
    std::fs::create_dir(&root).unwrap();
    let path = root.join("synthetic");
    let path = path.to_str().unwrap();
    let key = "53".repeat(32);
    for _ in 0..2 {
        tokio::time::timeout(std::time::Duration::from_secs(10), preflight(path, &key))
            .await
            .unwrap()
            .unwrap();
    }
    assert!(open(&format!("{path}.check"), &"21".repeat(32))
        .await
        .is_err());
    assert!(open(path, "").await.is_err());
    std::fs::remove_dir_all(root).unwrap();
}
