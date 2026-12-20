# YOLA Client — статус проекта

Сборка: GitHub Actions (`.github/workflows/build.yml`) → артефакт `YOLA-Client-1.0.0.apk`.
Статус: код написан, **ещё не компилировался** — первая сборка на GitHub покажет ошибки (если будут).

## Реализовано
- Splash, главный экран (состояния кнопки по реальным данным: Minecraft через PackageManager, SYSTEM_ALERT_WINDOW)
- OverlayService (foreground, specialUse, уведомление с действиями «Показать меню / Скрыть интерфейс / Остановить»)
- Плавающая кнопка: тап / перетаскивание (touch slop), привязка к краю, сохранение позиции, пересчёт при повороте
- HUD-окно FLAG_NOT_TOUCHABLE (не перехватывает касания игры)
- ClickGUI: категории, карточки, избранное, настройки модулей, зависимые настройки
- Модули: Crosshair (7 стилей), Watermark (8 стилей), ArrayList, Clock, Battery, Session Timer, Network, Device, Refresh Rate, Custom Text, Notification HUD
- 15 тем, сохранение настроек (SharedPreferences), экспорт/импорт конфигурации через буфер обмена

## Не реализовано (следующие этапы)
- HUD Editor с перетаскиванием (пока положение — слайдерами X/Y в настройках модуля)
- Полноценный Color Picker (пока палитра), Theme Editor
- Профили LOW/MEDIUM/HIGH, настройка скорости анимаций, анимация закрытия ClickGUI
- Шрифты Manrope/Inter, английская локализация UI, звуки
- Именованные конфигурации (создать/переименовать/удалить)
- Unit-тесты, lint
