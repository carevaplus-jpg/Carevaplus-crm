package com.carevaplus.jarvis.tv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.carevaplus.jarvis.tv.proto.PoloProto.ConfigurationAck;
import com.carevaplus.jarvis.tv.proto.PoloProto.Options;
import com.carevaplus.jarvis.tv.proto.PoloProto.OuterMessage;
import com.carevaplus.jarvis.tv.proto.PoloProto.PairingRequestAck;
import com.carevaplus.jarvis.tv.proto.PoloProto.SecretAck;
import com.google.protobuf.ByteString;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class TvPairingTest {
    // Golden vector. The moduli are RSA-2048 public keys generated with Bouncy Castle (picked so
    // that the hash for CODE starts with 0xA1, as a real TV's code would). EXPECTED_SECRET is what
    // androidtvremote2 0.3.3's own PairingProtocol.async_finish_pairing sends for them:
    //   python -I src/test/resources/tv/golden.py CLIENT_N SERVER_N 010001 A1B2C3
    private static final String CLIENT_N = "BB2A9382509A31D88578D4CB09C6C30595E3CD7AB3422A7ADA2A14D31DA89E98"
            + "6C4A5C4578E549101DE57D2EF50BB3D8E6ED7C223F6B5C2D5759B7795FD8804B"
            + "D83A726256C5249DE0BDD6A73164F9E61A0DD1A66690D06F6360DBD0B026C850"
            + "02033A410018569C53322FC2E74B4CFA87D5A3A02FF7EEF0F0503A51D2434024"
            + "67FCF6B3E8D51D0B4C3A939D96396B34A1DC61BD09A28C0F4542D16E8A5DD14F"
            + "D7D02E7E9B414BAD0786173CA4EF0AC111E249F53845C8F1B92782298B00E56B"
            + "916C94BC489B87763343B183F6724923E5D2DD4586BF0FD8A7EC7ECC3B771392"
            + "AFBF4F3E79A0AC96F070B0756F7049BD5682BD31BD9BC49D804580AA6F66E3B1";
    private static final String SERVER_N = "B6C76EAC316B55960DAD7008499D96C2B3FC39E72FB80DA666A5DD0921E6A236"
            + "06EE4F273B4FDD7C00D0E617BFB984A8D081F2FBB0B3073C6E1AC05E1CB93D4A"
            + "F09420074483EAF9176D678775A92E1798B3B21F2CC579E8FBA2176E4EDB046A"
            + "43989BEC549BAEA324C0BA6790A0D3C052323110253904750F03EC19031893A4"
            + "E66DBB1E938BAAECF6D6F7EC9DEDA19AE8BA0F9E922C87C5C991AE848DF6E3E0"
            + "FDF7F42F50D35249E6E6566201E2DE541B3F1FC387CC936DCD3955F9D52ED31A"
            + "621E1F64993180DADCFD5229A2E4BBF0C018E5E5099252C7A10FB3EA0CB97F74"
            + "166E6DE5CE5D2A9A9DA83A3627BB4D497B6CBC5D4488D86C2CDC07A51EEAEE0D";
    private static final String EXPONENT = "010001";
    private static final String CODE = "A1B2C3";
    private static final String EXPECTED_SECRET = "A1665451543668C2160948ACDAAACC807893661C9AAC9DBC9BBE1AD9073840D6";

    private static RSAPublicKey rsa(String modulusHex, String exponentHex) throws Exception {
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(
                new RSAPublicKeySpec(new BigInteger(modulusHex, 16), new BigInteger(exponentHex, 16)));
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    @Test public void usesPort6467() {
        assertEquals(6467, TvPairing.PORT);
    }

    @Test public void secretMatchesAndroidTvRemote2() throws Exception {
        byte[] secret = TvPairing.secret(rsa(CLIENT_N, EXPONENT), rsa(SERVER_N, EXPONENT), CODE);
        assertArrayEquals(hex(EXPECTED_SECRET), secret);
        // The code is hex, so its case does not matter.
        assertArrayEquals(secret, TvPairing.secret(rsa(CLIENT_N, EXPONENT), rsa(SERVER_N, EXPONENT), "a1b2c3"));
    }

    @Test public void codeMatchesChecksFirstByte() throws Exception {
        byte[] secret = TvPairing.secret(rsa(CLIENT_N, EXPONENT), rsa(SERVER_N, EXPONENT), CODE);
        assertTrue(TvPairing.codeMatches(secret, CODE));
        assertTrue(TvPairing.codeMatches(secret, "a1b2c3"));
        assertFalse(TvPairing.codeMatches(secret, "00B2C3"));
        assertFalse(TvPairing.codeMatches(secret, "ZZB2C3"));
        assertFalse(TvPairing.codeMatches(secret, ""));
    }

    // ---- the pairing conversation against a fake TV ----

    private static OuterMessage.Builder ok() {
        return OuterMessage.newBuilder().setProtocolVersion(2).setStatus(OuterMessage.Status.STATUS_OK);
    }

    /** Runs the TV side of pairing in the background; publishes the code once it is "shown". */
    private static final class PairingTv {
        final FakeTv tv;
        final AtomicReference<String> code = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final java.util.List<OuterMessage> received = new java.util.concurrent.CopyOnWriteArrayList<>();
        final Thread thread;

        PairingTv(FakeTv tv, OuterMessage.Status secretReply) {
            this.tv = tv;
            thread = new Thread(() -> {
                try {
                    tv.accept();
                    received.add(tv.readPolo());
                    tv.send(ok().setPairingRequestAck(PairingRequestAck.newBuilder().setServerName("FakeTv")).build());
                    received.add(tv.readPolo());
                    tv.send(ok().setOptions(Options.newBuilder()
                            .addInputEncodings(Options.Encoding.newBuilder()
                                    .setType(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL)
                                    .setSymbolLength(6))
                            .setPreferredRole(Options.RoleType.ROLE_TYPE_INPUT)).build());
                    received.add(tv.readPolo());
                    RSAPublicKey client = (RSAPublicKey) tv.peerCertificate().getPublicKey();
                    RSAPublicKey server = (RSAPublicKey) tv.identity.cert.getPublicKey();
                    byte[] expected = TvPairing.secret(client, server, "00B2C3");
                    code.set(String.format(Locale.ROOT, "%02X", expected[0] & 0xff) + "B2C3");
                    tv.send(ok().setConfigurationAck(ConfigurationAck.newBuilder()).build());
                    OuterMessage secret = tv.readPolo();
                    received.add(secret);
                    if (secretReply == OuterMessage.Status.STATUS_OK) {
                        assertArrayEquals(expected, secret.getSecret().getSecret().toByteArray());
                        tv.send(ok().setSecretAck(SecretAck.newBuilder().setSecret(ByteString.copyFrom(expected))).build());
                    } else {
                        tv.send(OuterMessage.newBuilder().setProtocolVersion(2).setStatus(secretReply).build());
                    }
                } catch (Throwable e) {
                    error.compareAndSet(null, e);
                }
            }, "fake-tv-pairing");
            thread.setDaemon(true);
            thread.start();
        }
    }

    @Test public void pairsWithTheShownCode() throws Exception {
        try (FakeTv tv = new FakeTv()) {
            PairingTv fake = new PairingTv(tv, OuterMessage.Status.STATUS_OK);
            TvPairing pairing = new TvPairing(FakeTv.clientFactory(), "127.0.0.1", tv.port());
            pairing.start();
            assertTrue(fake.code.get() != null);

            OuterMessage request = fake.received.get(0);
            assertEquals(2, request.getProtocolVersion());
            assertEquals(OuterMessage.Status.STATUS_OK, request.getStatus());
            assertEquals("atvremote", request.getPairingRequest().getServiceName());
            assertEquals("Jarvis", request.getPairingRequest().getClientName());

            Options options = fake.received.get(1).getOptions();
            assertEquals(Options.RoleType.ROLE_TYPE_INPUT, options.getPreferredRole());
            assertEquals(1, options.getInputEncodingsCount());
            assertEquals(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL, options.getInputEncodings(0).getType());
            assertEquals(6, options.getInputEncodings(0).getSymbolLength());

            OuterMessage configuration = fake.received.get(2);
            assertEquals(Options.RoleType.ROLE_TYPE_INPUT, configuration.getConfiguration().getClientRole());
            assertEquals(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL,
                    configuration.getConfiguration().getEncoding().getType());
            assertEquals(6, configuration.getConfiguration().getEncoding().getSymbolLength());

            pairing.finish(fake.code.get().toLowerCase(Locale.ROOT));
            fake.thread.join(5000);
            assertNull(fake.error.get());
            assertEquals(4, fake.received.size());
            assertTrue(fake.received.get(3).hasSecret());
        }
    }

    @Test public void wrongCodeIsRejectedBeforeSending() throws Exception {
        try (FakeTv tv = new FakeTv()) {
            PairingTv fake = new PairingTv(tv, OuterMessage.Status.STATUS_OK);
            TvPairing pairing = new TvPairing(FakeTv.clientFactory(), "127.0.0.1", tv.port());
            pairing.start();
            String good = fake.code.get();
            String wrongFirstByte = String.format(Locale.ROOT, "%02X",
                    (Integer.parseInt(good.substring(0, 2), 16) + 1) & 0xff);
            for (String wrong : new String[] {wrongFirstByte + good.substring(2), "12345", "GGGGGG", null}) {
                try {
                    pairing.finish(wrong);
                    fail("accepted " + wrong);
                } catch (TvException e) {
                    assertEquals("wrong_code", e.reason);
                }
            }
            assertEquals(3, fake.received.size());
            // The TV is still waiting, so the right code still works.
            pairing.finish(good);
            fake.thread.join(5000);
            assertNull(fake.error.get());
        }
    }

    @Test public void badSecretFromTheTvIsWrongCode() throws Exception {
        try (FakeTv tv = new FakeTv()) {
            PairingTv fake = new PairingTv(tv, OuterMessage.Status.STATUS_BAD_SECRET);
            TvPairing pairing = new TvPairing(FakeTv.clientFactory(), "127.0.0.1", tv.port());
            pairing.start();
            try {
                pairing.finish(fake.code.get());
                fail("TV said bad secret");
            } catch (TvException e) {
                assertEquals("wrong_code", e.reason);
            }
            fake.thread.join(5000);
            assertNull(fake.error.get());
        }
    }
}
