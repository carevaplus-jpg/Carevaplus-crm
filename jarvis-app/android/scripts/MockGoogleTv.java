import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import javax.net.ssl.*;

/**
 * A stand-in Google TV for the emulator test: pairing on 6467, the remote on 6466, and a stand-in
 * for YouTube's search on 8095. It already "knows" another phone, and names only that one when it
 * asks for a certificate, as a TV in use does. Usage: java MockGoogleTv.java <keystore.p12> <out-dir>
 */
public class MockGoogleTv {
    static File out; static PrivateKey key; static X509Certificate me;
    static volatile String front = "com.google.android.apps.tv.launcherx";
    static synchronized void say(String s) { try (FileWriter w = new FileWriter(new File(out, "gtv.txt"), true)) { w.write(System.currentTimeMillis() + " " + s + "\n"); } catch (IOException e) { throw new UncheckedIOException(e); } }

    // ---- a tiny protobuf
    static void varint(OutputStream o, long v) throws IOException { while ((v & ~0x7FL) != 0) { o.write((int) (v & 0x7F) | 0x80); v >>>= 7; } o.write((int) v); }
    static long varint(InputStream i) throws IOException { long r = 0; for (int s = 0; s < 64; s += 7) { int b = i.read(); if (b < 0) throw new EOFException(); r |= (long) (b & 0x7F) << s; if ((b & 0x80) == 0) return r; } throw new IOException(); }
    static byte[] num(int f, long v) { try { var o = new ByteArrayOutputStream(); varint(o, (long) f << 3); varint(o, v); return o.toByteArray(); } catch (IOException e) { throw new UncheckedIOException(e); } }
    static byte[] sub(int f, byte[]... parts) { try { var in = new ByteArrayOutputStream(); for (byte[] p : parts) in.write(p); var o = new ByteArrayOutputStream(); varint(o, (long) f << 3 | 2); varint(o, in.size()); in.writeTo(o); return o.toByteArray(); } catch (IOException e) { throw new UncheckedIOException(e); } }
    static byte[] str(int f, String s) { return sub(f, s.getBytes()); }
    static void send(OutputStream o, byte[]... parts) throws IOException { var in = new ByteArrayOutputStream(); for (byte[] p : parts) in.write(p); var all = new ByteArrayOutputStream(); varint(all, in.size()); in.writeTo(all); synchronized (o) { o.write(all.toByteArray()); o.flush(); } }
    static Map<Integer, Object> read(InputStream i) throws IOException { int n = (int) varint(i); return parse(i.readNBytes(n)); }
    static Map<Integer, Object> parse(byte[] b) throws IOException { var m = new HashMap<Integer, Object>(); var i = new ByteArrayInputStream(b); while (i.available() > 0) { long k = varint(i); if ((k & 7) == 0) m.put((int) (k >> 3), varint(i)); else if ((k & 7) == 2) m.put((int) (k >> 3), i.readNBytes((int) varint(i))); else throw new IOException("wire " + (k & 7)); } return m; }

    static SSLContext tls(X509Certificate other) throws Exception {
        var ks = KeyStore.getInstance("PKCS12"); ks.load(null, null); ks.setKeyEntry("tv", key, new char[]{'x'}, new java.security.cert.Certificate[]{me});
        var kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); kmf.init(ks, new char[]{'x'});
        var trust = new X509ExtendedTrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[]{other}; }
            public void checkClientTrusted(X509Certificate[] c, String a) {} public void checkServerTrusted(X509Certificate[] c, String a) {}
            public void checkClientTrusted(X509Certificate[] c, String a, java.net.Socket s) {} public void checkServerTrusted(X509Certificate[] c, String a, java.net.Socket s) {}
            public void checkClientTrusted(X509Certificate[] c, String a, SSLEngine s) {} public void checkServerTrusted(X509Certificate[] c, String a, SSLEngine s) {}
        };
        var x = SSLContext.getInstance("TLS"); x.init(kmf.getKeyManagers(), new TrustManager[]{trust}, new SecureRandom()); return x;
    }

    static byte[] plain(BigInteger n) { byte[] b = n.toByteArray(); return b.length > 1 && b[0] == 0 ? Arrays.copyOfRange(b, 1, b.length) : b; }
    static byte[] secret(RSAPublicKey phone, byte[] tail) throws Exception { var tv = (RSAPublicKey) me.getPublicKey(); var h = MessageDigest.getInstance("SHA-256"); h.update(plain(phone.getModulus())); h.update(plain(phone.getPublicExponent())); h.update(plain(tv.getModulus())); h.update(plain(tv.getPublicExponent())); h.update(tail); return h.digest(); }

    interface Talk { void with(SSLSocket s) throws Exception; }
    static void serve(SSLContext x, int port, Talk t) throws Exception {
        var server = (SSLServerSocket) x.getServerSocketFactory().createServerSocket(port); server.setNeedClientAuth(true);
        new Thread(() -> { while (true) try { var s = (SSLSocket) server.accept(); new Thread(() -> { try (s) { s.startHandshake(); t.with(s); } catch (Exception e) { say(port + " closed: " + e); } }).start(); } catch (IOException e) { return; } }).start();
    }

    static byte[][] fine(byte[]... more) { var all = new ArrayList<byte[]>(List.of(num(1, 2), num(2, 200))); all.addAll(List.of(more)); return all.toArray(new byte[0][]); }

    static void pair(SSLSocket s) throws Exception {
        var i = s.getInputStream(); var o = s.getOutputStream(); var phone = (RSAPublicKey) s.getSession().getPeerCertificates()[0].getPublicKey();
        read(i); send(o, fine(sub(11, str(1, "BRAVIA")))); read(i); send(o, fine(sub(20, sub(1, num(1, 3), num(2, 6)), num(3, 1)))); read(i);
        byte[] tail = {(byte) 0x3E, (byte) 0x7A}; String code = String.format("%02X3E7A", secret(phone, tail)[0] & 0xFF);
        Files.writeString(new File(out, "code.txt").toPath(), code); say("shows " + code); send(o, fine(sub(31)));
        var got = parse((byte[]) read(i).get(40)); boolean ok = Arrays.equals((byte[]) got.get(1), secret(phone, tail)); say("code " + (ok ? "right" : "wrong"));
        if (ok) send(o, fine(sub(41, sub(1, (byte[]) got.get(1))))); else send(o, num(1, 2), num(2, 402)); Thread.sleep(500);
    }

    static byte[] inFront() { return sub(20, sub(1, num(1, 4), str(12, front)), sub(2, num(1, 9))); }

    static void remote(SSLSocket s) throws Exception {
        var i = s.getInputStream(); var o = s.getOutputStream();
        send(o, sub(1, num(1, 1023), sub(2, str(1, "BRAVIA 4K"), str(2, "Sony")))); long want = 0;
        boolean live[] = {true}; var ping = new Thread(() -> { try { while (live[0]) { Thread.sleep(5000); send(o, sub(8, num(1, 7))); } } catch (Exception e) { } }); ping.setDaemon(true);
        var sound = new ByteArrayOutputStream();
        try { while (true) {
            var m = read(i);
            for (var e : m.entrySet()) { if (!(e.getValue() instanceof byte[] raw)) continue; var v = e.getKey() == 31 ? parse(raw) : parse(raw);
                switch (e.getKey()) {
                    case 1 -> { want = (Long) v.get(1); say("line opened, features " + want); send(o, sub(2)); }
                    case 2 -> { send(o, sub(40, num(1, 1))); send(o, sub(50, num(6, 100), num(7, 10))); if ((want & 4) != 0) send(o, inFront()); ping.start(); }
                    case 10 -> { long k = (Long) v.get(1); say("key " + k); if (k == 84 && (want & 8) != 0) { sound.reset(); front = "com.google.android.katniss"; send(o, inFront()); send(o, sub(30, num(1, 3), str(2, front))); } }
                    case 31 -> sound.write((byte[]) v.get(2));
                    case 32 -> { say("heard " + sound.size() + " bytes"); Files.write(new File(out, "heard.pcm").toPath(), sound.toByteArray()); front = "com.netflix.ninja"; send(o, inFront()); }
                    case 90 -> { String link = new String((byte[]) v.get(1)); say("opens " + link); front = link.contains("youtube") ? "com.google.android.youtube.tv" : link.contains("netflix") ? "com.netflix.ninja" : link.contains("sunnxt") ? "com.suntv.sunnxt" : front;
                        // An app takes a moment to come up.
                        Thread.sleep(700); if ((want & 4) != 0) send(o, inFront()); }
                    default -> { }
                } }
        } } finally { live[0] = false; }
    }

    public static void main(String[] a) throws Exception {
        out = new File(a[1]); var ks = KeyStore.getInstance("PKCS12"); try (var f = new FileInputStream(a[0])) { ks.load(f, "testtest".toCharArray()); }
        key = (PrivateKey) ks.getKey("tv", "testtest".toCharArray()); me = (X509Certificate) ks.getCertificate("tv"); var x = tls((X509Certificate) ks.getCertificate("other"));
        serve(x, 6467, MockGoogleTv::pair); serve(x, 6466, MockGoogleTv::remote);
        var web = HttpServer.create(new InetSocketAddress(8095), 0);
        web.createContext("/youtube/v3/search", h -> {
            String q = URLDecoder.decode(h.getRequestURI().getRawQuery(), "UTF-8"); say("search " + q);
            String body = "{\"items\":[{\"id\":{\"videoId\":\"wrongwrong1\"},\"snippet\":{\"title\":\"Top dances\",\"channelTitle\":\"X\"}},{\"id\":{\"videoId\":\"naareadyvid\"},\"snippet\":{\"title\":\"LEO - Naa Ready Lyric Video | Thalapathy Vijay\",\"channelTitle\":\"Sony Music South\"}},{\"id\":{\"videoId\":\"hukumhukum1\"},\"snippet\":{\"title\":\"JAILER - Hukum Lyric Video\",\"channelTitle\":\"Sun TV\"}}]}";
            byte[] b = body.getBytes(); h.getResponseHeaders().add("Content-Type", "application/json"); h.sendResponseHeaders(200, b.length); h.getResponseBody().write(b); h.close(); });
        web.start(); say("ready"); Thread.currentThread().join();
    }
}
