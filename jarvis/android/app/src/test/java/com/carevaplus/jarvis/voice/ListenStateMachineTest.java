package com.carevaplus.jarvis.voice;

import static org.junit.Assert.assertEquals;

import com.carevaplus.jarvis.voice.ListenStateMachine.State;

import org.junit.Test;

public class ListenStateMachineTest {
    private static final String LISTENING_TEXT = "Jarvis is listening for 'Hey Jarvis'";
    private static final String BUSY_TEXT = "Microphone busy - Jarvis will listen again when it's free";

    @Test public void wakeThenDoneResumes() {
        ListenStateMachine m = new ListenStateMachine();
        assertEquals(State.OFF, m.state());
        m.enable();
        assertEquals(State.LISTENING, m.state());
        assertEquals(LISTENING_TEXT, m.notificationText());
        m.wake();
        assertEquals(State.HANDOFF, m.state());
        assertEquals(LISTENING_TEXT, m.notificationText());
        m.turnDone();
        assertEquals(State.LISTENING, m.state());
    }

    @Test public void micBusyRetries() {
        ListenStateMachine m = new ListenStateMachine();
        m.enable();
        m.micFailed();
        assertEquals(State.MIC_BUSY, m.state());
        assertEquals(BUSY_TEXT, m.notificationText());
        assertEquals(5000L, m.retryDelayMs());
        m.retryTick();
        assertEquals(State.LISTENING, m.state());
    }

    @Test public void disableStops() {
        for (State s : State.values()) {
            ListenStateMachine m = machineIn(s);
            assertEquals(s, m.state());
            m.disable();
            assertEquals("from " + s, State.OFF, m.state());
        }
    }

    @Test public void eventsOutOfPlaceAreIgnored() {
        ListenStateMachine m = new ListenStateMachine();
        m.wake();
        m.micFailed();
        m.retryTick();
        m.turnDone();
        assertEquals(State.OFF, m.state());
        m.enable();
        m.retryTick();                  // only a busy mic retries
        m.turnDone();                   // no turn running
        assertEquals(State.LISTENING, m.state());
        m.wake();
        m.wake();                       // a second wake during a turn changes nothing
        assertEquals(State.HANDOFF, m.state());
    }

    private static ListenStateMachine machineIn(State s) {
        ListenStateMachine m = new ListenStateMachine();
        if (s == State.OFF) return m;
        m.enable();
        if (s == State.HANDOFF) m.wake();
        if (s == State.MIC_BUSY) m.micFailed();
        return m;
    }

    @Test public void turnTimeoutResumesListening() {
        ListenStateMachine m = new ListenStateMachine();
        m.enable();
        m.wake();
        assertEquals(State.HANDOFF, m.state());
        m.turnTimeout();
        assertEquals(State.LISTENING, m.state());
        m.turnTimeout();                       // ignored when not handing off
        assertEquals(State.LISTENING, m.state());
    }
}
