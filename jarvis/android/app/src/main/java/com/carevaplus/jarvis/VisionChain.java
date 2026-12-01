package com.carevaplus.jarvis;

import java.util.List;

/** Tries each vision brain in order; moves on only when the failure is retryable (same rule as FallbackBrain). */
public class VisionChain implements VisionBrain {
    private final List<VisionBrain> chain;
    private volatile VisionBrain used;

    public VisionChain(List<VisionBrain> chain) { this.chain = chain; }

    @Override public String label() { return (used != null ? used : chain.get(0)).label(); }

    @Override
    public String see(String question, byte[] jpeg, String lang) throws JarvisClient.JarvisException {
        JarvisClient.JarvisException first = null;
        for (int i = 0; i < chain.size(); i++) {
            VisionBrain b = chain.get(i);
            try {
                String r = b.see(question, jpeg, lang);
                used = b;
                return r;
            } catch (JarvisClient.JarvisException e) {
                if (first == null) first = e;
                if (!e.retryable || i == chain.size() - 1) {
                    throw i == 0 || !e.retryable ? e : new JarvisClient.JarvisException(first.getMessage() + "\n(Backup vision brains were also unavailable.)");
                }
            }
        }
        throw first;
    }
}
