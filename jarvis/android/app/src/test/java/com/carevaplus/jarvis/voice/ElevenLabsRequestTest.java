package com.carevaplus.jarvis.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class ElevenLabsRequestTest {
    @Test public void bodyHasModelAndVoiceSettings() throws Exception {
        JSONObject b = ElevenLabsTts.body("hi");
        assertEquals("hi", b.getString("text"));
        assertEquals("eleven_flash_v2_5", b.getString("model_id"));
        JSONObject s = b.getJSONObject("voice_settings");
        assertEquals(0.55, s.getDouble("stability"), 1e-9);
        assertEquals(0.75, s.getDouble("similarity_boost"), 1e-9);
        assertEquals(0.15, s.getDouble("style"), 1e-9);
    }

    @Test public void quotaErrorsAreRecognised() {
        assertTrue(ElevenLabsTts.isQuota(401, "{\"detail\":{\"status\":\"quota_exceeded\"}}"));
        assertTrue(ElevenLabsTts.isQuota(429, "{\"detail\":{\"message\":\"You have exceeded your quota\"}}"));
        assertFalse(ElevenLabsTts.isQuota(401, "{\"detail\":{\"status\":\"invalid_api_key\"}}"));
        assertFalse(ElevenLabsTts.isQuota(429, "{\"detail\":{\"status\":\"too_many_concurrent_requests\"}}"));
        assertFalse(ElevenLabsTts.isQuota(500, "quota_exceeded"));
    }

    @Test public void urlsMatchTheApi() {
        assertEquals("https://api.elevenlabs.io/v1/text-to-speech/abc123/stream?output_format=pcm_22050",
                ElevenLabsTts.speechUrl("abc123"));
    }

    @Test public void voiceFilesAreComplete() {
        assertEquals(VoiceFiles.PATHS.length, VoiceFiles.SIZES.length);
        assertEquals(VoiceFiles.PATHS.length, VoiceFiles.SHA256.length);
        for (String h : VoiceFiles.SHA256) assertEquals(64, h.length());
        assertEquals("en_GB-alan-medium.onnx", VoiceFiles.PATHS[0]);
        assertEquals("https://huggingface.co/csukuangfj/vits-piper-en_GB-alan-medium/resolve/a449faf03a5e8e2eed012793ce95441d0738b605/espeak-ng-data/voices/!v/Mr%20serious",
                VoiceFiles.url("espeak-ng-data/voices/!v/Mr serious"));
    }
}
