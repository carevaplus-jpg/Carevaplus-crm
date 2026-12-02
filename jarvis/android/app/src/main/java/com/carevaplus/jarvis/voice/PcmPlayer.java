package com.carevaplus.jarvis.voice;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Plays mono 16-bit PCM as it arrives. Write from one worker thread; stop() may be called from any
 * thread and makes the writer return promptly.
 */
public final class PcmPlayer {
    private final int sampleRate;
    private final Object lock = new Object();
    private AudioTrack track;
    private volatile boolean stopped;
    private long framesWritten;

    private volatile Runnable onFirstAudio;

    public PcmPlayer(int sampleRate) { this.sampleRate = sampleRate; }

    /** Called once, on the writing thread, right after the first audio is handed to the speaker. */
    public void setOnFirstAudio(Runnable r) { onFirstAudio = r; }

    public boolean hasAudio() { return framesWritten > 0; }

    private AudioTrack open() {
        int min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(min * 2, sampleRate / 2))   // about a quarter second at least
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        t.play();
        return t;
    }

    /** Writes little-endian 16-bit samples; blocks only while the audio buffer is full. */
    public void write(byte[] pcm, int len) {
        AudioTrack t;
        synchronized (lock) {
            if (stopped) return;
            if (track == null) track = open();
            t = track;
        }
        int off = 0;
        try {
            while (off < len && !stopped) {
                int n = t.write(pcm, off, len - off);
                if (n <= 0) return;
                off += n;
                boolean first = framesWritten == 0;
                framesWritten += n / 2;
                Runnable cb = onFirstAudio;
                if (first && cb != null) { onFirstAudio = null; cb.run(); }
            }
        } catch (IllegalStateException released) {
            // stop() released the track while we were writing
        }
    }

    /** Writes float samples in [-1, 1]. */
    public void write(float[] samples) {
        byte[] b = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            float f = Math.max(-1f, Math.min(1f, samples[i]));
            short s = (short) Math.round(f * 32767f);
            b[2 * i] = (byte) (s & 0xff);
            b[2 * i + 1] = (byte) ((s >> 8) & 0xff);
        }
        write(b, b.length);
    }

    /** Waits for what was written to finish playing (unless stopped), then releases the audio output. */
    public void finish() {
        AudioTrack t;
        synchronized (lock) { t = track; }
        if (t != null) {
            try { t.stop(); } catch (IllegalStateException released) { /* stopped meanwhile */ }   // plays out what is buffered
            long deadline = System.currentTimeMillis() + 30_000;
            try {
                while (!stopped && t.getPlaybackHeadPosition() < framesWritten && System.currentTimeMillis() < deadline) {
                    Thread.sleep(25);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IllegalStateException released) {
                // stopped meanwhile
            }
        }
        stop();
    }

    /** Silences and releases at once. Safe to call repeatedly and from any thread. */
    public void stop() {
        AudioTrack t;
        synchronized (lock) {
            stopped = true;
            t = track;
            track = null;
        }
        if (t != null) {
            try { t.pause(); t.flush(); } catch (IllegalStateException ignored) { }
            try { t.release(); } catch (IllegalStateException ignored) { }
        }
    }
}
