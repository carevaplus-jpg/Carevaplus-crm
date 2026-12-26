package com.jithish.jarvis.call;

// 3.7.0: the small helper that Shizuku runs with the phone's own shell rights. It can hear and speak
// on the call that is going on, press the answer and hang-up keys, and shut the microphone. Nothing else.
interface ICallShell {
    void destroy() = 16777114;
    /** What the phone has for this, in one line. */
    String facts() = 1;
    /** Opens the line: "16000,16000" (the rate it hears at, the rate it speaks at), or "no: why". */
    String open(int hear, int speak) = 2;
    /** The next 20 ms from the caller, as 16-bit sound; empty when the line is shut. */
    byte[] hear() = 3;
    /** Speaks to the caller; comes back once the sound has been taken. */
    int say(in byte[] pcm) = 4;
    /** Milliseconds given to say() that the caller hasn't heard yet. */
    int left() = 5;
    /** Stops speaking at once. */
    void hush() = 6;
    void close() = 7;
    /** 5 answers a call and 6 ends it. */
    boolean press(int key) = 8;
    boolean quiet(boolean on) = 9;
}
