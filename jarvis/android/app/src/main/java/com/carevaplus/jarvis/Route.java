package com.carevaplus.jarvis;

/** Where a spoken or typed message goes. */
final class Route {
    static final class Kind {
        static final String CHAT = "CHAT";
        static final String BRAIN = "BRAIN";
        static final String STATUS = "STATUS";
        static final String TV = "TV";
        static final String VISION = "VISION";
        static final String LIVE_CAMERA = "LIVE_CAMERA";
        static final String HAND_MODE = "HAND_MODE";
        static final String NEEDS_UNLOCK = "NEEDS_UNLOCK";
        private Kind() {}
    }

    final String kind;
    final BrainCommands.Command brain;   // BRAIN, STATUS
    final TvCommand tv;                  // TV
    final String camera;                 // "back" or "front" (VISION)
    final String question;               // VISION: the question; CHAT: the text without "hey jarvis"

    Route(String kind, BrainCommands.Command brain, TvCommand tv, String camera, String question) {
        this.kind = kind;
        this.brain = brain;
        this.tv = tv;
        this.camera = camera;
        this.question = question;
    }
}
