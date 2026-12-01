package com.carevaplus.jarvis;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class VisionRequestTest {
    @Test public void geminiBody() throws Exception {
        JSONObject b = GeminiBrain.visionBody("SYS", "what is this?", "QUJD");
        assertEquals("SYS", b.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"));
        JSONObject turn = b.getJSONArray("contents").getJSONObject(0);
        assertEquals("user", turn.getString("role"));
        JSONArray parts = turn.getJSONArray("parts");
        assertEquals("what is this?", parts.getJSONObject(0).getString("text"));
        JSONObject inline = parts.getJSONObject(1).getJSONObject("inline_data");
        assertEquals("image/jpeg", inline.getString("mime_type"));
        assertEquals("QUJD", inline.getString("data"));
    }

    @Test public void openAiBody() throws Exception {
        JSONObject b = OpenAICompatBrain.visionBody("m", "SYS", "what is this?", "QUJD");
        assertEquals("m", b.getString("model"));
        assertFalse(b.getBoolean("stream"));
        assertEquals(600, b.getInt("max_tokens"));
        JSONArray msgs = b.getJSONArray("messages");
        assertEquals("system", msgs.getJSONObject(0).getString("role"));
        assertEquals("SYS", msgs.getJSONObject(0).getString("content"));
        JSONObject user = msgs.getJSONObject(1);
        assertEquals("user", user.getString("role"));
        JSONArray content = user.getJSONArray("content");
        assertEquals("text", content.getJSONObject(0).getString("type"));
        assertEquals("what is this?", content.getJSONObject(0).getString("text"));
        assertEquals("image_url", content.getJSONObject(1).getString("type"));
        assertEquals("data:image/jpeg;base64,QUJD", content.getJSONObject(1).getJSONObject("image_url").getString("url"));
    }

    private static JSONArray models() throws Exception {
        return new JSONArray("[{\"id\":\"a:free\",\"architecture\":{\"input_modalities\":[\"text\"]}},"
                + "{\"id\":\"b:free\",\"architecture\":{\"input_modalities\":[\"text\",\"image\"]}}]");
    }

    @Test public void pickFreeVisionModel() throws Exception {
        assertEquals("b:free", OpenAICompatBrain.pickFreeVisionModel(models(), Collections.<String>emptyList()));
        assertEquals("b:free", OpenAICompatBrain.pickFreeVisionModel(models(), Arrays.asList("c")));
        assertEquals("a:free", OpenAICompatBrain.pickFreeVisionModel(models(), Arrays.asList("c", "a:free")));
        assertNull(OpenAICompatBrain.pickFreeVisionModel(new JSONArray("[{\"id\":\"x\"}]"), Collections.<String>emptyList()));
    }

    @Test public void visionPromptHasNoProfileAndTamilIsAppended() {
        assertFalse(VisionBrain.systemPrompt("en").contains("ABOUT THE USER"));
        assertFalse(VisionBrain.systemPrompt("en").endsWith("Reply in Tamil."));
        assertTrue(VisionBrain.systemPrompt("ta").endsWith("Reply in Tamil."));
    }
}
