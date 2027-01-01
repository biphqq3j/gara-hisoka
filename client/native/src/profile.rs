use anyhow::{ensure, Result};
use presage::libsignal_service::{profile_name::ProfileName, Profile};

pub struct Edit {
    pub name: ProfileName<String>,
    pub about: Option<String>,
    pub emoji: Option<String>,
    pub action: String,
}

fn optional(s: String) -> Option<String> {
    (!s.is_empty()).then_some(s)
}

pub fn parse(json: &str, image: bool) -> Result<Edit> {
    let values: [String; 5] = serde_json::from_str(json)?;
    let [given, family, about, emoji, action] = values.map(|s| s.trim().to_string());
    ensure!([&given, &family, &about, &emoji]
        .iter()
        .all(|s| !s.contains('\0')));
    ensure!(
        !given.is_empty() && given.len() + family.len() + usize::from(!family.is_empty()) <= 257
    );
    ensure!(about.len() <= 512 && emoji.len() <= 32);
    ensure!(
        matches!(action.as_str(), "keep" | "remove" | "replace") && (action == "replace") == image
    );
    Ok(Edit {
        name: ProfileName {
            given_name: given,
            family_name: optional(family),
        },
        about: optional(about),
        emoji: optional(emoji),
        action,
    })
}

pub fn fields(profile: &Profile) -> Result<String> {
    let name = profile.name.as_ref();
    Ok(serde_json::to_string(&[
        name.map(|n| n.given_name.as_str()).unwrap_or_default(),
        name.and_then(|n| n.family_name.as_deref())
            .unwrap_or_default(),
        profile.about.as_deref().unwrap_or_default(),
        profile.about_emoji.as_deref().unwrap_or_default(),
        if profile.avatar.as_ref().is_some_and(|a| !a.is_empty()) {
            "yes"
        } else {
            "no"
        },
    ])?)
}

pub async fn apply(
    db: presage_store_sqlite::SqliteStore,
    edit: Option<Edit>,
    image: Option<crate::photo::Photo>,
) -> Result<(String, Option<Vec<u8>>)> {
    use presage::{libsignal_service::push_service::AvatarWrite, Manager};
    let mut manager = Manager::load_registered(db).await?;
    let reg = manager.registration_data();
    ensure!(reg.device_name.is_none());
    let uuid = reg.service_ids.aci;
    let key = reg.profile_key();
    let profile = if let Some(edit) = edit {
        let mut file;
        let avatar = match image {
            Some(p) => {
                ensure!(p.spec.content_type == "image/jpeg" && p.bytes.len() <= 512 * 1024);
                file = std::io::Cursor::new(p.bytes);
                AvatarWrite::NewAvatar(&mut file)
            }
            None if edit.action == "remove" => AvatarWrite::NoAvatar,
            None => AvatarWrite::RetainAvatar,
        };
        let result = manager
            .set_own_profile(
                edit.name.clone(),
                edit.about.clone(),
                edit.emoji.clone(),
                avatar,
            )
            .await?;
        ensure!(
            result.name.as_ref() == Some(&edit.name)
                && result.about.as_deref().unwrap_or_default()
                    == edit.about.as_deref().unwrap_or_default()
                && result.about_emoji.as_deref().unwrap_or_default()
                    == edit.emoji.as_deref().unwrap_or_default()
        );
        let present = result.avatar.as_ref().is_some_and(|a| !a.is_empty());
        ensure!(edit.action == "keep" || (edit.action == "replace") == present);
        result
    } else {
        manager.own_profile_fresh().await?
    };
    let avatar = if profile.avatar.as_ref().is_some_and(|a| !a.is_empty()) {
        manager
            .retrieve_profile_avatar_by_uuid(uuid, key)
            .await
            .ok()
            .flatten()
    } else {
        None
    };
    Ok((fields(&profile)?, avatar))
}

#[cfg(test)]
pub fn sample() -> Result<()> {
    let name = parse(r#"["密","前島","配達中","✉","keep"]"#, false)?;
    let p = Profile {
        name: Some(name.name),
        about: name.about,
        about_emoji: name.emoji,
        ..Default::default()
    };
    ensure!(fields(&p)? == r#"["密","前島","配達中","✉","no"]"#);
    let clear = parse(r#"["密","","","","remove"]"#, false)?;
    ensure!(clear.action == "remove" && clear.about.is_none() && clear.name.family_name.is_none());
    ensure!(parse(r#"["","","","","remove"]"#, false).is_err());
    ensure!(parse(r#"["名","","","","replace"]"#, false).is_err());
    ensure!(parse(r#"["名","","","","keep"]"#, true).is_err());
    Ok(())
}
#[test]
fn server_profile_with_cleared_fields() {
    use presage::libsignal_service::{
        profile_cipher::ProfileCipher, websocket::profile::SignalServiceProfile,
        zkgroup::profiles::ProfileKey,
    };
    let server: SignalServiceProfile = serde_json::from_value(serde_json::json!({
        "capabilities": {}, "name": null, "avatar": null, "about": "",
        "aboutEmoji": "", "phoneNumberSharing": "AQI=", "paymentAddress": "AwQ="
    }))
    .unwrap();
    assert_eq!(server.phone_number_sharing.as_deref(), Some(&[1, 2][..]));
    assert_eq!(server.payment_address.as_deref(), Some(&[3, 4][..]));
    let cipher = ProfileCipher::new(ProfileKey::create([42; 32]));
    assert!(cipher.decrypt_avatar(&[1]).is_err());
    assert_eq!(
        fields(&cipher.decrypt(server).unwrap()).unwrap(),
        r#"["","","","","no"]"#
    );
}

#[test]
fn optional_profile_fields() {
    sample().unwrap();
    assert!(parse(
        &serde_json::to_string(&["名", "", "", &"文".repeat(180), "keep"]).unwrap(),
        false
    )
    .is_err());
}
