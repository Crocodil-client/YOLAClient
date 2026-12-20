import { world, system } from "@minecraft/server";
import { ActionFormData, ModalFormData } from "@minecraft/server-ui";

const MENU_ITEM = "minecraft:compass";
const playerSettings = new Map();

function getSettings(player) {
  let settings = playerSettings.get(player.id);
  if (!settings) {
    settings = {
      enabled: true,
      watermark: true,
      coordinates: true,
      hudWasDrawn: false,
    };
    playerSettings.set(player.id, settings);
  }
  return settings;
}

function sendMessage(player, message) {
  try {
    player.sendMessage(message);
  } catch (error) {
    console.warn(`[YOLA] Не удалось отправить сообщение: ${error}`);
  }
}

function clearHud(player, settings) {
  if (!settings.hudWasDrawn) return;
  try {
    player.onScreenDisplay.setActionBar("");
  } catch (error) {
    console.warn(`[YOLA] Не удалось очистить Action Bar: ${error}`);
  }
  settings.hudWasDrawn = false;
}

function openHudSettings(player) {
  const settings = getSettings(player);
  const form = new ModalFormData()
    .title("YOLA | HUD")
    .toggle("Водяной знак YOLA", { defaultValue: settings.watermark })
    .toggle("Координаты (XYZ)", { defaultValue: settings.coordinates });

  form.show(player).then((response) => {
    if (response.canceled || !response.formValues) return;

    settings.watermark = Boolean(response.formValues[0]);
    settings.coordinates = Boolean(response.formValues[1]);
    if (!settings.watermark && !settings.coordinates) {
      clearHud(player, settings);
    }
    sendMessage(player, "§dYOLA §7Настройки HUD сохранены.");
  }).catch((error) => {
    console.warn(`[YOLA] Ошибка формы HUD: ${error}`);
    sendMessage(player, "§cYOLA: не удалось открыть настройки HUD.");
  });
}

function openAbout(player) {
  new ActionFormData()
    .title("YOLA Client Preview")
    .body(
      "§dYOLA §7для Bedrock 26.40\n\n" +
      "Это внутриигровой прототип на Script API.\n" +
      "Меню: используй компас.\n" +
      "HUD: водяной знак и координаты в Action Bar.\n\n" +
      "Набор должен быть активирован в текущем мире. Это не нативный клиент; в мирах без активного набора он не работает."
    )
    .button("Назад")
    .show(player)
    .then((response) => {
      if (!response.canceled) openMainMenu(player);
    })
    .catch((error) => {
      console.warn(`[YOLA] Ошибка окна информации: ${error}`);
    });
}

function openMainMenu(player) {
  const settings = getSettings(player);
  const hudLabel = settings.enabled ? "Выключить HUD" : "Включить HUD";

  new ActionFormData()
    .title("§dYOLA CLIENT")
    .body("§7Minecraft Bedrock 26.40 | Android preview\n§fВыбери раздел:")
    .button("Модули HUD")
    .button(hudLabel)
    .button("О проекте YOLA")
    .show(player)
    .then((response) => {
      if (response.canceled) return;

      if (response.selection === 0) {
        openHudSettings(player);
      } else if (response.selection === 1) {
        settings.enabled = !settings.enabled;
        if (!settings.enabled) clearHud(player, settings);
        sendMessage(player, settings.enabled ? "§dYOLA §aHUD включён." : "§dYOLA §cHUD выключен.");
      } else if (response.selection === 2) {
        openAbout(player);
      }
    })
    .catch((error) => {
      console.warn(`[YOLA] Ошибка главного меню: ${error}`);
      sendMessage(player, "§cYOLA: не удалось открыть меню. Закрой другие окна и попробуй снова.");
    });
}

world.afterEvents.itemUse.subscribe((event) => {
  if (event.itemStack.typeId !== MENU_ITEM) return;

  // Формы открываются вне обработчика события использования предмета.
  system.run(() => openMainMenu(event.source));
});

// Action Bar обновляется два раза в секунду, пока включён хотя бы один модуль.
system.runInterval(() => {
  for (const player of world.getPlayers()) {
    const settings = playerSettings.get(player.id);
    if (!settings) continue;

    if (!settings.enabled || (!settings.watermark && !settings.coordinates)) {
      clearHud(player, settings);
      continue;
    }

    const segments = [];
    if (settings.watermark) segments.push("§dYOLA");

    if (settings.coordinates) {
      const location = player.location;
      const x = Math.floor(location.x);
      const y = Math.floor(location.y);
      const z = Math.floor(location.z);
      segments.push(`§7XYZ §f${x} ${y} ${z}`);
    }

    try {
      player.onScreenDisplay.setActionBar(segments.join(" §8| "));
      settings.hudWasDrawn = true;
    } catch (error) {
      console.warn(`[YOLA] Ошибка обновления HUD: ${error}`);
    }
  }
}, 10);

console.warn("[YOLA] Прототип для Bedrock 26.40 загружен.");
