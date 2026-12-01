package com.carevaplus.jarvis.hand;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The hologram core: a wireframe icosphere (subdivision 2) and three tilted orbit rings in additive cyan on a
 * transparent background. Everything GL happens on the GL thread; {@link #rotateBy} and {@link #pulse} only set
 * volatile fields. After the GLSurfaceView is paused the EGL context is lost, so {@link #onSurfaceCreated}
 * rebuilds every GL object (and the buffers are re-uploaded from client memory each time).
 */
public final class CoreRenderer implements GLSurfaceView.Renderer {
    private static final float IDLE_DEG_PER_S = 12f;
    private static final long PULSE_MS = 250;
    private static final int RING_SEGMENTS = 96;
    // Cyan #2FE6FF
    private static final float R = 0x2F / 255f, G = 0xE6 / 255f, B = 1f;

    private volatile float yaw, pitch;          // degrees, from the user's drag
    private volatile long pulseStartMs = -1;

    private int program, aPos, uMvp, uColor;
    private int aspectW = 1, aspectH = 1;
    private long lastNs;
    private float idleYaw;

    private FloatBuffer sphereVerts;
    private ShortBuffer sphereLines;
    private int sphereLineCount;
    private FloatBuffer ringVerts;

    private final float[] proj = new float[16], view = new float[16], model = new float[16];
    private final float[] vp = new float[16], mvp = new float[16], tmp = new float[16];

    /** Drag: turn the core by these many degrees. Thread-safe enough for UI-thread writes. */
    public void rotateBy(float dxDeg, float dyDeg) {
        yaw += dxDeg;
        pitch = Math.max(-80f, Math.min(80f, pitch + dyDeg));
    }

    /** Click flash: brightens the core for 250 ms. */
    public void pulse() { pulseStartMs = SystemClock.uptimeMillis(); }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 0f);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);   // additive glow
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        program = link(
                "uniform mat4 uMvp; attribute vec3 aPos; void main(){ gl_Position = uMvp * vec4(aPos, 1.0); }",
                "precision mediump float; uniform vec4 uColor; void main(){ gl_FragColor = uColor; }");
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        uMvp = GLES20.glGetUniformLocation(program, "uMvp");
        uColor = GLES20.glGetUniformLocation(program, "uColor");
        buildGeometry();
        lastNs = System.nanoTime();
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        aspectW = Math.max(1, width);
        aspectH = Math.max(1, height);
        GLES20.glViewport(0, 0, width, height);
        Matrix.perspectiveM(proj, 0, 40f, (float) aspectW / aspectH, 0.1f, 20f);
        Matrix.setLookAtM(view, 0, 0, 0, 4.2f, 0, 0, 0, 0, 1, 0);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;
        idleYaw = (idleYaw + IDLE_DEG_PER_S * dt) % 360f;

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (program == 0) return;
        GLES20.glUseProgram(program);
        GLES20.glEnableVertexAttribArray(aPos);

        long ps = pulseStartMs;
        float pulse = 0f;
        if (ps >= 0) {
            long age = SystemClock.uptimeMillis() - ps;
            if (age < PULSE_MS) pulse = 1f - age / (float) PULSE_MS;
        }
        float scale = 1f + 0.12f * pulse;

        Matrix.setIdentityM(model, 0);
        Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f);
        Matrix.rotateM(model, 0, yaw + idleYaw, 0f, 1f, 0f);
        Matrix.scaleM(model, 0, scale, scale, scale);

        // Sphere
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        GLES20.glUniform4f(uColor, R, G, B, 0.55f + 0.45f * pulse);
        GLES20.glLineWidth(1.5f);
        sphereVerts.position(0);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 12, sphereVerts);
        sphereLines.position(0);
        GLES20.glDrawElements(GLES20.GL_LINES, sphereLineCount, GLES20.GL_UNSIGNED_SHORT, sphereLines);

        // Three tilted orbit rings, each spinning at its own pace
        ringVerts.position(0);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 12, ringVerts);
        float[] tiltX = {70f, 20f, -45f}, tiltZ = {0f, 60f, -30f}, speed = {1f, -1.4f, 0.7f};
        for (int i = 0; i < 3; i++) {
            Matrix.setIdentityM(model, 0);
            Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(model, 0, yaw, 0f, 1f, 0f);
            Matrix.rotateM(model, 0, tiltZ[i], 0f, 0f, 1f);
            Matrix.rotateM(model, 0, tiltX[i], 1f, 0f, 0f);
            Matrix.rotateM(model, 0, idleYaw * 2f * speed[i], 0f, 0f, 1f);
            float s = 1.35f + 0.1f * i + 0.12f * pulse;
            Matrix.scaleM(model, 0, s, s, s);
            Matrix.multiplyMM(tmp, 0, vp, 0, model, 0);
            GLES20.glUniformMatrix4fv(uMvp, 1, false, tmp, 0);
            GLES20.glUniform4f(uColor, R, G, B, 0.8f);
            GLES20.glLineWidth(2f);
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, RING_SEGMENTS);
        }
        GLES20.glDisableVertexAttribArray(aPos);
    }

    // ------------------------------------------------------------------ geometry

    private void buildGeometry() {
        // Icosahedron
        float t = (1f + (float) Math.sqrt(5)) / 2f;
        List<float[]> v = new ArrayList<>();
        float[][] base = {{-1, t, 0}, {1, t, 0}, {-1, -t, 0}, {1, -t, 0}, {0, -1, t}, {0, 1, t}, {0, -1, -t}, {0, 1, -t},
                {t, 0, -1}, {t, 0, 1}, {-t, 0, -1}, {-t, 0, 1}};
        for (float[] p : base) v.add(normalize(p));
        int[][] faces = {{0, 11, 5}, {0, 5, 1}, {0, 1, 7}, {0, 7, 10}, {0, 10, 11}, {1, 5, 9}, {5, 11, 4}, {11, 10, 2},
                {10, 7, 6}, {7, 1, 8}, {3, 9, 4}, {3, 4, 2}, {3, 2, 6}, {3, 6, 8}, {3, 8, 9}, {4, 9, 5}, {2, 4, 11},
                {6, 2, 10}, {8, 6, 7}, {9, 8, 1}};
        List<int[]> tris = new ArrayList<>();
        for (int[] f : faces) tris.add(f);
        for (int level = 0; level < 2; level++) {                     // subdivision 2
            Map<Long, Integer> mid = new HashMap<>();
            List<int[]> next = new ArrayList<>();
            for (int[] f : tris) {
                int a = midpoint(v, mid, f[0], f[1]), b = midpoint(v, mid, f[1], f[2]), c = midpoint(v, mid, f[2], f[0]);
                next.add(new int[]{f[0], a, c});
                next.add(new int[]{f[1], b, a});
                next.add(new int[]{f[2], c, b});
                next.add(new int[]{a, b, c});
            }
            tris = next;
        }
        float[] vf = new float[v.size() * 3];
        for (int i = 0; i < v.size(); i++) System.arraycopy(v.get(i), 0, vf, i * 3, 3);
        sphereVerts = floats(vf);
        // Unique edges
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<Short> idx = new ArrayList<>();
        for (int[] f : tris) {
            for (int e = 0; e < 3; e++) {
                int a = f[e], b = f[(e + 1) % 3];
                long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
                if (seen.add(key)) { idx.add((short) a); idx.add((short) b); }
            }
        }
        sphereLineCount = idx.size();
        ByteBuffer ib = ByteBuffer.allocateDirect(idx.size() * 2).order(ByteOrder.nativeOrder());
        sphereLines = ib.asShortBuffer();
        for (short s : idx) sphereLines.put(s);
        sphereLines.position(0);

        float[] rf = new float[RING_SEGMENTS * 3];
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a = 2 * Math.PI * i / RING_SEGMENTS;
            rf[i * 3] = (float) Math.cos(a);
            rf[i * 3 + 1] = (float) Math.sin(a);
            rf[i * 3 + 2] = 0f;
        }
        ringVerts = floats(rf);
    }

    private static int midpoint(List<float[]> v, Map<Long, Integer> cache, int a, int b) {
        long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
        Integer hit = cache.get(key);
        if (hit != null) return hit;
        float[] pa = v.get(a), pb = v.get(b);
        v.add(normalize(new float[]{(pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2, (pa[2] + pb[2]) / 2}));
        int i = v.size() - 1;
        cache.put(key, i);
        return i;
    }

    private static float[] normalize(float[] p) {
        float l = (float) Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        return new float[]{p[0] / l, p[1] / l, p[2] / l};
    }

    private static FloatBuffer floats(float[] a) {
        FloatBuffer fb = ByteBuffer.allocateDirect(a.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(a).position(0);
        return fb;
    }

    // ------------------------------------------------------------------ shaders

    private static int link(String vs, String fs) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vs), f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
        if (v == 0 || f == 0) return 0;
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        return ok[0] == 0 ? 0 : p;
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        return ok[0] == 0 ? 0 : s;
    }
}
