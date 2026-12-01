package com.carevaplus.jarvis;

/** Speaks a reply aloud. One shared instance serves the whole app (see Assistant.speaker). */
public interface Speaker {
    /** @param lang Lang.EN or Lang.TA */
    void say(String text, String lang);

    void stop();
}
