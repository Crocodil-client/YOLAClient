package org.chimeramc.client.preloader;

/**
 * Thin YOLA adapter for SweetLoader's in-game Dear ImGui menu JNI surface.
 *
 * The caller must be the hosted game Activity in the same process as Bedrock.
 * The menu is drawn from the game's GLES present boundary, not an Android overlay.
 */
public final class PreloaderMenu {
    private PreloaderMenu() {}

    public static void install() {
        nativeInstallMenu();
    }

    public static boolean isLive() {
        return nativeIsMenuLive();
    }

    public static boolean isOpen() {
        return nativeIsMenuOpen();
    }

    public static String status() {
        String value = nativeMenuStatus();
        return value == null ? "{}" : value;
    }

    public static void setOpen(boolean open) {
        nativeSetMenuOpen(open);
    }

    public static void pushTouch(int action, float x, float y, float width, float height) {
        nativePushTouch(action, x, y, width, height);
    }

    public static boolean setCatalogue(String json) {
        return nativeSetCatalogue(json);
    }

    public static String drainEvents() {
        String value = nativeDrainEvents();
        return value == null ? "[]" : value;
    }

    private static native void nativeInstallMenu();
    private static native boolean nativeIsMenuLive();
    private static native boolean nativeIsMenuOpen();
    private static native String nativeMenuStatus();
    private static native void nativeSetMenuOpen(boolean open);
    private static native void nativePushTouch(int action, float x, float y, float width, float height);
    private static native boolean nativeSetCatalogue(String json);
    private static native String nativeDrainEvents();
}
