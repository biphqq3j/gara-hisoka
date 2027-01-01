use anyhow::{ensure, Result};
use presage::libsignal_service::{prelude::phonenumber, protocol::ServiceId};
use presage_store_sqlite::SqliteStore;
use std::collections::BTreeMap;

// E.164 -> (local display name, service id including the PNI prefix if present).
pub type Book = BTreeMap<String, (String, String)>;

pub fn number(raw: &str) -> Option<String> {
    let mut digits = String::new();
    for c in raw.trim().chars() {
        match c {
            '0'..='9' => digits.push(c),
            '０'..='９' => digits.push(char::from(b'0' + (c as u32 - '０' as u32) as u8)),
            '+' | '＋' if digits.is_empty() => digits.push('+'),
            ' ' | '-' | '(' | ')' | '（' | '）' | '　' | '－' | '‐' | '‑' => (),
            _ => return None,
        }
    }
    if digits.starts_with('0') && !digits.starts_with("00") {
        digits = format!("+81{}", &digits[1..]);
    }
    if !digits.starts_with('+') || digits.len() > 16 {
        return None;
    }
    let n = phonenumber::parse(None, &digits).ok()?;
    if !n.is_valid() {
        return None;
    }
    Some(n.to_string())
}
fn sanitize(name: &str) -> String {
    name.chars()
        .filter(|c| {
            !c.is_control() && !matches!(*c,'\u{202a}'..='\u{202e}'|'\u{2066}'..='\u{2069}')
        })
        .take(64)
        .collect()
}
pub fn normalize(input: &str) -> Result<BTreeMap<String, String>> {
    let rows: Vec<(String, String)> = serde_json::from_str(input)?;
    let mut records = BTreeMap::new();
    for (raw, name) in rows {
        if let Some(n) = number(&raw) {
            let alias = sanitize(&name);
            records
                .entry(n)
                .and_modify(|s: &mut String| {
                    if s.is_empty() {
                        *s = alias.clone()
                    }
                })
                .or_insert(alias);
        }
    }
    Ok(records)
}

pub async fn load(db: &SqliteStore) -> Result<Book> {
    match db.hisoka_directory().await? {
        Some(bytes) => Ok(serde_json::from_slice(&bytes)?),
        None => Ok(Book::new()),
    }
}
pub async fn replace(db: &SqliteStore, book: &Book) -> Result<()> {
    db.replace_hisoka_directory(&serde_json::to_vec(book)?)
        .await?;
    Ok(())
}

pub async fn lookup(db: &SqliteStore, op: i32, input: &str) -> Result<Book> {
    use presage::Manager;
    let mut manager = Manager::load_registered(db.clone()).await?;
    let reg = manager.registration_data();
    ensure!(reg.device_name.is_none());
    let me = reg.service_ids.clone();
    let own = reg.phone_number.to_string();
    let mut book = Book::new();
    if op == 18 {
        let name = input.trim();
        ensure!(!name.is_empty() && name.len() <= 64);
        if let Some(aci) = manager.lookup_username(name).await? {
            if aci != me.aci() {
                book.insert(
                    String::new(),
                    (sanitize(name), ServiceId::Aci(aci).service_id_string()),
                );
            }
        }
        return Ok(book);
    }
    let mut contacts = if op == 14 {
        BTreeMap::from([(
            number(input).ok_or_else(|| anyhow::anyhow!("invalid number"))?,
            String::new(),
        )])
    } else {
        normalize(input)?
    };
    ensure!(!contacts.is_empty());
    contacts.remove(&own);
    let numbers: Vec<_> = contacts.keys().map(String::as_str).collect();
    for chunk in numbers.chunks(512) {
        let found = manager
            .discover_contacts_by_phone_number(chunk.iter().copied())
            .await?;
        for (n, id) in found {
            let n = n.to_string();
            let (Some(name), Some(id)) = (contacts.get(&n), id) else {
                continue;
            };
            if id != ServiceId::Aci(me.aci()) && id != ServiceId::Pni(me.pni()) {
                book.insert(n, (name.clone(), id.service_id_string()));
            }
        }
    }
    // Replace the old snapshot only after every batch completed.
    if op == 12 {
        replace(db, &book).await?;
    }
    Ok(book)
}

#[test]
fn normalize_japan() {
    assert_eq!(
        number("０９０－１２３４－５６７８").as_deref(),
        Some("+819012345678")
    );
    for raw in ["#123", "abc", "090-0000-0000;3", "++1", ""] {
        assert!(number(raw).is_none())
    }
}
