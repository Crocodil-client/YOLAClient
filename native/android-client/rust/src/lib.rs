//! Rust core: state, configuration and allocation-free HUD command generation.

use std::slice;
use std::str;
use std::sync::Mutex;

const CLIENT: u32 = 0;
const WATERMARK: u32 = 1;
const CROSSHAIR: u32 = 2;
const ARRAYLIST: u32 = 3;

const DRAW_TEXT: u32 = 1;
const DRAW_RECT_FILLED: u32 = 2;
const TEXT_CAPACITY: usize = 64;
const MAX_COMMANDS: usize = 16;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct YolaDrawCommand {
    pub kind: u32,
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
    pub color: u32,
    pub size: f32,
    pub text: [u8; TEXT_CAPACITY],
}

impl YolaDrawCommand {
    const fn empty() -> Self {
        Self {
            kind: 0, x: 0.0, y: 0.0, w: 0.0, h: 0.0,
            color: 0, size: 0.0, text: [0; TEXT_CAPACITY],
        }
    }
}

struct State {
    client_enabled: bool,
    watermark_enabled: bool,
    crosshair_enabled: bool,
    arraylist_enabled: bool,
    crosshair_size: i32,
    crosshair_gap: i32,
    crosshair_color: u32,
    watermark: [u8; TEXT_CAPACITY],
    watermark_len: usize,
}

impl State {
    const fn new() -> Self {
        let mut watermark = [0; TEXT_CAPACITY];
        watermark[0] = b'Y';
        watermark[1] = b'O';
        watermark[2] = b'L';
        watermark[3] = b'A';
        watermark[4] = b' ';
        watermark[5] = b'C';
        watermark[6] = b'L';
        watermark[7] = b'I';
        watermark[8] = b'E';
        watermark[9] = b'N';
        watermark[10] = b'T';

        Self {
            client_enabled: true,
            watermark_enabled: true,
            crosshair_enabled: true,
            arraylist_enabled: true,
            crosshair_size: 12,
            crosshair_gap: 6,
            crosshair_color: 0xFFFF_FFFF,
            watermark,
            watermark_len: 11,
        }
    }

    fn watermark_text(&self) -> &str {
        str::from_utf8(&self.watermark[..self.watermark_len]).unwrap_or("YOLA CLIENT")
    }
}

static STATE: Mutex<State> = Mutex::new(State::new());

fn with_state() -> std::sync::MutexGuard<'static, State> {
    STATE.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn copy_text(text: &str, output: &mut [u8; TEXT_CAPACITY]) -> usize {
    output.fill(0);
    let mut length = text.len().min(TEXT_CAPACITY - 1);
    while !text.is_char_boundary(length) {
        length -= 1;
    }
    output[..length].copy_from_slice(&text.as_bytes()[..length]);
    length
}

fn parse_color(value: &str) -> Option<u32> {
    let digits = value.strip_prefix('#')?;
    if digits.len() != 6 {
        return None;
    }
    u32::from_str_radix(digits, 16)
        .ok()
        .map(|rgb| 0xFF00_0000 | (rgb & 0x00FF_FFFF))
}

fn push_rect(out: &mut [YolaDrawCommand], count: &mut usize,
             x: f32, y: f32, w: f32, h: f32, color: u32) {
    if *count >= out.len() { return; }
    out[*count] = YolaDrawCommand {
        kind: DRAW_RECT_FILLED, x, y, w, h, color,
        ..YolaDrawCommand::empty()
    };
    *count += 1;
}

fn push_text(out: &mut [YolaDrawCommand], count: &mut usize,
             x: f32, y: f32, value: &str, color: u32, size: f32) {
    if *count >= out.len() { return; }
    let mut command = YolaDrawCommand {
        kind: DRAW_TEXT, x, y, w: 240.0, h: size + 6.0, color, size,
        ..YolaDrawCommand::empty()
    };
    copy_text(value, &mut command.text);
    out[*count] = command;
    *count += 1;
}

fn draw_watermark(state: &State, out: &mut [YolaDrawCommand]) -> usize {
    if !state.client_enabled || !state.watermark_enabled { return 0; }
    let mut count = 0;
    push_rect(out, &mut count, 18.0, 18.0, 154.0, 32.0, 0xCC1B_1730);
    push_text(out, &mut count, 28.0, 24.0, state.watermark_text(), 0xFFFF_FFFF, 17.0);
    count
}

fn draw_crosshair(state: &State, width: f32, height: f32,
                  out: &mut [YolaDrawCommand]) -> usize {
    if !state.client_enabled || !state.crosshair_enabled || width <= 0.0 || height <= 0.0 {
        return 0;
    }
    let cx = width * 0.5;
    let cy = height * 0.5;
    let arm = state.crosshair_size.clamp(4, 32) as f32;
    let gap = state.crosshair_gap.clamp(0, 24) as f32;
    let thickness = 2.0;
    let color = state.crosshair_color;
    let mut count = 0;
    push_rect(out, &mut count, cx - thickness * 0.5, cy - gap - arm, thickness, arm, color);
    push_rect(out, &mut count, cx - thickness * 0.5, cy + gap, thickness, arm, color);
    push_rect(out, &mut count, cx - gap - arm, cy - thickness * 0.5, arm, thickness, color);
    push_rect(out, &mut count, cx + gap, cy - thickness * 0.5, arm, thickness, color);
    count
}

fn draw_arraylist(state: &State, width: f32, height: f32,
                  out: &mut [YolaDrawCommand]) -> usize {
    if !state.client_enabled || !state.arraylist_enabled || width <= 0.0 || height <= 0.0 {
        return 0;
    }
    let panel_width = 142.0;
    let left = (width - panel_width - 18.0).max(8.0);
    let entries = [
        Some("YOLA CLIENT"),
        if state.watermark_enabled { Some("WATERMARK") } else { None },
        if state.crosshair_enabled { Some("CROSSHAIR") } else { None },
        Some("ARRAYLIST"),
    ];
    let mut count = 0;
    let mut y = 18.0;
    for entry in entries.into_iter().flatten() {
        push_rect(out, &mut count, left, y, panel_width, 22.0, 0xB31B_1730);
        push_text(out, &mut count, left + 8.0, y + 3.0, entry, 0xFFED_EBFF, 13.0);
        y += 24.0;
    }
    count
}

#[no_mangle]
pub extern "C" fn yola_core_init() {
    *with_state() = State::new();
}

#[no_mangle]
pub extern "C" fn yola_core_set_module_enabled(module: u32, enabled: u8) {
    let mut state = with_state();
    let enabled = enabled != 0;
    match module {
        CLIENT => state.client_enabled = enabled,
        WATERMARK => state.watermark_enabled = enabled,
        CROSSHAIR => state.crosshair_enabled = enabled,
        ARRAYLIST => state.arraylist_enabled = enabled,
        _ => {}
    }
}

#[no_mangle]
pub extern "C" fn yola_core_set_config(
    module: u32, key_ptr: *const u8, key_len: usize,
    value_ptr: *const u8, value_len: usize,
) {
    if key_ptr.is_null() || value_ptr.is_null() || key_len == 0 || value_len == 0 {
        return;
    }
    // The C++ adapter keeps both byte ranges alive for the duration of this call.
    let key_bytes = unsafe { slice::from_raw_parts(key_ptr, key_len) };
    let value_bytes = unsafe { slice::from_raw_parts(value_ptr, value_len) };
    let (Ok(key), Ok(value)) = (str::from_utf8(key_bytes), str::from_utf8(value_bytes)) else {
        return;
    };

    let mut state = with_state();
    match (module, key) {
        (WATERMARK, "text") => {
            state.watermark_len = copy_text(value, &mut state.watermark);
        }
        (CROSSHAIR, "size") => {
            if let Ok(parsed) = value.parse::<i32>() {
                state.crosshair_size = parsed.clamp(4, 32);
            }
        }
        (CROSSHAIR, "gap") => {
            if let Ok(parsed) = value.parse::<i32>() {
                state.crosshair_gap = parsed.clamp(0, 24);
            }
        }
        (CROSSHAIR, "color") => {
            if let Some(color) = parse_color(value) { state.crosshair_color = color; }
        }
        _ => {}
    }
}

#[no_mangle]
pub extern "C" fn yola_core_build_hud(
    module: u32, width: f32, height: f32,
    output_ptr: *mut YolaDrawCommand, capacity: usize,
) -> usize {
    if output_ptr.is_null() || capacity == 0 { return 0; }
    let output = unsafe { slice::from_raw_parts_mut(output_ptr, capacity.min(MAX_COMMANDS)) };
    let state = with_state();
    match module {
        WATERMARK => draw_watermark(&state, output),
        CROSSHAIR => draw_crosshair(&state, width, height, output),
        ARRAYLIST => draw_arraylist(&state, width, height, output),
        _ => 0,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_rgb_color() {
        assert_eq!(parse_color("#4A82FF"), Some(0xFF4A_82FF));
    }

    #[test]
    fn rejects_invalid_color() {
        assert_eq!(parse_color("4A82FF"), None);
        assert_eq!(parse_color("#XYZXYZ"), None);
        assert_eq!(parse_color("#123"), None);
    }

    #[test]
    fn text_copy_preserves_utf8() {
        let mut output = [0; TEXT_CAPACITY];
        let len = copy_text("YOLA клиент — mobile", &mut output);
        assert!(str::from_utf8(&output[..len]).is_ok());
        assert!(len < TEXT_CAPACITY);
    }
}
