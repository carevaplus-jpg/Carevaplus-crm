package com.carevaplus.jarvis.tv;

import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteAppLinkLaunchRequest;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteConfigure;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteDeviceInfo;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteDirection;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteKeyInject;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteMessage;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemotePingResponse;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteSetActive;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The Android TV Remote v2 command channel (port 6466), following androidtvremote2 remote.py.
 * The TLS client certificate in the factory must already be paired with the TV (see TvPairing).
 */
public final class TvRemote implements Closeable {
    public static final int PORT = 6466;

    // Feature bits of RemoteConfigure.code1 / RemoteSetActive.active (androidtvremote2 Feature).
    static final int FEATURE_PING = 1;
    static final int FEATURE_KEY = 1 << 1;
    static final int FEATURE_POWER = 1 << 5;
    static final int FEATURE_VOLUME = 1 << 6;
    static final int FEATURE_APP_LINK = 1 << 9;
    /** What Jarvis asks for; like androidtvremote2 with IME and voice off. */
    static final int FEATURES = FEATURE_PING | FEATURE_KEY | FEATURE_POWER | FEATURE_VOLUME | FEATURE_APP_LINK;

    /** The TV pings every 5 s; like androidtvremote2, give up after 16 s of silence. */
    static final int IDLE_TIMEOUT_MS = 16_000;

    private static final RemoteDeviceInfo DEVICE_INFO = RemoteDeviceInfo.newBuilder()
            .setModel("Jarvis")
            .setVendor("Careva+")
            .setUnknown1(1)
            .setUnknown2("1")
            .setPackageName("com.carevaplus.jarvis")
            .setAppVersion("5.0")
            .build();

    private final SSLSocketFactory factory;
    private final String host;
    private final int port;
    private final int timeoutMs;
    private final AtomicReference<Connection> current = new AtomicReference<>();
    /** Guards replacing {@link #current} and {@link #closes}; never held while waiting. */
    private final Object lock = new Object();
    /** Counts close() calls, so a connect() that close() overtook does not publish its socket. */
    private long closes;
    private volatile boolean on;

    /** One TLS connection and its reader thread's state. */
    private static final class Connection {
        final SSLSocket socket;
        final InputStream in;
        final OutputStream out;
        final CountDownLatch ready = new CountDownLatch(1);
        volatile boolean started;
        volatile boolean closed;
        boolean receivedAny; // reader thread only
        volatile TvException failure;
        int active = FEATURES; // reader thread only

        Connection(SSLSocket socket) throws IOException {
            this.socket = socket;
            this.in = socket.getInputStream();
            this.out = socket.getOutputStream();
        }
    }

    /**
     * @param host the TV's IP address literal (e.g. from NSD). A host name would be resolved
     *     with no timeout, outside timeoutMs.
     * @param timeoutMs how long {@link #connect()} may take in all
     */
    public TvRemote(SSLSocketFactory factory, String host, int timeoutMs) {
        this(factory, host, PORT, timeoutMs);
    }

    TvRemote(SSLSocketFactory factory, String host, int port, int timeoutMs) {
        this.factory = factory;
        this.host = host;
        this.port = port;
        this.timeoutMs = timeoutMs;
    }

    /**
     * Connects and waits until the TV has sent RemoteStart, all within about timeoutMs. Replaces
     * any earlier connection. A {@link #close()} from another thread makes it fail promptly with
     * unreachable once its socket is open (not during the TCP connect or TLS handshake).
     *
     * @throws TvException unreachable (no answer, refused, timed out), not_paired (TLS refused
     *     our certificate), protocol (garbled messages), or the TrustManager's own reason
     */
    public void connect() throws TvException {
        long generation;
        synchronized (lock) {
            closeCurrent();
            generation = closes;
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        SSLSocket socket = open(factory, host, port, timeoutMs, TvException.NOT_PAIRED);
        Connection c;
        try {
            socket.setSoTimeout(IDLE_TIMEOUT_MS);
            c = new Connection(socket);
        } catch (IOException e) {
            closeQuietly(socket);
            throw new TvException(TvException.UNREACHABLE, e);
        }
        synchronized (lock) {
            if (closes != generation) { // close() was called while we were opening
                closeQuietly(socket);
                throw new TvException(TvException.UNREACHABLE);
            }
            Connection old = current.getAndSet(c);
            if (old != null) { // another connect() published meanwhile; the newest wins
                old.closed = true;
                closeQuietly(old.socket);
            }
        }
        Thread reader = new Thread(() -> readLoop(c), "jarvis-tv-remote");
        reader.setDaemon(true);
        reader.start();
        boolean readerDone;
        try {
            readerDone = c.ready.await(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            readerDone = false;
        }
        if (c.started && !c.closed) return;
        if (!readerDone || c.closed) {
            // The TV took the connection but did not start in time, or close() aborted us:
            // whatever the reader makes of the closed socket is not the reason.
            c.closed = true;
            drop(c);
            throw new TvException(TvException.UNREACHABLE);
        }
        drop(c);
        TvException failure = c.failure;
        throw failure != null ? failure : new TvException(TvException.UNREACHABLE);
    }

    /** True while connected and started. */
    public boolean isConnected() {
        Connection c = current.get();
        return c != null && c.started;
    }

    /**
     * The power state from the TV's last RemoteStart. Only meaningful while {@link #isConnected()};
     * false once the connection is closed or dropped.
     */
    public boolean isOn() {
        return on;
    }

    /** Sends a short press of an android.view.KeyEvent key code. */
    public void key(int keyCode) throws TvException {
        send(RemoteMessage.newBuilder().setRemoteKeyInject(RemoteKeyInject.newBuilder()
                .setKeyCodeValue(keyCode)
                .setDirection(RemoteDirection.SHORT)
                .build()).build());
    }

    /** Opens an app link on the TV, e.g. "https://www.youtube.com". */
    public void launch(String appLink) throws TvException {
        send(RemoteMessage.newBuilder().setRemoteAppLinkLaunchRequest(
                RemoteAppLinkLaunchRequest.newBuilder().setAppLink(appLink).build()).build());
    }

    /** Closes the connection; also aborts a connect() in progress on another thread. */
    @Override public void close() {
        synchronized (lock) {
            closes++;
            closeCurrent();
        }
    }

    private void closeCurrent() {
        Connection c = current.getAndSet(null);
        if (c != null) {
            c.closed = true;
            on = false;
            closeQuietly(c.socket);
        }
    }

    private void send(RemoteMessage msg) throws TvException {
        Connection c = current.get();
        if (c == null || !c.started) throw new TvException(TvException.UNREACHABLE);
        try {
            write(c, msg);
        } catch (IOException e) {
            drop(c);
            throw new TvException(TvException.UNREACHABLE, e);
        }
    }

    private static void write(Connection c, RemoteMessage msg) throws IOException {
        synchronized (c.out) {
            Framing.write(c.out, msg);
        }
    }

    private void readLoop(Connection c) {
        try {
            while (true) {
                byte[] frame = Framing.readFrame(c.in);
                c.receivedAny = true;
                RemoteMessage msg;
                try {
                    msg = RemoteMessage.parseFrom(frame);
                } catch (InvalidProtocolBufferException e) {
                    continue; // like androidtvremote2: skip a message we cannot parse, keep the connection
                }
                handle(c, msg);
            }
        } catch (IOException e) {
            if (!c.closed) c.failure = c.receivedAny ? failure(e, TvException.NOT_PAIRED) : silentFailure(e);
        } finally {
            drop(c);
            c.ready.countDown();
        }
    }

    /** Answers the TV as androidtvremote2 RemoteProtocol._handle_message does. */
    private void handle(Connection c, RemoteMessage msg) throws IOException {
        if (msg.hasRemoteConfigure()) {
            c.active = FEATURES & msg.getRemoteConfigure().getCode1();
            write(c, RemoteMessage.newBuilder().setRemoteConfigure(RemoteConfigure.newBuilder()
                    .setCode1(c.active)
                    .setDeviceInfo(DEVICE_INFO)
                    .build()).build());
        } else if (msg.hasRemoteSetActive()) {
            write(c, RemoteMessage.newBuilder().setRemoteSetActive(
                    RemoteSetActive.newBuilder().setActive(c.active).build()).build());
        } else if (msg.hasRemotePingRequest()) {
            write(c, RemoteMessage.newBuilder().setRemotePingResponse(RemotePingResponse.newBuilder()
                    .setVal1(msg.getRemotePingRequest().getVal1()).build()).build());
        } else if (msg.hasRemoteStart()) {
            on = msg.getRemoteStart().getStarted();
            c.started = true;
            c.ready.countDown();
        }
        // IME, volume, voice and error messages are not needed by Jarvis.
    }

    private void drop(Connection c) {
        if (current.compareAndSet(c, null)) on = false;
        closeQuietly(c.socket);
    }

    /** Maps a read or write failure on an open connection to a TvException. */
    static TvException failure(IOException e, String tlsFailure) {
        TvException inner = TvException.find(e);
        if (inner != null) return inner;
        if (e instanceof InvalidProtocolBufferException) return new TvException(TvException.PROTOCOL, e);
        if (e instanceof SSLException) return new TvException(tlsFailure, e);
        return new TvException(TvException.UNREACHABLE, e);
    }

    /**
     * A paired TV sends RemoteConfigure as soon as TLS is up. With TLS 1.3 a TV that refuses our
     * certificate only says so after our handshake has finished, and the JDK and Android often
     * report that as a reset or broken pipe rather than an SSLException. So a connection that
     * dies before the TV said anything was refused: not_paired, unless it merely timed out.
     */
    static TvException silentFailure(IOException e) {
        TvException f = failure(e, TvException.NOT_PAIRED);
        if (!TvException.UNREACHABLE.equals(f.reason) || e instanceof SocketTimeoutException) return f;
        return new TvException(TvException.NOT_PAIRED, e);
    }

    /**
     * Opens a TCP connection to {@code host}, an IP address literal (a name would be resolved
     * with no timeout), and completes the TLS handshake, both within timeoutMs, and leaves
     * the socket's read timeout at what is left of it. A TCP failure or
     * a handshake timeout is unreachable; any other handshake failure (alert, reset) is the
     * TrustManager's TvException if it threw one, else {@code tlsFailure}.
     */
    static SSLSocket open(SSLSocketFactory factory, String host, int port, int timeoutMs, String tlsFailure)
            throws TvException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(host, port), timeoutMs);
            raw.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
            raw.setTcpNoDelay(true);
        } catch (IOException | IllegalArgumentException e) {
            closeQuietly(raw);
            throw new TvException(TvException.UNREACHABLE, e);
        }
        try {
            SSLSocket socket = (SSLSocket) factory.createSocket(raw, host, port, true);
            socket.startHandshake();
            return socket;
        } catch (IOException e) {
            closeQuietly(raw);
            TvException inner = TvException.find(e);
            if (inner != null) throw inner;
            throw new TvException(e instanceof SocketTimeoutException ? TvException.UNREACHABLE : tlsFailure, e);
        }
    }

    static void closeQuietly(Socket s) {
        try {
            // The JDK's TLS 1.3 close reads for the peer's close_notify for up to SO_TIMEOUT;
            // with no timeout it only drains what has already arrived.
            s.setSoTimeout(0);
        } catch (IOException ignored) {
            // closing anyway
        }
        try {
            s.close();
        } catch (IOException ignored) {
            // already gone
        }
    }
}
