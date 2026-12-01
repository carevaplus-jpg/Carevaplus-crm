package com.carevaplus.jarvis;

/** A brain that can answer a question about one photo. Never streams. */
public interface VisionBrain {
    /** @param lang "ta" for Tamil, anything else for English. */
    String see(String question, byte[] jpeg, String lang) throws JarvisClient.JarvisException;

    String label();

    /** Vision system prompt: no user profile; Tamil requested explicitly when asked. */
    static String systemPrompt(String lang) {
        String p = Persona.visionPrompt();
        return "ta".equals(lang) ? p + "\n\nReply in Tamil." : p;
    }
}
