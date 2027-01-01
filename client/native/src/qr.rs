use base64::{
    engine::general_purpose::{STANDARD, STANDARD_NO_PAD, URL_SAFE, URL_SAFE_NO_PAD},
    Engine,
};
use jni::{
    objects::{JByteArray, JClass, JString},
    sys::jstring,
    JNIEnv,
};
use presage::libsignal_service::protocol::PublicKey;
use url::Url;

// Only accept the provisioning scheme. No URL from camera input is ever fetched.
pub fn provisioning(input: &str) -> Option<Url> {
    if input.len() > 4096
        || !input.is_ascii()
        || input.bytes().any(|b| b.is_ascii_control())
        || !(input.starts_with("sgnl://linkdevice?") || input.starts_with("sgnl://linkdevice/?"))
    {
        return None;
    }
    let url = Url::parse(input).ok()?;
    if url.fragment().is_some() {
        return None;
    }
    let mut id = None;
    let mut key = None;
    for (name, value) in url.query_pairs() {
        match name.as_ref() {
            "uuid" if id.is_none() => id = Some(value.into_owned()),
            "pub_key" if key.is_none() => key = Some(value.replace(' ', "+")),
            "uuid" | "pub_key" => return None,
            _ => (), // Discard optional features, never use an embedded URL.
        }
    }
    let id = id?;
    if id.is_empty()
        || id.len() > 256
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"-_=".contains(&b))
    {
        return None;
    }
    let key = key?;
    let bytes = STANDARD
        .decode(&key)
        .or_else(|_| STANDARD_NO_PAD.decode(&key))
        .or_else(|_| URL_SAFE.decode(&key))
        .or_else(|_| URL_SAFE_NO_PAD.decode(&key))
        .ok()?;
    if bytes.len() != 33 || PublicKey::deserialize(&bytes).is_err() {
        return None;
    }
    let mut clean = Url::parse("sgnl://linkdevice").ok()?;
    clean
        .query_pairs_mut()
        .append_pair("uuid", &id)
        .append_pair("pub_key", &STANDARD.encode(bytes));
    Some(clean)
}

fn read(w: usize, h: usize, data: &[u8]) -> Option<Url> {
    let mut scanner = quircs::Quirc::default();
    let mut found = None;
    for code in scanner.identify(w, h, data).flatten() {
        let Ok(q) = code.decode() else { continue };
        if found.is_some() {
            return None;
        }
        found = Some(provisioning(std::str::from_utf8(&q.payload).ok()?)?);
    }
    found
}

#[no_mangle]
pub extern "system" fn Java_com_github_biphqq3j_gara_1hisoka_Scanner_validate(
    mut env: JNIEnv,
    _: JClass,
    value: JString,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let text: String = env.get_string(&value).ok()?.into();
        let url = provisioning(&text)?;
        Some(env.new_string(url.as_str()).ok()?.into_raw())
    }));
    result.ok().flatten().unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_github_biphqq3j_gara_1hisoka_Scanner_decode(
    env: JNIEnv,
    _: JClass,
    data: JByteArray,
    w: i32,
    h: i32,
) -> jstring {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        if !(80..=1280).contains(&w) || !(80..=1280).contains(&h) {
            return None;
        }
        let frame = env.convert_byte_array(&data).ok()?;
        let url = read(w as usize, h as usize, frame.get(..(w * h) as usize)?)?;
        Some(env.new_string(url.as_str()).ok()?.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(std::ptr::null_mut())
}

#[test]
fn reject_unrelated_or_malformed() {
    for input in [
        "https://example.org",
        "sgnl://linkdevice?uuid=test",
        "sgnl://linkdevice?uuid=../bad&pub_key=abc",
        "sgnl://linkdevice?uuid=1&uuid=2&pub_key=abc",
    ] {
        assert!(provisioning(input).is_none())
    }
}
