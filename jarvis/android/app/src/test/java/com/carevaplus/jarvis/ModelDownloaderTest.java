package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class ModelDownloaderTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void onlyHttpsIsAllowed() {
        assertTrue(ModelDownloader.isHttps("https://huggingface.co/x"));
        assertFalse(ModelDownloader.isHttps("http://huggingface.co/x"));
        assertFalse(ModelDownloader.isHttps("file:///etc/passwd"));
        assertFalse(ModelDownloader.isHttps(null));
    }

    @Test public void sha256IsHex() throws Exception {
        File f = tmp.newFile();
        Files.write(f.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ModelDownloader.sha256Of(f));
    }
}
