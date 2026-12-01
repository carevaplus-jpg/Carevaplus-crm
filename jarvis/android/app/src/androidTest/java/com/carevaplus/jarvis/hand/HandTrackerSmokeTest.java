package com.carevaplus.jarvis.hand;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.InputStream;

/**
 * Loads the bundled hand model in IMAGE mode and runs it on a real photo of an open hand.
 *
 * Needs app/src/androidTest/assets/hand.jpg: a photo of one open hand, palm to the camera, on a plain
 * background (not committed, no real photo was available when this was written; a drawn or rendered hand is
 * not a valid check). Run on an arm64 phone: ./gradlew :app:connectedDebugAndroidTest --tests '*HandTrackerSmokeTest'
 */
@RunWith(AndroidJUnit4.class)
public class HandTrackerSmokeTest {
    @Test
    public void detectsOneHandWith21Landmarks() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Bitmap bmp;
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("hand.jpg")) {
            bmp = BitmapFactory.decodeStream(in);
        }
        HandLandmarker.HandLandmarkerOptions o = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(1)
                .build();
        try (HandLandmarker lm = HandLandmarker.createFromOptions(app, o)) {
            HandLandmarkerResult r = lm.detect(new BitmapImageBuilder(bmp).build());
            assertEquals(1, r.landmarks().size());
            assertEquals(21, r.landmarks().get(0).size());
        }
    }
}
