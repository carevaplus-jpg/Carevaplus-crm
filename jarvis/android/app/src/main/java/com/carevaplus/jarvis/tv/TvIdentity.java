package com.carevaplus.jarvis.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import com.carevaplus.jarvis.BrainFactory;
import java.net.Socket;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;
import javax.security.auth.x500.X500Principal;

/**
 * This phone's identity towards the TV: an RSA key kept in AndroidKeyStore (alias jarvis_tv), and
 * the TLS trust rule for the TV's own self-signed certificate. The key never leaves the keystore.
 * Needs a real device: AndroidKeyStore does not exist on the JVM.
 */
public final class TvIdentity {
    static final String ALIAS = "jarvis_tv";
    public static final String PREF_NAME = "dev_tv_name";
    public static final String PREF_HOST = "dev_tv_host";
    public static final String PREF_CERT = "dev_tv_cert";
    /** Set after pairing: the first good command-port handshake re-pins to the certificate it shows. */
    public static final String PREF_REPIN = "dev_tv_repin";
    /** Which key parameters the jarvis_tv key was made with; an older key is replaced (and the TV re-paired). */
    static final String PREF_KEY_VERSION = "dev_tv_key_v";
    static final int KEY_VERSION = 2;

    private TvIdentity() {}

    /** Trust rule while pairing: accept the TV's certificate and remember its hash. */
    public static final class Pairing {
        public final SSLSocketFactory factory;
        private volatile String certHash = "";

        private Pairing(Context c) throws TvException {
            factory = build(c, new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String type) {}
                @Override public void checkServerTrusted(X509Certificate[] chain, String type)
                        throws CertificateException {
                    certHash = sha256(chain);
                }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            });
        }

        /** SHA-256 (hex) of the certificate the TV showed in the last handshake; empty before one. */
        public String certHash() { return certHash; }
    }

    /** A factory for talking to an already paired TV: the TV's certificate must be the pinned one. */
    public static SSLSocketFactory sslFactory(Context c) throws TvException {
        SharedPreferences prefs = BrainFactory.prefs(c);
        return build(c, new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String type) {}
            @Override public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                String presented = sha256(chain);
                TvPin.Verdict v = TvPin.decide(prefs.getString(PREF_CERT, ""), !prefs.getString(PREF_HOST, "").isEmpty(),
                        prefs.getBoolean(PREF_REPIN, false), presented);
                switch (v) {
                    case ACCEPT_AND_RECORD:
                        prefs.edit().putString(PREF_CERT, presented).putBoolean(PREF_REPIN, false).apply();
                        break;
                    case NOT_PAIRED:
                        throw new CertificateException(new TvException(TvException.NOT_PAIRED));
                    case IDENTITY_CHANGED:
                        throw new CertificateException(new TvException(TvException.IDENTITY_CHANGED));
                    default:
                        break;
                }
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        });
    }

    /** A factory for pairing a new TV, which does not insist on the old TV's certificate. */
    public static Pairing forPairing(Context c) throws TvException {
        return new Pairing(c);
    }

    private static SSLSocketFactory build(Context c, TrustManager trust) throws TvException {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            SharedPreferences prefs = BrainFactory.prefs(c);
            if (ks.containsAlias(ALIAS) && prefs.getInt(PREF_KEY_VERSION, 1) != KEY_VERSION) {
                // Made with older parameters, which TLS may not be able to sign with: start over.
                ks.deleteEntry(ALIAS);
                prefs.edit().remove(PREF_CERT).remove(PREF_HOST).remove(PREF_NAME).apply();
            }
            if (!ks.containsAlias(ALIAS)) {
                createKey();
                prefs.edit().putInt(PREF_KEY_VERSION, KEY_VERSION).apply();
            }
            PrivateKey key = (PrivateKey) ks.getKey(ALIAS, null);
            java.security.cert.Certificate[] chain = ks.getCertificateChain(ALIAS);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(new KeyManager[]{new Keys(key, castChain(chain))}, new TrustManager[]{trust}, new SecureRandom());
            return ctx.getSocketFactory();
        } catch (Exception e) {
            throw new TvException(TvException.PROTOCOL, e);
        }
    }

    private static void createKey() throws Exception {
        long now = System.currentTimeMillis();
        KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
        g.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN
                        | KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                // Conscrypt signs TLS through whichever of NONEwithRSA, RSA/ECB/PKCS1Padding or
                // RSA/ECB/NoPadding it picks, so allow all of them.
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE, KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                .setRandomizedEncryptionRequired(false)
                .setCertificateSubject(new X500Principal("CN=Jarvis"))
                .setCertificateSerialNumber(java.math.BigInteger.valueOf(now))
                .setCertificateNotBefore(new Date(now - 24L * 3600 * 1000))
                .setCertificateNotAfter(new Date(now + 20L * 365 * 24 * 3600 * 1000))
                .build());
        g.generateKeyPair();
    }

    private static X509Certificate[] castChain(java.security.cert.Certificate[] chain) {
        X509Certificate[] out = new X509Certificate[chain.length];
        for (int i = 0; i < chain.length; i++) out[i] = (X509Certificate) chain[i];
        return out;
    }

    static String sha256(X509Certificate[] chain) throws CertificateException {
        if (chain == null || chain.length == 0) throw new CertificateException("no certificate");
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (java.security.GeneralSecurityException e) {
            throw new CertificateException(e);
        }
    }

    /** Always offers the one jarvis_tv key. */
    private static final class Keys extends X509ExtendedKeyManager {
        private final PrivateKey key;
        private final X509Certificate[] chain;

        Keys(PrivateKey key, X509Certificate[] chain) {
            this.key = key;
            this.chain = chain;
        }

        @Override public String[] getClientAliases(String type, Principal[] issuers) { return new String[]{ALIAS}; }
        @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket s) { return ALIAS; }
        @Override public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine e) { return ALIAS; }
        @Override public String[] getServerAliases(String type, Principal[] issuers) { return null; }
        @Override public String chooseServerAlias(String type, Principal[] issuers, Socket s) { return null; }
        @Override public X509Certificate[] getCertificateChain(String alias) { return ALIAS.equals(alias) ? chain : null; }
        @Override public PrivateKey getPrivateKey(String alias) { return ALIAS.equals(alias) ? key : null; }
    }
}
