package com.carevaplus.jarvis.tv;

import com.carevaplus.jarvis.TvCommand;

/** Maps TV command actions to Android key codes, and app ids to the links that launch them. */
public final class TvKeys {
    /** forAction's answer for an action that is not a key press (OPEN_APP, unknown). */
    public static final int NONE = -1;

    private TvKeys() {}

    /** The android.view.KeyEvent code for a {@link TvCommand.Action}, or {@link #NONE}. */
    public static int forAction(String action) {
        if (action == null) return NONE;
        switch (action) {
            case TvCommand.Action.POWER_ON:
            case TvCommand.Action.POWER_OFF:
            case TvCommand.Action.POWER_TOGGLE: return 26;   // KEYCODE_POWER
            case TvCommand.Action.VOL_UP: return 24;      // KEYCODE_VOLUME_UP
            case TvCommand.Action.VOL_DOWN: return 25;    // KEYCODE_VOLUME_DOWN
            case TvCommand.Action.MUTE: return 164;       // KEYCODE_VOLUME_MUTE
            case TvCommand.Action.CH_UP: return 166;      // KEYCODE_CHANNEL_UP
            case TvCommand.Action.CH_DOWN: return 167;    // KEYCODE_CHANNEL_DOWN
            case TvCommand.Action.HOME: return 3;         // KEYCODE_HOME
            case TvCommand.Action.BACK: return 4;         // KEYCODE_BACK
            case TvCommand.Action.UP: return 19;          // KEYCODE_DPAD_UP
            case TvCommand.Action.DOWN: return 20;        // KEYCODE_DPAD_DOWN
            case TvCommand.Action.LEFT: return 21;        // KEYCODE_DPAD_LEFT
            case TvCommand.Action.RIGHT: return 22;       // KEYCODE_DPAD_RIGHT
            case TvCommand.Action.OK: return 23;          // KEYCODE_DPAD_CENTER
            case TvCommand.Action.PLAY_PAUSE: return 85;  // KEYCODE_MEDIA_PLAY_PAUSE
            default: return NONE;
        }
    }

    /** The app link that opens an app id from TvCommands, or null for an unknown app. */
    public static String appLink(String appId) {
        if (appId == null) return null;
        switch (appId) {
            case "youtube": return "https://www.youtube.com";
            case "netflix": return "https://www.netflix.com/title";
            case "prime": return "https://app.primevideo.com";
            case "hotstar": return "https://www.hotstar.com";
            case "spotify": return "spotify://";
            default: return null;
        }
    }
}
