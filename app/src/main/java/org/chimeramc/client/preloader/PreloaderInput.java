package org.chimeramc.client.preloader;

import android.app.Activity;

/**
 * YOLA's JNI compatibility surface for the embedded SweetLoader runtime.
 *
 * These methods may only be called by a YOLA-owned Activity hosting the user's
 * imported Bedrock runtime in this process. They do not target the separately
 * installed Minecraft application.
 */
public final class PreloaderInput {
    private PreloaderInput() {}

    public static void attachActivity(Activity activity) {
        if (activity == null) {
            throw new IllegalArgumentException("activity");
        }
        nativeSetActivity(activity);
    }

    public static void detachActivity() {
        nativeClearActivity();
    }

    public static boolean onTouch(int action, int pointerId, float x, float y) {
        return nativeOnTouch(action, pointerId, x, y);
    }

    public static boolean onKeyEvent(int keyCode, int unicodeChar, boolean isKeyDown) {
        return nativeOnKeyEvent(keyCode, unicodeChar, isKeyDown);
    }

    public static boolean onTextInput(String text) {
        return nativeOnTextInput(text);
    }

    public static boolean onMouse(int button, boolean isDown) {
        return nativeOnMouse(button, isDown);
    }

    private static native void nativeSetActivity(Activity activity);
    private static native void nativeClearActivity();
    private static native boolean nativeOnTouch(int action, int pointerId, float x, float y);
    private static native boolean nativeOnKeyEvent(int keyCode, int unicodeChar, boolean isKeyDown);
    private static native boolean nativeOnTextInput(String text);
    private static native boolean nativeOnMouse(int button, boolean isDown);
}
