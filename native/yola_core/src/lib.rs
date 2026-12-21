use std::collections::HashSet;

use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde::Deserialize;

const MAX_PROFILE_BYTES: usize = 64 * 1024;
const MAX_MODULES: usize = 128;
const MAX_SETTINGS_PER_MODULE: usize = 64;
const MAX_SETTING_STRING_BYTES: usize = 128;

const MODULE_CATALOG_JSON: &str = r#"{
  "schema_version": 1,
  "modules": [
    {
      "id": "fps_hud",
      "title": "FPS HUD",
      "category": "HUD",
      "description": "Показывает частоту обновления экрана в тестовой сцене YOLA; FPS Minecraft недоступен без игрового моста."
    },
    {
      "id": "coordinates",
      "title": "Coordinates",
      "category": "HUD",
      "description": "Демонстрационные координаты тестовой сцены YOLA с управлением WASD и кнопками."
    },
    {
      "id": "keystrokes",
      "title": "Keystrokes",
      "category": "HUD",
      "description": "Индикатор нажатий WASD в тестовой сцене YOLA; экранные кнопки и физическая клавиатура."
    },
    {
      "id": "crosshair",
      "title": "Crosshair",
      "category": "Visual",
      "description": "Настраиваемый прицел в окне предпросмотра YOLA."
    },
    {
      "id": "cps_counter",
      "title": "CPS Counter",
      "category": "HUD",
      "description": "Считает нажатия тестовой кнопки за последнюю секунду в YOLA."
    },
    {
      "id": "armor_status",
      "title": "Armor Status",
      "category": "HUD",
      "description": "Демонстрационный индикатор брони с ручной настройкой значения в YOLA."
    },
    {
      "id": "performance_profile",
      "title": "Performance Profile",
      "category": "Performance",
      "description": "Меняет плотность графики тестовой сцены YOLA; не меняет настройки Minecraft."
    }
  ]
}"#;

const KNOWN_MODULE_IDS: &[&str] = &[
    "fps_hud",
    "coordinates",
    "keystrokes",
    "crosshair",
    "cps_counter",
    "armor_status",
    "performance_profile",
];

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

/// Reports the native library's actual host process. It is loaded by YOLA only.
fn runtime_status() -> String {
    format!(
        "YOLA Rust core v{} • ABI {} • процесс YOLA • мост Minecraft не подключён",
        env!("CARGO_PKG_VERSION"),
        std::env::consts::ARCH
    )
}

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

fn is_valid_setting_key(key: &str) -> bool {
    let bytes = key.as_bytes();
    (1..=48).contains(&bytes.len())
        && bytes.iter().all(|byte| {
            byte.is_ascii_lowercase()
                || byte.is_ascii_digit()
                || *byte == b'_'
        })
}

fn validate_setting_value(value: &serde_json::Value) -> bool {
    match value {
        serde_json::Value::Null
        | serde_json::Value::Bool(_)
        | serde_json::Value::Number(_) => true,
        serde_json::Value::String(value) => value.len() <= MAX_SETTING_STRING_BYTES,
        serde_json::Value::Array(_) | serde_json::Value::Object(_) => false,
    }
}

/// Validates a bounded YOLA configuration profile before it is persisted.
/// This does not apply modules to Minecraft.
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
        if !KNOWN_MODULE_IDS.contains(&module.id.as_str()) {
            return "unknown_module_id".to_owned();
        }
        if !seen.insert(module.id) {
            return "duplicate_module_id".to_owned();
        }
        if module.settings.len() > MAX_SETTINGS_PER_MODULE {
            return "too_many_settings".to_owned();
        }
        for (key, value) in module.settings {
            if !is_valid_setting_key(&key) {
                return "invalid_setting_key".to_owned();
            }
            if !validate_setting_value(&value) {
                return "invalid_setting_value".to_owned();
            }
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

#[no_mangle]
pub extern "system" fn Java_com_yola_client_YolaNativeBridge_nativeModuleCatalog(
    env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jstring {
    result_to_jstring(env, MODULE_CATALOG_JSON.to_owned())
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
    fn validates_a_catalog_module_profile() {
        let input = r#"{"schema_version":1,"modules":[{"id":"fps_hud","enabled":true,"settings":{"compact":true}}]}"#;
        assert_eq!(validate_profile(input), "ok");
    }

    #[test]
    fn rejects_duplicate_module_ids() {
        let input = r#"{"schema_version":1,"modules":[{"id":"fps_hud","enabled":true},{"id":"fps_hud","enabled":false}]}"#;
        assert_eq!(validate_profile(input), "duplicate_module_id");
    }

    #[test]
    fn rejects_unknown_module_ids() {
        let input = r#"{"schema_version":1,"modules":[{"id":"injected_module","enabled":true}]}"#;
        assert_eq!(validate_profile(input), "unknown_module_id");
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

    #[test]
    fn rejects_nested_settings_values() {
        let input = r#"{"schema_version":1,"modules":[{"id":"fps_hud","enabled":true,"settings":{"nested":{"value":1}}}]}"#;
        assert_eq!(validate_profile(input), "invalid_setting_value");
    }

    #[test]
    fn catalog_contains_only_registered_module_ids() {
        let catalog: serde_json::Value = serde_json::from_str(MODULE_CATALOG_JSON).unwrap();
        let modules = catalog["modules"].as_array().unwrap();
        assert_eq!(modules.len(), KNOWN_MODULE_IDS.len());
        for module in modules {
            let id = module["id"].as_str().unwrap();
            assert!(KNOWN_MODULE_IDS.contains(&id));
        }
    }
}
