package com.carevaplus.jarvis;

/** A parsed spoken TV command. */
final class TvCommand {
    /** Actions (plain String constants, like BrainCommands.Kind). */
    static final class Action {
        static final String POWER_ON = "POWER_ON";
        static final String POWER_OFF = "POWER_OFF";
        static final String VOL_UP = "VOL_UP";
        static final String VOL_DOWN = "VOL_DOWN";
        static final String MUTE = "MUTE";
        static final String CH_UP = "CH_UP";
        static final String CH_DOWN = "CH_DOWN";
        static final String HOME = "HOME";
        static final String BACK = "BACK";
        static final String UP = "UP";
        static final String DOWN = "DOWN";
        static final String LEFT = "LEFT";
        static final String RIGHT = "RIGHT";
        static final String OK = "OK";
        static final String PLAY_PAUSE = "PLAY_PAUSE";
        static final String OPEN_APP = "OPEN_APP";
        private Action() {}
    }

    final String action;
    /** Step count ("1".."20") for volume and channel, the app id for OPEN_APP, otherwise null. */
    final String arg;

    TvCommand(String action, String arg) {
        this.action = action;
        this.arg = arg;
    }
}
