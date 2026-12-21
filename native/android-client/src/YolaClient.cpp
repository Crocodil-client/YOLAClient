#include <pl/Mod.hpp>
#include <pl/ModMenu.hpp>

#include <algorithm>
#include <atomic>
#include <charconv>
#include <cstdint>
#include <mutex>
#include <string>
#include <string_view>
#include <vector>

namespace {

constexpr std::string_view kClientModule = "yola.client";
constexpr std::string_view kWatermarkModule = "yola.watermark";
constexpr std::string_view kCrosshairModule = "yola.crosshair";
constexpr std::string_view kArrayListModule = "yola.arraylist";

std::atomic_bool gClientEnabled{true};
std::atomic_bool gWatermarkEnabled{true};
std::atomic_bool gCrosshairEnabled{true};
std::atomic_bool gArrayListEnabled{true};
std::atomic_int gCrosshairSize{12};
std::atomic_int gCrosshairGap{6};
std::atomic<std::uint32_t> gCrosshairColor{0xFFFFFFFFU};

std::mutex gTextMutex;
std::string gWatermarkText{"YOLA CLIENT"};

bool parseInt(std::string_view value, int &result) {
    int parsed{};
    const auto *begin = value.data();
    const auto *end = begin + value.size();
    const auto conversion = std::from_chars(begin, end, parsed);
    if (conversion.ec != std::errc{} || conversion.ptr != end) {
        return false;
    }
    result = parsed;
    return true;
}

bool parseColor(std::string_view value, std::uint32_t &result) {
    if (value.size() != 7 || value.front() != '#') {
        return false;
    }

    std::uint32_t rgb{};
    const auto conversion = std::from_chars(
        value.data() + 1, value.data() + value.size(), rgb, 16);
    if (conversion.ec != std::errc{} ||
        conversion.ptr != value.data() + value.size()) {
        return false;
    }

    result = 0xFF000000U | (rgb & 0x00FFFFFFU);
    return true;
}

pl::modmenu::DrawCommand rect(float x, float y, float width, float height,
                              std::uint32_t color) {
    pl::modmenu::DrawCommand command{};
    command.type = pl::modmenu::DrawCommandType::RectFilled;
    command.x = x;
    command.y = y;
    command.w = width;
    command.h = height;
    command.color = color;
    return command;
}

pl::modmenu::DrawCommand text(float x, float y, std::string value,
                              std::uint32_t color, float size) {
    pl::modmenu::DrawCommand command{};
    command.type = pl::modmenu::DrawCommandType::Text;
    command.x = x;
    command.y = y;
    command.w = 240.0F;
    command.h = size + 6.0F;
    command.color = color;
    command.size = size;
    command.text = std::move(value);
    return command;
}

void clearModuleDrawCommands(std::string_view moduleId) {
    const std::vector<pl::modmenu::DrawCommand> empty;
    pl::modmenu::submitDrawCommands(moduleId, empty);
}

void drawWatermark(bool visible) {
    if (!visible || !gClientEnabled.load()) {
        clearModuleDrawCommands(kWatermarkModule);
        return;
    }

    std::string label;
    {
        std::lock_guard lock(gTextMutex);
        label = gWatermarkText;
    }

    std::vector<pl::modmenu::DrawCommand> commands;
    commands.reserve(2);
    commands.push_back(rect(18.0F, 18.0F, 154.0F, 32.0F, 0xCC1B1730U));
    commands.push_back(text(28.0F, 24.0F, std::move(label),
                            0xFFFFFFFFU, 17.0F));
    pl::modmenu::submitDrawCommands(kWatermarkModule, commands);
}

void drawCrosshair(bool visible) {
    if (!visible || !gClientEnabled.load()) {
        clearModuleDrawCommands(kCrosshairModule);
        return;
    }

    const auto surface = pl::modmenu::getHudSurfaceSize();
    if (surface.width <= 0.0F || surface.height <= 0.0F) {
        clearModuleDrawCommands(kCrosshairModule);
        return;
    }

    const float centerX = surface.width * 0.5F;
    const float centerY = surface.height * 0.5F;
    const float arm = static_cast<float>(
        std::clamp(gCrosshairSize.load(), 4, 32));
    const float gap = static_cast<float>(
        std::clamp(gCrosshairGap.load(), 0, 24));
    constexpr float thickness = 2.0F;
    const auto color = gCrosshairColor.load();

    std::vector<pl::modmenu::DrawCommand> commands;
    commands.reserve(4);
    commands.push_back(rect(centerX - thickness * 0.5F,
                            centerY - gap - arm,
                            thickness, arm, color));
    commands.push_back(rect(centerX - thickness * 0.5F,
                            centerY + gap,
                            thickness, arm, color));
    commands.push_back(rect(centerX - gap - arm,
                            centerY - thickness * 0.5F,
                            arm, thickness, color));
    commands.push_back(rect(centerX + gap,
                            centerY - thickness * 0.5F,
                            arm, thickness, color));
    pl::modmenu::submitDrawCommands(kCrosshairModule, commands);
}

void drawArrayList(bool visible) {
    if (!visible || !gClientEnabled.load()) {
        clearModuleDrawCommands(kArrayListModule);
        return;
    }

    const auto surface = pl::modmenu::getHudSurfaceSize();
    if (surface.width <= 0.0F || surface.height <= 0.0F) {
        clearModuleDrawCommands(kArrayListModule);
        return;
    }

    const float panelWidth = 142.0F;
    const float left = std::max(8.0F, surface.width - panelWidth - 18.0F);
    const float top = 18.0F;
    std::vector<pl::modmenu::DrawCommand> commands;
    commands.reserve(8);

    const std::vector<std::string> enabledModules{
        "YOLA CLIENT",
        gWatermarkEnabled.load() ? "WATERMARK" : "",
        gCrosshairEnabled.load() ? "CROSSHAIR" : "",
        "ARRAYLIST"
    };

    float y = top;
    for (const auto &name : enabledModules) {
        if (name.empty()) {
            continue;
        }
        commands.push_back(rect(left, y, panelWidth, 22.0F, 0xB31B1730U));
        commands.push_back(text(left + 8.0F, y + 3.0F, name,
                                0xFFEDEBFFU, 13.0F));
        y += 24.0F;
    }

    pl::modmenu::submitDrawCommands(kArrayListModule, commands);
}

void refreshHud() {
    const bool clientEnabled = gClientEnabled.load();
    drawWatermark(clientEnabled && gWatermarkEnabled.load());
    drawCrosshair(clientEnabled && gCrosshairEnabled.load());
    drawArrayList(clientEnabled && gArrayListEnabled.load());
}

class YolaClient {
public:
    YolaClient() : mSelf(*ll::mod::NativeMod::current()) {}

    bool load() {
        mSelf.getLogger().info(
            "YOLA native module loaded; target Minecraft Bedrock 1.26.40.");
        return true;
    }

    bool enable() {
        const auto ownerId = mSelf.getId();

        const bool clientRegistered =
            pl::modmenu::ModuleBuilder(
                std::string(kClientModule), "YOLA Client")
                .modId(ownerId)
                .description("Main switch for the YOLA in-game modules.")
                .defaultEnabled(true)
                .onToggle(onModuleToggle)
                .registerModule();

        const bool watermarkRegistered =
            pl::modmenu::ModuleBuilder(
                std::string(kWatermarkModule), "Watermark")
                .modId(ownerId)
                .description("Displays the YOLA label in the HUD.")
                .defaultEnabled(true)
                .onToggle(onModuleToggle)
                .config("text", "Text",
                        pl::modmenu::ConfigType::Text, "YOLA CLIENT")
                .onConfigChanged(onConfigChanged)
                .registerModule();

        const bool crosshairRegistered =
            pl::modmenu::ModuleBuilder(
                std::string(kCrosshairModule), "Crosshair")
                .modId(ownerId)
                .description("Draws a configurable center crosshair.")
                .defaultEnabled(true)
                .onToggle(onModuleToggle)
                .config("size", "Size",
                        pl::modmenu::ConfigType::SliderInt, "12", "4", "32")
                .config("gap", "Gap",
                        pl::modmenu::ConfigType::SliderInt, "6", "0", "24")
                .config("color", "Color",
                        pl::modmenu::ConfigType::Color, "#FFFFFF")
                .onConfigChanged(onConfigChanged)
                .registerModule();

        const bool arrayListRegistered =
            pl::modmenu::ModuleBuilder(
                std::string(kArrayListModule), "ArrayList")
                .modId(ownerId)
                .description("Lists the enabled YOLA HUD modules.")
                .defaultEnabled(true)
                .onToggle(onModuleToggle)
                .registerModule();

        const bool menuButtonVisible =
            pl::modmenu::setFloatingMenuButtonVisible(true);

        if (!clientRegistered || !watermarkRegistered ||
            !crosshairRegistered || !arrayListRegistered) {
            mSelf.getLogger().error(
                "YOLA Mod Menu registration failed: client={} watermark={} "
                "crosshair={} arraylist={}",
                clientRegistered, watermarkRegistered,
                crosshairRegistered, arrayListRegistered);
            unregisterModules();
            return false;
        }

        if (!menuButtonVisible) {
            mSelf.getLogger().warn(
                "LeviLauncher did not confirm the floating Mod Menu button.");
        }

        refreshHud();
        mSelf.getLogger().info(
            "Registered YOLA Client, Watermark, Crosshair and ArrayList.");
        return true;
    }

    bool disable() {
        clearHud();
        unregisterModules();
        mSelf.getLogger().info("YOLA native module disabled.");
        return true;
    }

    bool unload() {
        clearHud();
        unregisterModules();
        mSelf.getLogger().info("YOLA native module unloaded.");
        return true;
    }

private:
    ll::mod::NativeMod &mSelf;

    static void onModuleToggle(std::string_view moduleId, bool enabled) {
        if (moduleId == kClientModule) {
            gClientEnabled = enabled;
        } else if (moduleId == kWatermarkModule) {
            gWatermarkEnabled = enabled;
        } else if (moduleId == kCrosshairModule) {
            gCrosshairEnabled = enabled;
        } else if (moduleId == kArrayListModule) {
            gArrayListEnabled = enabled;
        } else {
            return;
        }
        refreshHud();
    }

    static void onConfigChanged(std::string_view moduleId,
                                std::string_view key,
                                std::string_view value) {
        if (moduleId == kWatermarkModule && key == "text") {
            {
                std::lock_guard lock(gTextMutex);
                gWatermarkText.assign(value.substr(0, 28));
            }
            refreshHud();
            return;
        }

        if (moduleId != kCrosshairModule) {
            return;
        }

        int parsed{};
        if (key == "size" && parseInt(value, parsed)) {
            gCrosshairSize = std::clamp(parsed, 4, 32);
        } else if (key == "gap" && parseInt(value, parsed)) {
            gCrosshairGap = std::clamp(parsed, 0, 24);
        } else if (key == "color") {
            std::uint32_t color{};
            if (parseColor(value, color)) {
                gCrosshairColor = color;
            }
        } else {
            return;
        }

        refreshHud();
    }

    static void clearHud() {
        clearModuleDrawCommands(kWatermarkModule);
        clearModuleDrawCommands(kCrosshairModule);
        clearModuleDrawCommands(kArrayListModule);
    }

    static void unregisterModules() {
        pl::modmenu::unregisterModule(kClientModule);
        pl::modmenu::unregisterModule(kWatermarkModule);
        pl::modmenu::unregisterModule(kCrosshairModule);
        pl::modmenu::unregisterModule(kArrayListModule);
    }
};

} // namespace

PL_REGISTER_MOD(YolaClient, YolaClient::YolaClient())
