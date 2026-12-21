#include <pl/Mod.hpp>
#include <pl/ModMenu.hpp>

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace {
enum : std::uint32_t { Client = 0, Watermark = 1, Crosshair = 2, ArrayList = 3 };
enum class DrawType : std::uint32_t { Text = 1, RectFilled = 2 };

struct YolaDrawCommand {
    std::uint32_t kind;
    float x, y, w, h;
    std::uint32_t color;
    float size;
    std::uint8_t text[64];
};

extern "C" {
void yola_core_init();
void yola_core_set_module_enabled(std::uint32_t, std::uint8_t);
void yola_core_set_config(std::uint32_t, const std::uint8_t *, std::size_t,
                          const std::uint8_t *, std::size_t);
std::size_t yola_core_build_hud(std::uint32_t, float, float,
                                YolaDrawCommand *, std::size_t);
}

constexpr std::string_view kClient = "yola.client";
constexpr std::string_view kWatermark = "yola.watermark";
constexpr std::string_view kCrosshair = "yola.crosshair";
constexpr std::string_view kArrayList = "yola.arraylist";

void clearCommands(std::string_view id) {
    const std::vector<pl::modmenu::DrawCommand> empty;
    pl::modmenu::submitDrawCommands(id, empty);
}

pl::modmenu::DrawCommand convert(const YolaDrawCommand &src) {
    pl::modmenu::DrawCommand dst{};
    dst.x = src.x; dst.y = src.y; dst.w = src.w; dst.h = src.h;
    dst.color = src.color; dst.size = src.size;
    if (src.kind == static_cast<std::uint32_t>(DrawType::Text)) {
        dst.type = pl::modmenu::DrawCommandType::Text;
        const auto end = std::find(std::begin(src.text), std::end(src.text), 0);
        dst.text.assign(reinterpret_cast<const char *>(src.text),
                        static_cast<std::size_t>(end - std::begin(src.text)));
    } else if (src.kind == static_cast<std::uint32_t>(DrawType::RectFilled)) {
        dst.type = pl::modmenu::DrawCommandType::RectFilled;
    }
    return dst;
}

void refreshOne(std::uint32_t coreId, std::string_view menuId,
                float width, float height) {
    std::array<YolaDrawCommand, 16> native{};
    const auto count = std::min(
        yola_core_build_hud(coreId, width, height, native.data(), native.size()),
        native.size());
    std::vector<pl::modmenu::DrawCommand> commands;
    commands.reserve(count);
    for (std::size_t i = 0; i < count; ++i) commands.push_back(convert(native[i]));
    pl::modmenu::submitDrawCommands(menuId, commands);
}

void refreshHud() {
    const auto size = pl::modmenu::getHudSurfaceSize();
    const float width = std::max(0.0F, size.width);
    const float height = std::max(0.0F, size.height);
    refreshOne(Watermark, kWatermark, width, height);
    refreshOne(Crosshair, kCrosshair, width, height);
    refreshOne(ArrayList, kArrayList, width, height);
}

std::uint32_t coreId(std::string_view id) {
    if (id == kClient) return Client;
    if (id == kWatermark) return Watermark;
    if (id == kCrosshair) return Crosshair;
    if (id == kArrayList) return ArrayList;
    return UINT32_MAX;
}

class YolaClient {
public:
    YolaClient() : self(*ll::mod::NativeMod::current()) {}
    bool load() {
        yola_core_init();
        self.getLogger().info("YOLA Rust core loaded for Bedrock 1.26.40.");
        return true;
    }
    bool enable() {
        const auto owner = self.getId();
        const bool a = pl::modmenu::ModuleBuilder(std::string(kClient), "YOLA Client")
            .modId(owner).description("Main YOLA switch.").defaultEnabled(true)
            .onToggle(onToggle).registerModule();
        const bool b = pl::modmenu::ModuleBuilder(std::string(kWatermark), "Watermark")
            .modId(owner).description("YOLA HUD label.").defaultEnabled(true)
            .onToggle(onToggle)
            .config("text", "Text", pl::modmenu::ConfigType::Text, "YOLA CLIENT")
            .onConfigChanged(onConfig).registerModule();
        const bool c = pl::modmenu::ModuleBuilder(std::string(kCrosshair), "Crosshair")
            .modId(owner).description("Configurable center crosshair.").defaultEnabled(true)
            .onToggle(onToggle)
            .config("size", "Size", pl::modmenu::ConfigType::SliderInt, "12", "4", "32")
            .config("gap", "Gap", pl::modmenu::ConfigType::SliderInt, "6", "0", "24")
            .config("color", "Color", pl::modmenu::ConfigType::Color, "#FFFFFF")
            .onConfigChanged(onConfig).registerModule();
        const bool d = pl::modmenu::ModuleBuilder(std::string(kArrayList), "ArrayList")
            .modId(owner).description("Enabled YOLA HUD modules.").defaultEnabled(true)
            .onToggle(onToggle).registerModule();

        pl::modmenu::setFloatingMenuButtonVisible(true);
        if (!(a && b && c && d)) {
            self.getLogger().error("Failed to register one or more YOLA modules.");
            unregisterModules();
            return false;
        }
        refreshHud();
        return true;
    }
    bool disable() { clearHud(); unregisterModules(); return true; }
    bool unload() { clearHud(); unregisterModules(); return true; }

private:
    ll::mod::NativeMod &self;

    static void onToggle(std::string_view id, bool enabled) {
        const auto module = coreId(id);
        if (module == UINT32_MAX) return;
        yola_core_set_module_enabled(module, enabled ? 1 : 0);
        refreshHud();
    }
    static void onConfig(std::string_view id, std::string_view key, std::string_view value) {
        const auto module = coreId(id);
        if (module == UINT32_MAX || key.empty() || value.empty()) return;
        yola_core_set_config(module,
            reinterpret_cast<const std::uint8_t *>(key.data()), key.size(),
            reinterpret_cast<const std::uint8_t *>(value.data()), value.size());
        refreshHud();
    }
    static void clearHud() {
        clearCommands(kWatermark); clearCommands(kCrosshair); clearCommands(kArrayList);
    }
    static void unregisterModules() {
        pl::modmenu::unregisterModule(kClient);
        pl::modmenu::unregisterModule(kWatermark);
        pl::modmenu::unregisterModule(kCrosshair);
        pl::modmenu::unregisterModule(kArrayList);
    }
};
} // namespace

PL_REGISTER_MOD(YolaClient, YolaClient::YolaClient())
