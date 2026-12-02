package com.carevaplus.jarvis.voice;

/**
 * What the "Hey Jarvis" service is doing, and what its notification says. Pure Java.
 * Events that make no sense in the current state are ignored.
 */
public final class ListenStateMachine {
    public enum State { OFF, LISTENING, HANDOFF, MIC_BUSY }

    static final String LISTENING_TEXT = "Jarvis is listening for 'Hey Jarvis'";
    static final String MIC_BUSY_TEXT = "Microphone busy - Jarvis will listen again when it's free";
    static final long MIC_RETRY_MS = 5000;

    private State state = State.OFF;

    public State state() { return state; }

    /** Listening was switched on. */
    public void enable() {
        if (state == State.OFF) state = State.LISTENING;
    }

    /** Listening was switched off. */
    public void disable() { state = State.OFF; }

    /** "Hey Jarvis" was heard: the wake word lets go of the mic while a turn runs. */
    public void wake() {
        if (state == State.LISTENING) state = State.HANDOFF;
    }

    /** The turn (spoken question and answer) is over. */
    public void turnDone() {
        if (state == State.HANDOFF) state = State.LISTENING;
    }

    /** The turn never finished (watchdog): same as done, so listening resumes. */
    public void turnTimeout() { turnDone(); }

    /** The microphone could not be opened, or another app took it. */
    public void micFailed() {
        if (state != State.OFF) state = State.MIC_BUSY;
    }

    /** Time to try the microphone again. */
    public void retryTick() {
        if (state == State.MIC_BUSY) state = State.LISTENING;
    }

    public String notificationText() {
        switch (state) {
            case LISTENING:
            case HANDOFF: return LISTENING_TEXT;
            case MIC_BUSY: return MIC_BUSY_TEXT;
            default: return "";
        }
    }

    /** How long to wait before retryTick(); 0 when no retry is due. */
    public long retryDelayMs() { return state == State.MIC_BUSY ? MIC_RETRY_MS : 0; }
}
