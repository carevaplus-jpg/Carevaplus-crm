import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;

import java.io.File;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;

/** Signs an APK (v2 signature scheme) with a key from a PKCS12 keystore, then verifies it. Uses Google's apksig library. */
public class SignApk {
    public static void main(String[] args) throws Exception {
        if (args.length != 6) {
            System.err.println("usage: SignApk <keystore.p12> <storepass> <alias> <minSdk> <in.apk> <out.apk>");
            System.exit(2);
        }
        KeyStore ks = KeyStore.getInstance("PKCS12");
        char[] pass = args[1].toCharArray();
        try (FileInputStream in = new FileInputStream(args[0])) {
            ks.load(in, pass);
        }
        PrivateKey key = (PrivateKey) ks.getKey(args[2], pass);
        X509Certificate cert = (X509Certificate) ks.getCertificate(args[2]);
        List<X509Certificate> chain = Collections.singletonList(cert);
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("CERT", key, chain).build();
        File out = new File(args[5]);
        new ApkSigner.Builder(Collections.singletonList(signer))
                .setInputApk(new File(args[4]))
                .setOutputApk(out)
                .setMinSdkVersion(Integer.parseInt(args[3]))
                .setV1SigningEnabled(false) // v2 is enough: minSdk 24 (Android 7.0) reads v2 signatures
                .setV2SigningEnabled(true)
                .build()
                .sign();
        ApkVerifier.Result r = new ApkVerifier.Builder(out).build().verify();
        System.out.println("verified=" + r.isVerified() + " v1=" + r.isVerifiedUsingV1Scheme() + " v2=" + r.isVerifiedUsingV2Scheme());
        for (ApkVerifier.IssueWithParams e : r.getErrors()) System.out.println("ERROR " + e);
        if (!r.isVerified()) System.exit(1);
    }
}
