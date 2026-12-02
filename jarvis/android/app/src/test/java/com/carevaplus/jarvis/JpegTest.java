package com.carevaplus.jarvis;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class JpegTest {
    @Test public void landscapeScalesLongEdge() { assertArrayEquals(new int[]{1024, 768}, Jpeg.targetSize(4000, 3000, 1024)); }
    @Test public void portraitScalesLongEdge() { assertArrayEquals(new int[]{768, 1024}, Jpeg.targetSize(3000, 4000, 1024)); }
    @Test public void neverScalesUp() { assertArrayEquals(new int[]{800, 600}, Jpeg.targetSize(800, 600, 1024)); }
    @Test public void exifRotationWinsOverCameraX() {
        assertEquals(90, Jpeg.rotation(90, 270));
        assertEquals(270, Jpeg.rotation(0, 270));
        assertEquals(0, Jpeg.rotation(0, 0));
    }
}
