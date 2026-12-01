package com.carevaplus.jarvis.tv;

import com.carevaplus.jarvis.tv.proto.PoloProto.OuterMessage;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteConfigure;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteDeviceInfo;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteMessage;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteSetActive;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteStart;
import com.google.protobuf.MessageLite;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * A fake Android TV for tests: a TLS server (bcpkix self-signed certificate, client certificate
 * required) on a free loopback port that speaks the generated protos with {@link Framing}.
 */
final class FakeTv implements Closeable {
    /** A key pair with its self-signed certificate. */
    static final class Identity {
        final KeyPair keys;
        final X509Certificate cert;

        Identity(KeyPair keys, X509Certificate cert) {
            this.keys = keys;
            this.cert = cert;
        }
    }

    private static Identity client;

    /** The phone's identity, shared by all tests (RSA key generation is slow). */
    static synchronized Identity clientIdentity() throws Exception {
        if (client == null) client = newIdentity("Jarvis");
        return client;
    }

    /** A factory like the app's: presents the client certificate and trusts any TV certificate. */
    static SSLSocketFactory clientFactory() throws Exception {
        return context(clientIdentity()).getSocketFactory();
    }

    /** The client factory with another TrustManager, like the app's pinning one. */
    static SSLSocketFactory clientFactory(X509TrustManager trust) throws Exception {
        return context(clientIdentity(), trust).getSocketFactory();
    }

    static Identity newIdentity(String commonName) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair keys = gen.generateKeyPair();
        X500Name name = new X500Name("CN=" + commonName);
        long now = System.currentTimeMillis();
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now), new Date(now - 86_400_000L),
                new Date(now + 86_400_000L), name, keys.getPublic());
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
        return new Identity(keys, cert);
    }

    static SSLContext context(Identity id) throws Exception {
        return context(id, new TrustAll());
    }

    static SSLContext context(Identity id, X509TrustManager trust) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        char[] pass = "test".toCharArray();
        store.setKeyEntry("id", id.keys.getPrivate(), pass, new X509Certificate[] {id.cert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(store, pass);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), new TrustManager[] {trust}, null);
        return ctx;
    }

    static class TrustAll implements X509TrustManager {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {}
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }

    final Identity identity;
    private final SSLServerSocket server;
    private volatile SSLSocket conn;
    private InputStream in;
    private OutputStream out;

    FakeTv() throws Exception {
        this(new TrustAll());
    }

    /** A fake TV that checks client certificates with {@code clientTrust}. */
    FakeTv(X509TrustManager clientTrust) throws Exception {
        identity = newIdentity("FakeTv");
        server = (SSLServerSocket) context(identity, clientTrust).getServerSocketFactory()
                .createServerSocket(0, 1, InetAddress.getLoopbackAddress());
        server.setNeedClientAuth(true);
        server.setSoTimeout(10_000);
    }

    int port() {
        return server.getLocalPort();
    }

    /** Makes the fake speak TLS 1.2 only, where a refused client certificate fails the handshake. */
    void onlyTls12() {
        server.setEnabledProtocols(new String[] {"TLSv1.2"});
    }

    /** Accepts one client and completes the TLS handshake. */
    void accept() throws IOException {
        conn = (SSLSocket) server.accept();
        conn.setSoTimeout(10_000);
        conn.startHandshake();
        in = conn.getInputStream();
        out = conn.getOutputStream();
    }

    /** The client's certificate, as seen by the TV. */
    X509Certificate peerCertificate() throws IOException {
        return (X509Certificate) conn.getSession().getPeerCertificates()[0];
    }

    synchronized void send(MessageLite msg) throws IOException {
        Framing.write(out, msg);
    }

    /** Sends bytes as they are, e.g. a frame whose body is not a valid message. */
    synchronized void sendRaw(byte[] bytes) throws IOException {
        out.write(bytes);
        out.flush();
    }

    OuterMessage readPolo() throws IOException {
        return Framing.read(in, OuterMessage.parser());
    }

    RemoteMessage readRemote() throws IOException {
        return Framing.read(in, RemoteMessage.parser());
    }

    // ---- remote (port 6466) script ----

    /** What the fake received from the client during the handshake and afterwards, in order. */
    final BlockingQueue<RemoteMessage> received = new LinkedBlockingQueue<>();
    volatile Throwable remoteError;

    /**
     * In a background thread: accepts the client, sends RemoteConfigure(code1 = tvFeatures), waits
     * for the reply, sends RemoteSetActive, waits for the reply, sends RemoteStart(started), then
     * keeps queueing whatever the client sends.
     */
    void serveRemote(int tvFeatures, boolean started) {
        Thread t = new Thread(() -> {
            try {
                accept();
                send(RemoteMessage.newBuilder().setRemoteConfigure(RemoteConfigure.newBuilder()
                        .setCode1(tvFeatures)
                        .setDeviceInfo(RemoteDeviceInfo.newBuilder()
                                .setModel("FakeTv").setVendor("Test").setUnknown1(1)
                                .setUnknown2("1").setPackageName("com.google.android.tv.remote.service")
                                .setAppVersion("5.2.473254133").build())
                        .build()).build());
                received.add(readRemote());
                send(RemoteMessage.newBuilder()
                        .setRemoteSetActive(RemoteSetActive.newBuilder().build()).build());
                received.add(readRemote());
                send(RemoteMessage.newBuilder()
                        .setRemoteStart(RemoteStart.newBuilder().setStarted(started).build()).build());
                conn.setSoTimeout(0);
                while (true) received.add(readRemote());
            } catch (IOException e) {
                // client closed, client rejected, or test over
            } catch (Throwable e) {
                remoteError = e;
            }
        }, "fake-tv");
        t.setDaemon(true);
        t.start();
    }

    /** In a background thread: accepts the client, completes TLS, then never says anything. */
    void serveSilently() {
        Thread t = new Thread(() -> {
            try {
                accept();
                conn.setSoTimeout(0);
                while (conn.getInputStream().read() >= 0) {
                    // swallow anything until the client gives up
                }
            } catch (IOException e) {
                // client gave up, or test over
            }
        }, "fake-tv-silent");
        t.setDaemon(true);
        t.start();
    }

    /** The next message the client sent, or null after 5 s. */
    RemoteMessage next() throws InterruptedException {
        return received.poll(5, TimeUnit.SECONDS);
    }

    /** Drops the client's connection, as a TV going to sleep would. */
    void disconnect() throws IOException {
        conn.close();
    }

    @Override public void close() throws IOException {
        if (conn != null) conn.close();
        server.close();
    }
}
