package com.yola.client.runtime

import android.app.Activity
import android.os.Build
import org.chimeramc.client.core.mods.ModManager
import org.chimeramc.client.preloader.PreloaderInput
import org.chimeramc.client.preloader.PreloaderMenu
import org.json.JSONArray
import org.json.JSONObject

/**
 * Process-local coordinator for YOLA's embedded Bedrock native backend.
 *
 * A future host Activity must be owned by YOLA and host the imported, user-owned
 * Bedrock runtime in this same process. This API intentionally has no operation
 * that targets the separately installed com.mojang.minecraftpe application.
 */
object YolaNativeRuntime {
    enum class Phase {
        NOT_LOADED,
        LIBRARY_LOADED,
        GAME_ACTIVITY_ATTACHED,
        MENU_REQUESTED,
        MENU_LIVE,
        UNSUPPORTED_ABI,
        FAILED
    }

    data class Status(
        val phase: Phase,
        val abi: String,
        val menuLive: Boolean,
        val menuReason: String,
        val error: String?
    )

    private val lock = Any()

    @Volatile
    private var phase: Phase = Phase.NOT_LOADED

    @Volatile
    private var errorMessage: String? = null

    @Volatile
    private var menuReason: String = "Игровая Activity ещё не подключена."

    private var activityAttached: Boolean = false

    /**
     * Loads SweetLoader into the current YOLA process only.
     * This does not start Minecraft or attach to another app.
     */
    fun loadBackend(): Status = synchronized(lock) {
        if (phase != Phase.NOT_LOADED) return@synchronized statusLocked()

        if ("arm64-v8a" !in Build.SUPPORTED_ABIS) {
            phase = Phase.UNSUPPORTED_ABI
            errorMessage = "Нативный игровой backend собран только для arm64-v8a."
            return@synchronized statusLocked()
        }

        try {
            System.loadLibrary("sweetloader")
            phase = Phase.LIBRARY_LOADED
            errorMessage = null
            menuReason = "Нативный backend загружен; игровой host ещё не запущен."
        } catch (failure: LinkageError) {
            phase = Phase.FAILED
            errorMessage = failure.message ?: failure.javaClass.simpleName
        } catch (failure: SecurityException) {
            phase = Phase.FAILED
            errorMessage = failure.message ?: failure.javaClass.simpleName
        }
        statusLocked()
    }

    /**
     * Attaches SweetLoader to a YOLA-owned Activity hosting the imported Bedrock runtime.
     * The host must call onGameFrame() from the game's own frame callback.
     */
    fun attachGameActivity(activity: Activity): Status = synchronized(lock) {
        check(phase == Phase.LIBRARY_LOADED) {
            "SweetLoader must be loaded before attaching the hosted game Activity (phase=$phase)."
        }

        try {
            PreloaderInput.attachActivity(activity)
            activityAttached = true
            phase = Phase.GAME_ACTIVITY_ATTACHED
            ModManager.armGameHookInstall()
            PreloaderMenu.install()
            phase = Phase.MENU_REQUESTED
            menuReason = "Ожидание первого кадра игры и GLES present boundary."
            errorMessage = null
        } catch (failure: LinkageError) {
            runCatching { PreloaderInput.detachActivity() }
            activityAttached = false
            phase = Phase.FAILED
            errorMessage = failure.message ?: failure.javaClass.simpleName
        } catch (failure: RuntimeException) {
            runCatching { PreloaderInput.detachActivity() }
            phase = Phase.FAILED
            errorMessage = failure.message ?: failure.javaClass.simpleName
        }
        statusLocked()
    }

    /**
     * Called by the hosted game's frame callback, not by the launcher preview.
     * SweetLoader installs the generic EGL present seam before build-specific hooks.
     */
    fun onGameFrame(): Status = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) {
            return@synchronized statusLocked()
        }

        try {
            ModManager.pumpGameHookInstall()
            val nativeStatus = JSONObject(PreloaderMenu.status())
            val live = nativeStatus.optBoolean("live", false)
            menuReason = nativeStatus.optString(
                "reason",
                "Нативное меню ещё не сообщило состояние."
            )
            phase = if (live) Phase.MENU_LIVE else Phase.MENU_REQUESTED
            errorMessage = null
        } catch (failure: LinkageError) {
            phase = Phase.FAILED
            errorMessage = failure.message ?: failure.javaClass.simpleName
        } catch (failure: RuntimeException) {
            phase = Phase.FAILED
            errorMessage = failure.message ?: failure.javaClass.simpleName
        }
        statusLocked()
    }

    fun dispatchTouch(action: Int, pointerId: Int, x: Float, y: Float, width: Float, height: Float): Boolean = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return@synchronized false
        if (PreloaderMenu.isOpen()) {
            PreloaderMenu.pushTouch(action, x, y, width, height)
            true
        } else {
            PreloaderInput.onTouch(action, pointerId, x, y)
        }
    }

    fun dispatchKeyEvent(keyCode: Int, unicodeChar: Int, isKeyDown: Boolean): Boolean = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return@synchronized false
        PreloaderInput.onKeyEvent(keyCode, unicodeChar, isKeyDown)
    }

    fun dispatchTextInput(text: String): Boolean = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return@synchronized false
        PreloaderInput.onTextInput(text)
    }

    fun dispatchMouse(button: Int, isDown: Boolean): Boolean = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return@synchronized false
        PreloaderInput.onMouse(button, isDown)
    }

    fun pushMenuTouch(action: Int, x: Float, y: Float, width: Float, height: Float) {
        synchronized(lock) {
            if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return
            PreloaderMenu.pushTouch(action, x, y, width, height)
        }
    }

    fun setMenuOpen(open: Boolean) {
        synchronized(lock) {
            if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return
            PreloaderMenu.setOpen(open)
        }
    }

    /**
     * Converts YOLA's launcher catalogue into SweetLoader's native menu schema.
     * Current YOLA catalogue entries are preview-only, so they are deliberately
     * marked unavailable instead of presenting app-side demo toggles as game modules.
     */
    fun setModuleCatalogue(json: String): Boolean = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return@synchronized false

        try {
            val source = JSONObject(json)
            val sourceModules = source.optJSONArray("modules") ?: return@synchronized false
            val nativeModules = JSONArray()

            for (index in 0 until sourceModules.length()) {
                val item = sourceModules.optJSONObject(index) ?: continue
                val id = item.optString("id").trim()
                val title = item.optString("title").trim()
                if (id.isEmpty() || title.isEmpty()) continue

                nativeModules.put(
                    JSONObject()
                        .put("stable_key", id)
                        .put("name", title)
                        .put("description", item.optString("description"))
                        .put("group", item.optString("category", "General"))
                        .put("enabled", false)
                        .put("favorite", false)
                        .put("has_config", false)
                        .put("unavailable", "YOLA preview-only module; the in-game feature is not connected yet.")
                        .put("configs", JSONArray())
                )
            }

            val nativeCatalogue = JSONObject().put("modules", nativeModules)
            if (nativeModules.length() == 0) {
                nativeCatalogue.put("empty_reason", "No validated YOLA module catalogue entries were supplied.")
            }
            PreloaderMenu.setCatalogue(nativeCatalogue.toString())
        } catch (_: Exception) {
            false
        }
    }

    fun drainMenuEvents(): String = synchronized(lock) {
        if (phase != Phase.MENU_REQUESTED && phase != Phase.MENU_LIVE) return@synchronized "[]"
        PreloaderMenu.drainEvents()
    }

    /** Call from the hosted Activity's onDestroy cleanup path. */
    fun detachGameActivity(): Status = synchronized(lock) {
        if (activityAttached) {
            runCatching { PreloaderInput.detachActivity() }
            activityAttached = false
            phase = Phase.LIBRARY_LOADED
            menuReason = "Игровая Activity отключена."
        }
        statusLocked()
    }

    fun status(): Status = synchronized(lock) { statusLocked() }

    private fun statusLocked(): Status = Status(
        phase = phase,
        abi = if ("arm64-v8a" in Build.SUPPORTED_ABIS) "arm64-v8a" else Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
        menuLive = phase == Phase.MENU_LIVE,
        menuReason = menuReason,
        error = errorMessage
    )
}
