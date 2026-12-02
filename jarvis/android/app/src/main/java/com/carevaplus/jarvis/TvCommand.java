package com.carevaplus.jarvis;

/** A parsed spoken TV command. */
public final class TvCommand {
    /** Actions (plain String constants, like BrainCommands.Kind). */
    public static final class Action {
        public static final String POWER_ON = "POWER_ON";
        public static final String POWER_OFF = "POWER_OFF";
        /** The power key as the remote panel sends it: it does not know whether the TV is on. */
        public static final String POWER_TOGGLE = "POWER_TOGGLE";
        public static final String VOL_UP = "VOL_UP";
        public static final String VOL_DOWN = "VOL_DOWN";
        public static final String MUTE = "MUTE";
        public static final String CH_UP = "CH_UP";
        public static final String CH_DOWN = "CH_DOWN";
        public static final String HOME = "HOME";
        public static final String BACK = "BACK";
        public static final String UP = "UP";
        public static final String DOWN = "DOWN";
        public static final String LEFT = "LEFT";
        public static final String RIGHT = "RIGHT";
        public static final String OK = "OK";
        public static final String PLAY_PAUSE = "PLAY_PAUSE";
        public static final String OPEN_APP = "OPEN_APP";
        private Action() {}
    }

    public final String action;
    /** Step count ("1".."20") for volume and channel, the app id for OPEN_APP, otherwise null. */
    public final String arg;

    public TvCommand(String action, String arg) {
        this.action = action;
        this.arg = arg;
    }
}
