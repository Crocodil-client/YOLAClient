#include <pl/Mod.hpp>
#include <pl/ModMenu.hpp>

#include <algorithm>
#include <charconv>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <string>
#include <string_view>
#include <system_error>
#include <vector>

namespace {

constexpr std::string_view kModuleId = "yola.client.watermark";
constexpr std::uint32_t kPanelColor = 0xD9161022U;
constexpr std::uint32_t kTextColor = 0xFFF7F1FFU;
constexpr std::uint32_t kMutedColor = 0xFFB8AFC8U;

bool parseToggle(std::string_view value, bool fallback) {
    if (value == "true" || value == "1" || value == "on") return true;
    if (value == "false" || value == "0" || value == "off") return false;
    return fallback;
}

float parseScale(std::string_view value, float fallback) {
    const std::string text(value);
    char *end = nullptr;
    const float parsed = std::strtof(text.c_str(), &end);
    if (end == text.c_str() || *end != '\0' || !std::isfinite(parsed)) {
        return fallback;
    }
    return std::clamp(parsed, 0.75f, 1.50f);
}

std::uint32_t parseColor(std::string_view value, std::uint32_t fallback) {
    if (!value.empty() && value.front() == '#') value.remove_prefix(1);
    if (value.size() != 6 && value.size() != 8) return fallback;

    std::uint32_t parsed = 0;
    const auto result = std::from_chars(value.data(), value.data() + value.size(), parsed, 16);
    if (result.ec != std::errc{} || result.ptr != value.data() + value.size()) {
        return fallback;
    }

    return value.size() == 6 ? (0xFF000000U | parsed) : parsed;
}

class YolaClientMod {
public:
    static YolaClientMod &instance() {
        static YolaClientMod instance;
        return instance;
    }

    YolaClientMod() : mSelf(*ll::mod::NativeMod::current()) {}

    bool load() {
        mSelf.getLogger().info("YOLA native client module loaded");
        return true;
    }

    bool enable() {
        const bool registered =
            pl::modmenu::ModuleBuilder(std::string(kModuleId), "YOLA | Watermark")
                .modId(mSelf.getId())
                .description("Native YOLA HUD rendered by the LeviLauncher in-game overlay.")
                .defaultEnabled(true)
                .config("show_watermark", "Show Watermark",
                        pl::modmenu::ConfigType::Toggle, "true")
                .config("scale", "HUD Scale",
                        pl::modmenu::ConfigType::SliderFloat, "1.0", "0.75", "1.50")
                .config("accent_color", "Accent Color",
                        pl::modmenu::ConfigType::Color, "#AA7AFF")
                .onToggle(onModuleToggle)
                .onConfigChanged(onConfigChanged)
                .registerModule();

        if (!registered) {
            mSelf.getLogger().error("Failed to register YOLA Watermark module");
            return false;
        }

        redraw();
        mSelf.getLogger().info("Registered YOLA Watermark in the native Mod Menu");
        return true;
    }

    bool disable() {
        clearDrawCommands();
        pl::modmenu::unregisterModule(kModuleId);
        mSelf.getLogger().info("YOLA native client module disabled");
        return true;
    }

    bool unload() {
        clearDrawCommands();
        pl::modmenu::unregisterModule(kModuleId);
        mSelf.getLogger().info("YOLA native client module unloaded");
        return true;
    }

private:
    ll::mod::NativeMod &mSelf;
    std::mutex mMutex;
    bool mModuleEnabled{true};
    bool mShowWatermark{true};
    float mScale{1.0f};
    std::uint32_t mAccentColor{0xFFAA7AFFU};

    static void onModuleToggle(std::string_view moduleId, bool enabled) {
        if (moduleId != kModuleId) return;
        auto &self = instance();
        {
            std::lock_guard lock(self.mMutex);
            self.mModuleEnabled = enabled;
        }
        self.redraw();
    }

    static void onConfigChanged(std::string_view moduleId,
                                std::string_view key,
                                std::string_view value) {
        if (moduleId != kModuleId) return;
        auto &self = instance();
        {
            std::lock_guard lock(self.mMutex);
            if (key == "show_watermark") {
                self.mShowWatermark = parseToggle(value, self.mShowWatermark);
            } else if (key == "scale") {
                self.mScale = parseScale(value, self.mScale);
            } else if (key == "accent_color") {
                self.mAccentColor = parseColor(value, self.mAccentColor);
            } else {
                return;
            }
        }
        self.redraw();
    }

    void clearDrawCommands() {
        pl::modmenu::submitDrawCommands(kModuleId, {});
    }

    void redraw() {
        bool enabled = false;
        bool showWatermark = false;
        float scale = 1.0f;
        std::uint32_t accent = 0xFFAA7AFFU;

        {
            std::lock_guard lock(mMutex);
            enabled = mModuleEnabled;
            showWatermark = mShowWatermark;
            scale = mScale;
            accent = mAccentColor;
        }

        if (!enabled || !showWatermark) {
            clearDrawCommands();
            return;
        }

        const auto s = [scale](float value) { return value * scale; };
        std::vector<pl::modmenu::DrawCommand> commands;
        commands.reserve(3);

        commands.push_back({
            .type = pl::modmenu::DrawCommandType::RectFilled,
            .x = s(18.0f), .y = s(18.0f), .w = s(216.0f), .h = s(52.0f),
            .color = kPanelColor
        });
        commands.push_back({
            .type = pl::modmenu::DrawCommandType::RectFilled,
            .x = s(18.0f), .y = s(18.0f), .w = s(4.0f), .h = s(52.0f),
            .color = accent
        });
        commands.push_back({
            .type = pl::modmenu::DrawCommandType::Text,
            .x = s(31.0f), .y = s(23.0f),
            .color = kTextColor, .size = s(16.0f),
            .text = "YOLA CLIENT"
        });
        commands.push_back({
            .type = pl::modmenu::DrawCommandType::Text,
            .x = s(31.0f), .y = s(44.0f),
            .color = kMutedColor, .size = s(10.0f),
            .text = "BEDROCK 1.26.40  |  ANDROID"
        });

        pl::modmenu::submitDrawCommands(
            kModuleId,
            std::span<const pl::modmenu::DrawCommand>(commands.data(), commands.size()));
    }
};

} // namespace

PL_REGISTER_MOD(YolaClientMod, YolaClientMod::instance());
