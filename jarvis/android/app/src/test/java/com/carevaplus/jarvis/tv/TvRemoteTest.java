package com.carevaplus.jarvis.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.carevaplus.jarvis.TvCommand;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteDeviceInfo;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteDirection;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteMessage;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemotePingRequest;
import java.net.InetAddress;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.X509TrustManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class TvRemoteTest {
    /** What a typical TV offers: PING, KEY, IME, VOICE, POWER, VOLUME, APP_LINK. */
    private static final int TV_FEATURES = 1 | 2 | 4 | 8 | 32 | 64 | 512;
    /** What Jarvis asks for, as androidtvremote2 does without IME and voice. */
    private static final int JARVIS_FEATURES = 1 | 2 | 32 | 64 | 512;

    private FakeTv tv;
    private TvRemote remote;

    @Before public void setUp() throws Exception {
        tv = new FakeTv();
    }

    @After public void tearDown() throws Exception {
        if (remote != null) remote.close();
        tv.close();
        assertNull("fake TV failed", tv.remoteError);
    }

    private void connect(boolean started) throws Exception {
        tv.serveRemote(TV_FEATURES, started);
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", tv.port(), 4000);
        remote.connect();
    }

    @Test public void usesPort6466() {
        assertEquals(6466, TvRemote.PORT);
    }

    @Test public void handshakeAnswersConfigureAndSetActive() throws Exception {
        connect(true);
        RemoteMessage configure = tv.next();
        assertNotNull(configure);
        assertTrue(configure.hasRemoteConfigure());
        assertEquals(JARVIS_FEATURES, configure.getRemoteConfigure().getCode1());
        RemoteDeviceInfo info = configure.getRemoteConfigure().getDeviceInfo();
        assertEquals("Jarvis", info.getModel());
        assertEquals("Careva+", info.getVendor());
        assertEquals(1, info.getUnknown1());
        assertEquals("1", info.getUnknown2());
        assertEquals("com.carevaplus.jarvis", info.getPackageName());
        assertEquals("5.0", info.getAppVersion());

        RemoteMessage setActive = tv.next();
        assertNotNull(setActive);
        assertTrue(setActive.hasRemoteSetActive());
        assertEquals(JARVIS_FEATURES, setActive.getRemoteSetActive().getActive());
        assertTrue(remote.isConnected());
    }

    @Test public void featuresAreLimitedToWhatTheTvSupports() throws Exception {
        tv.serveRemote(2 | 512, true); // KEY and APP_LINK only
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", tv.port(), 4000);
        remote.connect();
        assertEquals(2 | 512, tv.next().getRemoteConfigure().getCode1());
        assertEquals(2 | 512, tv.next().getRemoteSetActive().getActive());
    }

    @Test public void answersPing() throws Exception {
        connect(true);
        tv.next();
        tv.next();
        tv.send(RemoteMessage.newBuilder().setRemotePingRequest(
                RemotePingRequest.newBuilder().setVal1(77).setVal2(3).build()).build());
        RemoteMessage pong = tv.next();
        assertNotNull(pong);
        assertTrue(pong.hasRemotePingResponse());
        assertEquals(77, pong.getRemotePingResponse().getVal1());
    }

    @Test public void keySendsShortPress() throws Exception {
        connect(true);
        tv.next();
        tv.next();
        remote.key(24);
        RemoteMessage key = tv.next();
        assertNotNull(key);
        assertTrue(key.hasRemoteKeyInject());
        assertEquals(24, key.getRemoteKeyInject().getKeyCodeValue());
        assertEquals(RemoteDirection.SHORT, key.getRemoteKeyInject().getDirection());
    }

    @Test public void launchSendsAppLink() throws Exception {
        connect(true);
        tv.next();
        tv.next();
        remote.launch("https://www.youtube.com");
        RemoteMessage launch = tv.next();
        assertNotNull(launch);
        assertTrue(launch.hasRemoteAppLinkLaunchRequest());
        assertEquals("https://www.youtube.com", launch.getRemoteAppLinkLaunchRequest().getAppLink());
    }

    @Test public void tracksPowerState() throws Exception {
        connect(false);
        assertFalse(remote.isOn());
    }

    @Test public void tracksPowerStateOn() throws Exception {
        connect(true);
        assertTrue(remote.isOn());
    }

    @Test public void unreachableHostFailsFast() throws Exception {
        int closedPort;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = s.getLocalPort();
        }
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", closedPort, 4000);
        long t0 = System.nanoTime();
        try {
            remote.connect();
            fail("connected to a closed port");
        } catch (TvException e) {
            assertEquals("unreachable", e.reason);
        }
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 4000);
    }

    private void assertRejectedClientIsNotPaired(boolean tls12) throws Exception {
        tv.close();
        tv = new FakeTv(new FakeTv.TrustAll() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                throw new CertificateException("unknown remote");
            }
        });
        if (tls12) tv.onlyTls12();
        tv.serveRemote(TV_FEATURES, true);
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", tv.port(), 4000);
        try {
            remote.connect();
            fail("connected with a certificate the TV rejects");
        } catch (TvException e) {
            assertEquals("not_paired", e.reason);
        }
        assertFalse(remote.isConnected());
    }

    @Test public void tvRejectingOurCertificateIsNotPaired() throws Exception {
        assertRejectedClientIsNotPaired(false);
    }

    @Test public void tvRejectingOurCertificateOverTls12IsNotPaired() throws Exception {
        assertRejectedClientIsNotPaired(true);
    }

    @Test public void trustManagerReasonIsKept() throws Exception {
        tv.serveRemote(TV_FEATURES, true);
        X509TrustManager pinned = new FakeTv.TrustAll() {
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                throw new CertificateException(new TvException("identity_changed"));
            }
        };
        remote = new TvRemote(FakeTv.clientFactory(pinned), "127.0.0.1", tv.port(), 4000);
        try {
            remote.connect();
            fail("connected to a TV with another identity");
        } catch (TvException e) {
            assertEquals("identity_changed", e.reason);
        }
    }

    @Test public void droppedConnectionMakesKeysUnreachable() throws Exception {
        connect(true);
        tv.next();
        tv.next();
        tv.disconnect();
        long deadline = System.currentTimeMillis() + 5000;
        while (remote.isConnected() && System.currentTimeMillis() < deadline) Thread.sleep(10);
        assertFalse(remote.isConnected());
        try {
            remote.key(24);
            fail("sent a key on a dropped connection");
        } catch (TvException e) {
            assertEquals("unreachable", e.reason);
        }
    }

    private void assertUnreachableWithin(int port, int timeoutMs) throws Exception {
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", port, timeoutMs);
        long t0 = System.nanoTime();
        try {
            remote.connect();
            fail("connected to a TV that never started");
        } catch (TvException e) {
            assertEquals("unreachable", e.reason);
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertTrue("took " + ms + " ms", ms < timeoutMs + 1500);
        assertFalse(remote.isConnected());
    }

    @Test public void silentTvAfterTlsIsUnreachable() throws Exception {
        tv.serveSilently();
        assertUnreachableWithin(tv.port(), 1000);
    }

    @Test public void serverThatNeverSpeaksTlsIsUnreachable() throws Exception {
        try (ServerSocket plain = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            List<Socket> held = new CopyOnWriteArrayList<>();
            Thread acceptor = new Thread(() -> {
                try {
                    held.add(plain.accept());
                } catch (IOException e) {
                    // test over
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
            try {
                assertUnreachableWithin(plain.getLocalPort(), 1000);
            } finally {
                for (Socket s : held) s.close();
            }
        }
    }

    @Test public void closeAbortsConnectInProgress() throws Exception {
        tv.serveSilently();
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", tv.port(), 5000);
        AtomicReference<Throwable> outcome = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread connector = new Thread(() -> {
            try {
                remote.connect();
            } catch (Throwable e) {
                outcome.set(e);
            } finally {
                done.countDown();
            }
        });
        connector.setDaemon(true);
        connector.start();
        Thread.sleep(200);
        long t0 = System.nanoTime();
        remote.close();
        long closeMs = (System.nanoTime() - t0) / 1_000_000;
        assertTrue("connect() still running " + (System.nanoTime() - t0) / 1_000_000 + " ms after close()",
                done.await(1000, TimeUnit.MILLISECONDS));
        assertTrue("close() took " + closeMs + " ms", closeMs < 1000);
        assertTrue(outcome.get() instanceof TvException);
        assertEquals("unreachable", ((TvException) outcome.get()).reason);
        assertFalse(remote.isConnected());
    }

    @Test public void unparseableMessageIsSkipped() throws Exception {
        connect(true);
        tv.next();
        tv.next();
        // A complete frame (length 3) whose body is a length-delimited field 1 cut short.
        tv.sendRaw(new byte[] {0x03, 0x0A, 0x05, 0x01});
        tv.send(RemoteMessage.newBuilder().setRemotePingRequest(
                RemotePingRequest.newBuilder().setVal1(78).build()).build());
        RemoteMessage pong = tv.next();
        assertNotNull(pong);
        assertEquals(78, pong.getRemotePingResponse().getVal1());
        assertTrue(remote.isConnected());
    }

    @Test public void powerStateIsForgottenWhenTheConnectionDrops() throws Exception {
        connect(true);
        tv.next();
        tv.next();
        assertTrue(remote.isOn());
        tv.disconnect();
        long deadline = System.currentTimeMillis() + 5000;
        while (remote.isConnected() && System.currentTimeMillis() < deadline) Thread.sleep(10);
        assertFalse(remote.isOn());
    }

    @Test public void keyWhenNotConnectedIsUnreachable() throws Exception {
        remote = new TvRemote(FakeTv.clientFactory(), "127.0.0.1", 4000);
        try {
            remote.key(24);
            fail("sent a key without a connection");
        } catch (TvException e) {
            assertEquals("unreachable", e.reason);
        }
    }

    @Test public void keysForActions() {
        assertEquals(26, TvKeys.forAction(TvCommand.Action.POWER_ON));
        assertEquals(26, TvKeys.forAction(TvCommand.Action.POWER_OFF));
        assertEquals(24, TvKeys.forAction(TvCommand.Action.VOL_UP));
        assertEquals(25, TvKeys.forAction(TvCommand.Action.VOL_DOWN));
        assertEquals(164, TvKeys.forAction(TvCommand.Action.MUTE));
        assertEquals(166, TvKeys.forAction(TvCommand.Action.CH_UP));
        assertEquals(167, TvKeys.forAction(TvCommand.Action.CH_DOWN));
        assertEquals(3, TvKeys.forAction(TvCommand.Action.HOME));
        assertEquals(4, TvKeys.forAction(TvCommand.Action.BACK));
        assertEquals(19, TvKeys.forAction(TvCommand.Action.UP));
        assertEquals(20, TvKeys.forAction(TvCommand.Action.DOWN));
        assertEquals(21, TvKeys.forAction(TvCommand.Action.LEFT));
        assertEquals(22, TvKeys.forAction(TvCommand.Action.RIGHT));
        assertEquals(23, TvKeys.forAction(TvCommand.Action.OK));
        assertEquals(85, TvKeys.forAction(TvCommand.Action.PLAY_PAUSE));
        assertEquals(TvKeys.NONE, TvKeys.forAction(TvCommand.Action.OPEN_APP));
        assertEquals(TvKeys.NONE, TvKeys.forAction(null));
    }

    @Test public void appLinks() {
        assertEquals("https://www.youtube.com", TvKeys.appLink("youtube"));
        assertEquals("https://www.netflix.com/title", TvKeys.appLink("netflix"));
        assertEquals("https://app.primevideo.com", TvKeys.appLink("prime"));
        assertEquals("https://www.hotstar.com", TvKeys.appLink("hotstar"));
        assertEquals("spotify://", TvKeys.appLink("spotify"));
        assertNull(TvKeys.appLink("kodi"));
        assertNull(TvKeys.appLink(null));
    }
}
