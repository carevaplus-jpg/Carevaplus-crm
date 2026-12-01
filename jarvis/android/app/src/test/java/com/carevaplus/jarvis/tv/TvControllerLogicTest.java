package com.carevaplus.jarvis.tv;

import static org.junit.Assert.assertEquals;

import com.carevaplus.jarvis.TvCommand;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class TvControllerLogicTest {
    private static TvCommand cmd(String action, String arg) { return new TvCommand(action, arg); }

    private static String kinds(List<TvControllerLogic.Step> steps) {
        StringBuilder sb = new StringBuilder();
        for (TvControllerLogic.Step s : steps) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(s.kind).append(':');
            sb.append("key".equals(s.kind) ? String.valueOf(s.key) : s.text);
        }
        return sb.toString();
    }

    @Test public void alreadyOn() {
        assertEquals("say:tv_on_already", kinds(TvControllerLogic.plan(cmd("POWER_ON", null), true)));
    }

    @Test public void powerOnFromStandby() {
        assertEquals("key:26 say:done", kinds(TvControllerLogic.plan(cmd("POWER_ON", null), false)));
    }

    @Test public void powerOff() {
        assertEquals("key:26 say:done", kinds(TvControllerLogic.plan(cmd("POWER_OFF", null), true)));
    }

    @Test public void volumeFive() {
        assertEquals("key:24 key:24 key:24 key:24 key:24 say:done",
                kinds(TvControllerLogic.plan(cmd("VOL_UP", "5"), true)));
    }

    @Test public void volumeWithoutCountPressesOnce() {
        assertEquals("key:25 say:done", kinds(TvControllerLogic.plan(cmd("VOL_DOWN", null), true)));
    }

    @Test public void openYoutube() {
        assertEquals("launch:https://www.youtube.com say:done",
                kinds(TvControllerLogic.plan(cmd("OPEN_APP", "youtube"), true)));
    }

    @Test public void reasonsMapToPhrases() {
        assertEquals("tv_unreachable", TvControllerLogic.reasonToPhrase("unreachable"));
        assertEquals("tv_not_paired", TvControllerLogic.reasonToPhrase("not_paired"));
        assertEquals("tv_not_paired", TvControllerLogic.reasonToPhrase("identity_changed"));
    }

    // ---------------------------------------------------------------- runWith

    private static final class Fake implements TvControllerLogic.Connector, TvControllerLogic.Discovery,
            TvControllerLogic.Settings {
        String name = "Sony TV";
        String host = "192.168.1.10";
        String liveHost;
        boolean on = true;
        boolean failFirstSend;
        int connects;
        final List<String> sent = new ArrayList<>();

        @Override public TvControllerLogic.Link connect(String h) throws TvException {
            if (!h.equals(liveHost)) throw new TvException(TvException.UNREACHABLE);
            connects++;
            final boolean dead = failFirstSend && connects == 1;
            return new TvControllerLogic.Link() {
                @Override public boolean isOn() { return on; }
                @Override public void key(int code) throws TvException {
                    if (dead) throw new TvException(TvException.UNREACHABLE);
                    sent.add(h + " key " + code);
                }
                @Override public void launch(String link) { sent.add(h + " launch " + link); }
            };
        }
        @Override public String findHost(String n, int timeoutMs) { return n.equals(name) ? liveHost : null; }
        @Override public String name() { return name; }
        @Override public String host() { return host; }
        @Override public void saveHost(String h) { host = h; }
    }

    @Test public void rediscoversByName() {
        Fake f = new Fake();
        f.liveHost = "192.168.1.77"; // the router gave the TV a new address
        String phrase = TvControllerLogic.runWith(f, f, f, cmd("POWER_OFF", null));
        assertEquals("done", phrase);
        assertEquals("[192.168.1.77 key 26]", f.sent.toString());
        assertEquals("192.168.1.77", f.host);
    }

    @Test public void unreachableWhenRediscoveryFindsNothing() {
        Fake f = new Fake();
        f.liveHost = null;
        assertEquals("tv_unreachable", TvControllerLogic.runWith(f, f, f, cmd("POWER_OFF", null)));
        assertEquals("192.168.1.10", f.host);
    }

    @Test public void notPairedWhenNoHostSaved() {
        Fake f = new Fake();
        f.host = "";
        assertEquals("tv_not_paired", TvControllerLogic.runWith(f, f, f, cmd("POWER_OFF", null)));
    }

    @Test public void powerOnWhenAlreadyOnSendsNothing() {
        Fake f = new Fake();
        f.liveHost = f.host;
        assertEquals("tv_on_already", TvControllerLogic.runWith(f, f, f, cmd("POWER_ON", null)));
        assertEquals("[]", f.sent.toString());
    }

    @Test public void powerOffWhenAlreadyOff() {
        assertEquals("say:tv_off_already", kinds(TvControllerLogic.plan(cmd("POWER_OFF", null), false)));
    }

    @Test public void powerToggleAlwaysPressesPower() {
        assertEquals("key:26 say:done", kinds(TvControllerLogic.plan(cmd("POWER_TOGGLE", null), false)));
    }

    @Test public void unknownAppIsRefused() {
        Fake f = new Fake();
        f.liveHost = f.host;
        assertEquals("tv_cant", TvControllerLogic.runWith(f, f, f, cmd("OPEN_APP", "bogus")));
    }

    @Test public void reconnectsOnceWhenReusedConnectionIsDead() {
        Fake f = new Fake();
        f.liveHost = f.host;
        f.failFirstSend = true;
        assertEquals("done", TvControllerLogic.runWith(f, f, f, cmd("POWER_OFF", null)));
        assertEquals("[192.168.1.10 key 26]", f.sent.toString());
        assertEquals(2, f.connects);
    }
}
