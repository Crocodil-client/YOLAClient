use std::collections::HashSet;

use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde::Deserialize;

const MAX_PROFILE_BYTES: usize = 64 * 1024;
const MAX_MODULES: usize = 128;
const MAX_SETTINGS_PER_MODULE: usize = 64;

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
struct ConfigProfile {
    schema_version: u32,
    modules: Vec<ModuleConfig>,
}

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
struct ModuleConfig {
    id: String,
    enabled: bool,
    #[serde(default)]
    settings: serde_json::Map<String, serde_json::Value>,
}

/// Returns a truthful status for the native library running inside YOLA itself.
/// This does not imply that the library is loaded by Minecraft.
fn runtime_status() -> String {
    format!(
        "YOLA Rust core v{} • ABI {} • процесс YOLA • мост Minecraft не подключён",
        env!("CARGO_PKG_VERSION"),
        std::env::consts::ARCH
    )
}

/// Accept only short, stable identifiers suitable for a future module registry.
fn is_valid_module_id(id: &str) -> bool {
    let bytes = id.as_bytes();
    (1..=48).contains(&bytes.len())
        && bytes.iter().all(|byte| {
            byte.is_ascii_lowercase()
                || byte.is_ascii_digit()
                || *byte == b'_'
                || *byte == b'-'
        })
}

/// Validate a bounded profile before it is persisted or passed to a future adapter.
/// No profile is applied to Minecraft by this core.
fn validate_profile(input: &str) -> String {
    if input.len() > MAX_PROFILE_BYTES {
        return "profile_too_large".to_owned();
    }

    let profile: ConfigProfile = match serde_json::from_str(input) {
        Ok(profile) => profile,
        Err(_) => return "invalid_json_or_schema".to_owned(),
    };

    if profile.schema_version != 1 {
        return "unsupported_schema_version".to_owned();
    }

    if profile.modules.len() > MAX_MODULES {
        return "too_many_modules".to_owned();
    }

    let mut seen = HashSet::with_capacity(profile.modules.len());
    for module in profile.modules {
        if !is_valid_module_id(&module.id) {
            return "invalid_module_id".to_owned();
        }
        if !seen.insert(module.id) {
            return "duplicate_module_id".to_owned();
        }
        if module.settings.len() > MAX_SETTINGS_PER_MODULE {
            return "too_many_settings".to_owned();
        }
        let _enabled = module.enabled;
    }

    "ok".to_owned()
}

fn result_to_jstring(mut env: JNIEnv<'_>, value: String) -> jstring {
    match env.new_string(value) {
        Ok(java_string) => java_string.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_yola_client_YolaNativeBridge_nativeRuntimeStatus(
    env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jstring {
    result_to_jstring(env, runtime_status())
}

#[no_mangle]
pub extern "system" fn Java_com_yola_client_YolaNativeBridge_nativeValidateProfile(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    profile_json: JString<'_>,
) -> jstring {
    let result = match env.get_string(&profile_json) {
        Ok(value) => validate_profile(&value.to_string_lossy()),
        Err(_) => "invalid_jni_string".to_owned(),
    };
    result_to_jstring(env, result)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn accepts_safe_module_identifiers() {
        assert!(is_valid_module_id("fps_hud"));
        assert!(is_valid_module_id("crosshair-2"));
        assert!(!is_valid_module_id("../bad"));
        assert!(!is_valid_module_id("UpperCase"));
        assert!(!is_valid_module_id(""));
    }

    #[test]
    fn validates_a_basic_profile() {
        let input = r#"{"schema_version":1,"modules":[{"id":"fps_hud","enabled":true,"settings":{"compact":true}}]}"#;
        assert_eq!(validate_profile(input), "ok");
    }

    #[test]
    fn rejects_duplicate_module_ids() {
        let input = r#"{"schema_version":1,"modules":[{"id":"fps_hud","enabled":true},{"id":"fps_hud","enabled":false}]}"#;
        assert_eq!(validate_profile(input), "duplicate_module_id");
    }

    #[test]
    fn rejects_unknown_schema_versions() {
        let input = r#"{"schema_version":2,"modules":[]}"#;
        assert_eq!(validate_profile(input), "unsupported_schema_version");
    }

    #[test]
    fn rejects_oversized_profiles() {
        let input = " ".repeat(MAX_PROFILE_BYTES + 1);
        assert_eq!(validate_profile(&input), "profile_too_large");
    }

    #[test]
    fn rejects_unknown_profile_fields() {
        let input = r#"{"schema_version":1,"modules":[],"unexpected":true}"#;
        assert_eq!(validate_profile(input), "invalid_json_or_schema");
    }
}
