package com.carevaplus.jarvis.voice;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** ElevenLabs text-to-speech over HTTPS: streams 22.05 kHz PCM into a PcmPlayer. Blocking; call off the main thread. */
public final class ElevenLabsTts {
    public static final int SAMPLE_RATE = 22050;
    static final String MODEL = "eleven_flash_v2_5";
    private static final String API = "https://api.elevenlabs.io/v1/";

    /** quota is true when the account is out of credits; any other failure (network, bad key) is false. */
    public static final class ElevenException extends Exception {
        public final boolean quota;
        public ElevenException(boolean quota) { this(quota, quota ? "Out of ElevenLabs credits" : "ElevenLabs failed"); }
        public ElevenException(boolean quota, String message) { super(message); this.quota = quota; }
        public ElevenException(String message, Throwable cause) { super(message, cause); this.quota = false; }
    }

    public static final class Usage {
        public final long used, limit, resetSec;
        Usage(long used, long limit, long resetSec) { this.used = used; this.limit = limit; this.resetSec = resetSec; }
    }

    private final String key;
    private final String voiceId;
    private volatile HttpURLConnection active;
    private volatile boolean cancelled;

    public ElevenLabsTts(String key, String voiceId) {
        this.key = key == null ? "" : key.trim();
        this.voiceId = voiceId == null ? "" : voiceId.trim();
    }

    static JSONObject body(String text) {
        try {
            return new JSONObject()
                    .put("text", text)
                    .put("model_id", MODEL)
                    .put("voice_settings", new JSONObject()
                            .put("stability", 0.55)
                            .put("similarity_boost", 0.75)
                            .put("style", 0.15));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static String speechUrl(String voiceId) {
        return API + "text-to-speech/" + voiceId + "/stream?output_format=pcm_22050";
    }

    /** 401 "quota_exceeded", or 429 mentioning the quota (a 429 for too many parallel requests is not exhaustion). */
    static boolean isQuota(int code, String body) {
        String b = body == null ? "" : body.toLowerCase(Locale.ROOT);
        return (code == 401 && b.contains("quota_exceeded")) || (code == 429 && b.contains("quota"));
    }

    /** Aborts a speak() in progress. */
    public void cancel() {
        cancelled = true;
        HttpURLConnection c = active;
        if (c != null) c.disconnect();
    }

    /** Speaks text; returns when all audio has been handed to the player (not necessarily heard yet). */
    public void speak(String text, PcmPlayer out) throws ElevenException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(speechUrl(voiceId)).openConnection();
            active = c;
            if (cancelled) return;
            c.setRequestMethod("POST");
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            c.setRequestProperty("xi-api-key", key);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "audio/pcm");
            byte[] payload = body(text).toString().getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = c.getOutputStream()) { os.write(payload); }
            int code = c.getResponseCode();
            if (code != 200) {
                String err = readAll(c.getErrorStream());
                throw new ElevenException(isQuota(code, err), "ElevenLabs error " + code + ": " + shorten(err));
            }
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int carry = -1;                     // a half sample left over from the previous chunk
                int n;
                while (!cancelled && (n = in.read(buf, carry < 0 ? 0 : 1, buf.length - (carry < 0 ? 0 : 1))) > 0) {
                    int len = n;
                    if (carry >= 0) { buf[0] = (byte) carry; len++; carry = -1; }
                    if ((len & 1) == 1) { carry = buf[len - 1] & 0xff; len--; }
                    if (len > 0) out.write(buf, len);
                }
            }
        } catch (IOException e) {
            if (cancelled) return;
            throw new ElevenException("ElevenLabs unreachable: " + e.getMessage(), e);
        } finally {
            active = null;
            if (c != null) c.disconnect();
        }
    }

    /** Reads the account's character credits. */
    public Usage usage() throws ElevenException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(API + "user/subscription").openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            c.setRequestProperty("xi-api-key", key);
            int code = c.getResponseCode();
            String text = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code != 200) throw new ElevenException(isQuota(code, text), "ElevenLabs error " + code + ": " + shorten(text));
            JSONObject o = new JSONObject(text);
            return new Usage(o.getLong("character_count"), o.getLong("character_limit"),
                    o.optLong("next_character_count_reset_unix", 0));
        } catch (IOException | JSONException e) {
            throw new ElevenException("Could not read ElevenLabs credits: " + e.getMessage(), e);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream is = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String shorten(String s) { return s.length() > 160 ? s.substring(0, 160) + "…" : s; }
}
