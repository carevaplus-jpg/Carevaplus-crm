package com.carevaplus.jarvis.tv;

/** A TV failure, with a reason the caller turns into a spoken phrase. */
public final class TvException extends Exception {
    public static final String UNREACHABLE = "unreachable";
    public static final String NOT_PAIRED = "not_paired";
    public static final String WRONG_CODE = "wrong_code";
    public static final String IDENTITY_CHANGED = "identity_changed";
    public static final String PROTOCOL = "protocol";

    /** One of {@code unreachable | not_paired | wrong_code | identity_changed | protocol}. */
    public final String reason;

    public TvException(String reason) {
        super(reason);
        this.reason = reason;
    }

    TvException(String reason, Throwable cause) {
        super(reason, cause);
        this.reason = reason;
    }

    /**
     * The TvException in {@code t}'s cause chain, if any: a TrustManager can only throw
     * CertificateException, so one that rejects the TV wraps its TvException in it.
     */
    static TvException find(Throwable t) {
        for (int depth = 0; t != null && depth < 16; t = t.getCause(), depth++) {
            if (t instanceof TvException) return (TvException) t;
        }
        return null;
    }
}
