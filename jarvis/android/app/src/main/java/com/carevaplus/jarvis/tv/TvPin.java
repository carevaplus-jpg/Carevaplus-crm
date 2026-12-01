package com.carevaplus.jarvis.tv;

/**
 * The decision for the TV's certificate on the command port (6466). Pure Java.
 * Pairing captures the certificate seen on the pairing port (6467); some TVs use a different one on 6466,
 * so after pairing the first good 6466 handshake re-pins to that certificate.
 */
final class TvPin {
    enum Verdict { ACCEPT, ACCEPT_AND_RECORD, NOT_PAIRED, IDENTITY_CHANGED }

    private TvPin() {}

    static Verdict decide(String pinned, boolean hostSet, boolean repinPending, String presented) {
        if (hostSet && repinPending) return Verdict.ACCEPT_AND_RECORD;
        if (pinned == null || pinned.isEmpty() || !hostSet) return Verdict.NOT_PAIRED;
        return pinned.equals(presented) ? Verdict.ACCEPT : Verdict.IDENTITY_CHANGED;
    }
}
