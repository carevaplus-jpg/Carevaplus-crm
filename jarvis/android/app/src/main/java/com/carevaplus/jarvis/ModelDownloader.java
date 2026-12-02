package com.carevaplus.jarvis;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Downloads the on-phone model with resume support (a 1.3 GB file on mobile networks). */
final class ModelDownloader {
    interface Progress { void onProgress(long done, long total); }

    private volatile boolean cancelled;

    void cancel() { cancelled = true; }

    void download(String url, File dest, long expectedBytes, Progress progress) throws JarvisClient.JarvisException {
        download(url, dest, expectedBytes, null, progress);
    }

    /** @param sha256 expected SHA-256 (hex) of the finished file, or null to skip the check; a mismatch deletes the file */
    void download(String url, File dest, long expectedBytes, String sha256, Progress progress) throws JarvisClient.JarvisException {
        File part = new File(dest.getPath() + ".part");
        long have = part.isFile() ? part.length() : 0;
        if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
        if (dest.getParentFile() != null && dest.getParentFile().getUsableSpace() < (expectedBytes - have) + 50_000_000L) {
            throw new JarvisClient.JarvisException(expectedBytes > 1_000_000_000L
                    ? "Not enough free space. The AI model needs about 1.4 GB."
                    : "Not enough free space for this download. Free up some storage and try again.");
        }
        HttpURLConnection conn = null;
        try {
            String next = url;
            if (!isHttps(next)) throw new JarvisClient.JarvisException("Download refused: the address is not secure.");
            // Follow redirects manually (Hugging Face redirects to a CDN on another host).
            for (int hops = 0; ; hops++) {
                conn = (HttpURLConnection) new URL(next).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                if (have > 0) conn.setRequestProperty("Range", "bytes=" + have + "-");
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400 && hops < 8) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    next = new URL(new URL(next), loc).toString();
                    if (!isHttps(next)) throw new JarvisClient.JarvisException("Download refused: redirected to an insecure address.");
                    continue;
                }
                if (code == 416) { have = part.length(); break; } // already complete
                if (code == 200) have = 0;                          // server ignored Range: start over
                else if (code != 206) throw new JarvisClient.JarvisException("Download failed (error " + code + "). Try again later.");
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(part, have > 0)) {
                    byte[] buf = new byte[1 << 16];
                    long done = have;
                    long lastReport = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled) throw new JarvisClient.JarvisException("Download paused. Tap Download again to continue.");
                        out.write(buf, 0, n);
                        done += n;
                        if (done - lastReport > 2_000_000) { progress.onProgress(done, expectedBytes); lastReport = done; }
                    }
                    progress.onProgress(done, expectedBytes);
                }
                break;
            }
        } catch (IOException e) {
            throw new JarvisClient.JarvisException("Download interrupted (" + e.getMessage() + "). Tap Download again to continue where it stopped.");
        } finally {
            if (conn != null) conn.disconnect();
        }
        if (part.length() != expectedBytes) {
            if (part.length() > expectedBytes) part.delete();
            throw new JarvisClient.JarvisException("Download incomplete. Tap Download again to continue.");
        }
        if (sha256 != null && !sha256.equalsIgnoreCase(sha256Of(part))) {
            part.delete();
            throw new JarvisClient.JarvisException("A downloaded file failed its safety check and was discarded. Tap Download to try again.");
        }
        if (!part.renameTo(dest)) throw new JarvisClient.JarvisException("Could not save the model file.");
    }

    static boolean isHttps(String url) { return url != null && url.regionMatches(true, 0, "https://", 0, 8); }

    static String sha256Of(File f) throws JarvisClient.JarvisException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new JarvisClient.JarvisException("Could not check the downloaded file.");
        }
    }
}
