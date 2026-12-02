package com.carevaplus.jarvis.tv;

import com.carevaplus.jarvis.tv.proto.PoloProto.Configuration;
import com.carevaplus.jarvis.tv.proto.PoloProto.Options;
import com.carevaplus.jarvis.tv.proto.PoloProto.OuterMessage;
import com.carevaplus.jarvis.tv.proto.PoloProto.PairingRequest;
import com.carevaplus.jarvis.tv.proto.PoloProto.Secret;
import com.google.protobuf.ByteString;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Pairing with an Android TV (port 6467, the "polo" protocol), following androidtvremote2
 * pairing.py. {@link #start()} makes the TV show a 6-character hex code; {@link #finish(String)}
 * proves we saw it. Afterwards the TV accepts the factory's client certificate on port 6466.
 */
public final class TvPairing implements Closeable {
    public static final int PORT = 6467;
    /** androidtvremote2 PAIRING_TIMEOUT: every step is answered by the TV, not by a person. */
    static final int TIMEOUT_MS = 10_000;
    static final String SERVICE_NAME = "atvremote";
    static final String CLIENT_NAME = "Jarvis";
    static final int PROTOCOL_VERSION = 2;
    static final int CODE_LENGTH = 6;

    private final SSLSocketFactory factory;
    private final String host;
    private final int port;
    private SSLSocket socket;
    private InputStream in;
    private OutputStream out;

    /** @param host the TV's IP address literal (e.g. from NSD); a name is resolved with no timeout */
    public TvPairing(SSLSocketFactory factory, String host) {
        this(factory, host, PORT);
    }

    TvPairing(SSLSocketFactory factory, String host, int port) {
        this.factory = factory;
        this.host = host;
        this.port = port;
    }

    /**
     * Sends PairingRequest, answers PairingRequestAck with Options and Options with
     * Configuration, and returns on ConfigurationAck, when the TV shows the code.
     */
    public void start() throws TvException {
        close();
        socket = TvRemote.open(factory, host, port, TIMEOUT_MS, TvException.PROTOCOL);
        try {
            socket.setSoTimeout(TIMEOUT_MS);
            in = socket.getInputStream();
            out = socket.getOutputStream();
            send(message().setPairingRequest(PairingRequest.newBuilder()
                    .setServiceName(SERVICE_NAME)
                    .setClientName(CLIENT_NAME)
                    .build()));
            while (true) {
                OuterMessage msg = receive();
                if (msg.getStatus() != OuterMessage.Status.STATUS_OK) {
                    throw new TvException(TvException.PROTOCOL);
                } else if (msg.hasPairingRequestAck()) {
                    send(message().setOptions(Options.newBuilder()
                            .addInputEncodings(hexEncoding())
                            .setPreferredRole(Options.RoleType.ROLE_TYPE_INPUT)
                            .build()));
                } else if (msg.hasOptions()) {
                    send(message().setConfiguration(Configuration.newBuilder()
                            .setEncoding(hexEncoding())
                            .setClientRole(Options.RoleType.ROLE_TYPE_INPUT)
                            .build()));
                } else if (msg.hasConfigurationAck()) {
                    return;
                } else {
                    throw new TvException(TvException.PROTOCOL);
                }
            }
        } catch (IOException e) {
            close();
            throw TvRemote.failure(e, TvException.PROTOCOL);
        } catch (TvException e) {
            close();
            throw e;
        }
    }

    /**
     * Sends the secret for the code the TV shows and waits for SecretAck, then closes.
     *
     * @throws TvException wrong_code if the code is not 6 hex characters, does not fit the two
     *     certificates (checked before sending, so the caller can ask again), or the TV rejects it
     */
    public void finish(String code) throws TvException {
        if (!isCode(code)) throw new TvException(TvException.WRONG_CODE);
        if (socket == null) throw new TvException(TvException.PROTOCOL);
        byte[] secret;
        try {
            SSLSession session = socket.getSession();
            Certificate[] local = session.getLocalCertificates();
            if (local == null || local.length == 0) throw new IllegalStateException("no client certificate");
            secret = secret((RSAPublicKey) local[0].getPublicKey(),
                    (RSAPublicKey) session.getPeerCertificates()[0].getPublicKey(), code);
        } catch (IOException | RuntimeException e) {
            close();
            throw new TvException(TvException.PROTOCOL, e);
        }
        if (!codeMatches(secret, code)) throw new TvException(TvException.WRONG_CODE);
        try {
            send(message().setSecret(Secret.newBuilder().setSecret(ByteString.copyFrom(secret)).build()));
            OuterMessage msg = receive();
            if (msg.getStatus() == OuterMessage.Status.STATUS_BAD_SECRET) {
                throw new TvException(TvException.WRONG_CODE);
            }
            if (msg.getStatus() != OuterMessage.Status.STATUS_OK || !msg.hasSecretAck()) {
                throw new TvException(TvException.PROTOCOL);
            }
        } catch (IOException e) {
            throw TvRemote.failure(e, TvException.PROTOCOL);
        } finally {
            close();
        }
    }

    /** True while the TV is waiting for a code: false before start() and after the TV turned a code down. */
    public boolean isStarted() { return socket != null; }

    @Override public void close() {
        if (socket != null) TvRemote.closeQuietly(socket);
        socket = null;
        in = null;
        out = null;
    }

    /**
     * androidtvremote2's pairing secret: SHA-256 over the client modulus, client exponent, server
     * modulus and server exponent (each as minimal unsigned big-endian bytes), then the hex
     * decoded code[2..] (2 bytes for a 6-character code).
     */
    public static byte[] secret(RSAPublicKey client, RSAPublicKey server, String code) {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        sha.update(unsigned(client.getModulus()));
        sha.update(unsigned(client.getPublicExponent()));
        sha.update(unsigned(server.getModulus()));
        sha.update(unsigned(server.getPublicExponent()));
        sha.update(hex(code.substring(2)));
        return sha.digest();
    }

    /** True if the code's first two hex characters equal the secret's first byte. */
    public static boolean codeMatches(byte[] secret, String code) {
        if (secret == null || secret.length == 0 || code == null || code.length() < 2) return false;
        int hi = Character.digit(code.charAt(0), 16);
        int lo = Character.digit(code.charAt(1), 16);
        return hi >= 0 && lo >= 0 && (secret[0] & 0xff) == (hi << 4 | lo);
    }

    private static boolean isCode(String code) {
        if (code == null || code.length() != CODE_LENGTH) return false;
        for (int i = 0; i < code.length(); i++) {
            if (Character.digit(code.charAt(i), 16) < 0) return false;
        }
        return true;
    }

    /** Python's int.to_bytes((n.bit_length() + 7) // 8, "big"): no sign byte. */
    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        return b.length > 1 && b[0] == 0 ? Arrays.copyOfRange(b, 1, b.length) : b;
    }

    private static byte[] hex(String s) {
        if (s.length() % 2 != 0) throw new IllegalArgumentException("odd hex length");
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(s.charAt(2 * i), 16);
            int lo = Character.digit(s.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("not hex: " + s);
            out[i] = (byte) (hi << 4 | lo);
        }
        return out;
    }

    private static Options.Encoding hexEncoding() {
        return Options.Encoding.newBuilder()
                .setType(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL)
                .setSymbolLength(CODE_LENGTH)
                .build();
    }

    private static OuterMessage.Builder message() {
        return OuterMessage.newBuilder()
                .setProtocolVersion(PROTOCOL_VERSION)
                .setStatus(OuterMessage.Status.STATUS_OK);
    }

    private void send(OuterMessage.Builder msg) throws IOException {
        Framing.write(out, msg.build());
    }

    private OuterMessage receive() throws IOException {
        return Framing.read(in, OuterMessage.parser());
    }
}
