// Only numeric status codes cross JNI. Never return service errors or challenge data.
use presage::{
    libsignal_service::prelude::{phonenumber::PhoneNumber, ServiceError},
    Error,
};
use presage_store_sqlite::SqliteStoreError;

pub const READY: i32 = 1;
pub const WAIT: i32 = 2;
pub const BAD_PHONE: i32 = -10;
pub const CAPTCHA: i32 = -11;
pub const PUSH: i32 = -12;
pub const LOCK: i32 = -13;
pub const LIMIT: i32 = -14;
pub const BAD_CODE: i32 = -15;
pub const EXPIRED: i32 = -16;
pub const REFUSED: i32 = -17;
pub const UNCERTAIN: i32 = -18;
pub const OTHER_ACCOUNT: i32 = -19;
pub const FAILED: i32 = -20;

pub fn phone(input: &str) -> Result<PhoneNumber, i32> {
    let digits = input.strip_prefix('+').ok_or(BAD_PHONE)?;
    if !(7..=15).contains(&digits.len()) || !digits.bytes().all(|b| b.is_ascii_digit()) {
        return Err(BAD_PHONE);
    }
    let number = input.parse::<PhoneNumber>().map_err(|_| BAD_PHONE)?;
    if !number.is_valid() || number.to_string() != input {
        return Err(BAD_PHONE);
    }
    Ok(number)
}
pub fn valid_code(s: &str) -> bool {
    s.len() == 6 && s.bytes().all(|b| b.is_ascii_digit())
}

pub fn classify(err: Error<SqliteStoreError>) -> i32 {
    use ServiceError as S;
    match err {
        Error::ProvisioningError(
            presage::libsignal_service::provisioning::ProvisioningError::ServiceError(e),
        ) => classify(Error::ServiceError(e)),
        Error::AlreadyRegisteredError => OTHER_ACCOUNT,
        Error::CaptchaRequired | Error::ServiceError(S::TokenNotAccepted(_)) => CAPTCHA,
        Error::PushChallengeRequired => PUSH,
        Error::UnverifiedRegistrationSession
        | Error::ServiceError(S::InvalidDeviceVerificationCode) => BAD_CODE,
        Error::ServiceError(S::Locked(_)) => LOCK,
        Error::ServiceError(S::UnhandledResponseCode { status, .. }) if status.as_u16() == 423 => {
            LOCK
        }
        Error::ServiceError(
            S::RateLimitExceeded { .. } | S::VerificationSessionRateLimited { .. },
        ) => LIMIT,
        Error::ServiceError(S::NoSuchSession | S::InvalidVerificationSessionId) => EXPIRED,
        Error::RequestingCodeForbidden(_)
        | Error::ServiceError(S::VerificationDeliveryFailed(_) | S::InvalidTransportMode(_)) => {
            REFUSED
        }
        _ => FAILED,
    }
}

pub mod live {
    use super::*;
    use presage::{
        libsignal_service::{configuration::SignalServers, protocol::IdentityKeyStore},
        manager::{PendingSms, RegistrationOptions},
        store::{StateStore, Store},
        Manager,
    };
    use presage_store_sqlite::SqliteStore;
    use std::{
        fs,
        path::PathBuf,
        sync::Mutex,
        time::{Duration, Instant},
    };

    struct Session {
        since: Instant,
        sms: PendingSms,
    }
    static SMS: Mutex<Option<Session>> = Mutex::new(None);
    fn marker(path: &str) -> PathBuf {
        PathBuf::from(format!("{path}.confirming"))
    }
    fn expire() {
        let mut slot = SMS.lock().unwrap();
        if slot
            .as_ref()
            .is_some_and(|s| s.since.elapsed() >= Duration::from_secs(600))
        {
            slot.take();
        }
    }

    pub async fn status(db: &SqliteStore, path: &str) -> i32 {
        match db.load_registration_data().await {
            Ok(Some(data))
                if data.device_name.is_none()
                    && data.signal_servers == SignalServers::Production =>
            {
                if db
                    .aci_protocol_store()
                    .get_identity_key_pair()
                    .await
                    .is_err()
                    || db
                        .pni_protocol_store()
                        .get_identity_key_pair()
                        .await
                        .is_err()
                {
                    return -163;
                }
                READY
            }
            Ok(Some(_)) => OTHER_ACCOUNT,
            Err(_) => -160,
            Ok(None) => {
                if marker(path).try_exists().unwrap_or(true) {
                    return UNCERTAIN;
                }
                expire();
                if SMS.lock().unwrap().is_some() {
                    WAIT
                } else {
                    0
                }
            }
        }
    }

    pub async fn request(db: SqliteStore, path: &str, input: &str, captcha: &str) -> i32 {
        let state = status(&db, path).await;
        if state != 0 {
            return state;
        }
        let Ok(phone_number) = phone(input) else {
            return BAD_PHONE;
        };
        let captcha = if captcha.is_empty() {
            None
        } else if captcha.starts_with("signalcaptcha://")
            && captcha.len() < 16384
            && !captcha.contains(char::is_whitespace)
        {
            Some(captcha)
        } else {
            return CAPTCHA;
        };
        let opts = RegistrationOptions {
            signal_servers: SignalServers::Production,
            phone_number,
            captcha,
            use_voice_call: false,
            force: false,
        };
        match Manager::register(db, opts).await {
            Ok(manager) => {
                *SMS.lock().unwrap() = Some(Session {
                    since: Instant::now(),
                    sms: manager.pause_for_sms(),
                });
                WAIT
            }
            Err(e) => classify(e),
        }
    }

    pub fn forget() {
        SMS.lock().unwrap().take();
    }

    pub async fn confirm(db: SqliteStore, path: &str, code: &str) -> i32 {
        if !valid_code(code) {
            return BAD_CODE;
        }
        match status(&db, path).await {
            WAIT => (),
            0 => return EXPIRED,
            n => return n,
        }
        let Some(session) = SMS.lock().unwrap().take() else {
            return EXPIRED;
        };
        let manager = match session.sms.resume(db.clone()).await {
            Ok(m) => m,
            Err(e) => {
                *SMS.lock().unwrap() = Some(session);
                return classify(e);
            }
        };
        // A killed process or cancelled future must not retry a possibly completed registration.
        let flag = marker(path);
        if fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&flag)
            .and_then(|f| f.sync_all())
            .is_err()
        {
            return -161;
        }
        let code = match manager.confirm_verification_code(code).await {
            Ok(_) => status(&db, path).await,
            Err(e) => classify(e),
        };
        if !matches!(code, READY | LOCK | BAD_CODE | LIMIT | EXPIRED | REFUSED) {
            return UNCERTAIN;
        }
        if fs::remove_file(flag).is_err() && code != READY {
            return UNCERTAIN;
        }
        if matches!(code, BAD_CODE | LIMIT) {
            *SMS.lock().unwrap() = Some(session)
        }
        code
    }
}

#[cfg(test)]
pub mod mock {
    use super::*;
    use std::sync::atomic::{AtomicI32, Ordering};
    static STATE: AtomicI32 = AtomicI32::new(0);
    pub fn run(op: i32, input: &str, code: &str) -> i32 {
        let prior = STATE.load(Ordering::SeqCst);
        match op {
            5 => prior,
            6 if prior == 0 => {
                if input != "+12025550123" || phone(input).is_err() {
                    return BAD_PHONE;
                }
                STATE.store(WAIT, Ordering::SeqCst);
                WAIT
            }
            7 if prior == WAIT => {
                if !valid_code(code) || code != "123456" {
                    return BAD_CODE;
                }
                STATE.store(READY, Ordering::SeqCst);
                READY
            }
            8 => {
                STATE.store(0, Ordering::SeqCst);
                0
            }
            9 => classify(Error::CaptchaRequired),
            10=>classify(Error::ProvisioningError(
            presage::libsignal_service::provisioning::ProvisioningError::ServiceError(
            ServiceError::Locked(presage::libsignal_service::websocket::registration::RegistrationLockFailure{
              length:None,time_remaining:None,svr1_credentials:None,svr2_credentials:None
            })))) ,
            11 => classify(Error::ServiceError(ServiceError::RateLimitExceeded {
                retry_after: None,
            })),
            _ => REFUSED,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn responses() {
        use mock::run;
        assert_eq!(run(8, "", ""), 0);
        assert_eq!(run(7, "", "123456"), REFUSED);
        assert_eq!(run(6, "+12025550123", ""), WAIT);
        assert_eq!(run(6, "+12025550123", ""), REFUSED);
        assert_eq!(run(7, "", "12345"), BAD_CODE);
        assert_eq!(run(7, "", "123456"), READY);
        assert_eq!(run(7, "", "123456"), REFUSED);
        assert_eq!(run(9, "", ""), CAPTCHA);
        assert_eq!(run(10, "", ""), LOCK);
        assert_eq!(run(11, "", ""), LIMIT);
        assert_eq!(classify(Error::PushChallengeRequired), PUSH);
        assert_eq!(classify(Error::UnverifiedRegistrationSession), BAD_CODE);
        assert_eq!(
            classify(Error::ServiceError(ServiceError::NoSuchSession)),
            EXPIRED
        );
        assert_eq!(
            classify(Error::ServiceError(ServiceError::Locked(
                presage::libsignal_service::websocket::registration::RegistrationLockFailure {
                    length: None,
                    time_remaining: None,
                    svr1_credentials: None,
                    svr2_credentials: None
                }
            ))),
            LOCK
        );
    }
    #[test]
    fn strict_inputs() {
        assert!(phone("+12025550123").is_ok());
        for s in [
            "",
            "abc",
            "+00000000",
            "090",
            "+813-000-0000",
            "+12025550123ext1",
        ] {
            assert!(phone(s).is_err())
        }
        for s in ["", "00000", "12345a", "１２３４５６", "1234567"] {
            assert!(!valid_code(s))
        }
        assert!(valid_code("000001"));
    }
}
