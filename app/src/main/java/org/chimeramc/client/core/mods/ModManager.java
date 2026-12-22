package org.chimeramc.client.core.mods;

/**
 * Minimal SweetLoader game-hook lifecycle JNI surface for YOLA's future hosted game Activity.
 */
public final class ModManager {
    private ModManager() {}

    /** Enables loaded native mods and arms deferred game-hook installation. */
    public static void armGameHookInstall() {
        nativeEnableLoadedMods();
    }

    /** Must be pumped from the hosted game's frame callback. */
    public static boolean pumpGameHookInstall() {
        return nativePumpGameHookInstall();
    }

    private static native void nativeEnableLoadedMods();
    private static native boolean nativePumpGameHookInstall();
}
