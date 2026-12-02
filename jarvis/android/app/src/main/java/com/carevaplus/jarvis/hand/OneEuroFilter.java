package com.carevaplus.jarvis.hand;

/** One Euro filter (Casiez et al.): smooth at rest, responsive when moving fast. */
public final class OneEuroFilter {
    private final double minCutoff, beta, dCutoff;
    private boolean has;
    private double prevRaw, prevFiltered, prevDeriv, prevT;

    public OneEuroFilter(double minCutoff, double beta, double dCutoff) {
        this.minCutoff = minCutoff;
        this.beta = beta;
        this.dCutoff = dCutoff;
    }

    public double filter(double value, double tSec) {
        if (!has) {
            has = true;
            prevRaw = value;
            prevFiltered = value;
            prevDeriv = 0;
            prevT = tSec;
            return value;
        }
        double dt = tSec - prevT;
        if (dt <= 0) dt = 1.0 / 30.0;
        prevT = tSec;
        double deriv = (value - prevRaw) / dt;
        prevRaw = value;
        prevDeriv = prevDeriv + alpha(dCutoff, dt) * (deriv - prevDeriv);
        double cutoff = minCutoff + beta * Math.abs(prevDeriv);
        prevFiltered = prevFiltered + alpha(cutoff, dt) * (value - prevFiltered);
        return prevFiltered;
    }

    public void reset() {
        has = false;
    }

    private static double alpha(double cutoff, double dt) {
        double tau = 1.0 / (2 * Math.PI * cutoff);
        return 1.0 / (1.0 + tau / dt);
    }
}
