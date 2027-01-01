package dev.cinder.screen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.mojang.blaze3d.platform.GlStateManager;
import dev.cinder.screen.mixin.ShaderProgramAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.resource.Resource;
import net.minecraft.util.Identifier;
import org.lwjgl.opengl.ARBTimerQuery;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Real-time OpenGL renderer for the Cinder screen cinematic.
 *
 * Nothing is uploaded per frame: wordmarks are sampled from baked SDF
 * textures, particles live in one static vertex buffer and are animated
 * analytically in the vertex shader, and the burn fronts are evaluated per
 * pixel. The final burn is composited over the live title screen drawn into
 * the main frame buffer, followed by additive particles and a half/quarter
 * resolution bloom chain.
 */
public final class CinderRenderer {
    private static final float BLOOM_STRENGTH = 0.9f;
    private static final int TEX_UNITS = 4;

    private static final float[][] CORNERS = {
            {-1f, -1f}, {1f, -1f}, {1f, 1f}, {-1f, -1f}, {1f, 1f}, {-1f, 1f}
    };

    private static CinderRenderer instance;

    private final MinecraftClient client;
    private boolean initialized;
    private boolean failed;
    private int diagnosticFrames;
    private final ArrayDeque<GpuTimer> pendingGpuTimers = new ArrayDeque<>();

    // programs
    private int progCine;
    private int progParticles;
    private int progBlur;
    private int progBloom;
    private int emptyVao;

    // uniform locations
    private int uCineMojang;
    private int uCineCinder;
    private int uCineNoise;
    private int uCineRes;
    private int uCineTime;
    private int uCineLogoRect;
    private int uCineCinderRect;
    private int uCineMode;
    private int uPartRes;
    private int uPartTime;
    private int uPartTailFade;
    private int uBlurTex;
    private int uBlurTexel;
    private int uBlurDir;
    private int uBlurSpread;
    private int uBloomHalf;
    private int uBloomQuarter;
    private int uBloomStrength;

    // static particle geometry
    private int particleVao;
    private int particleVbo;
    private int particleVertices;

    // textures and render targets
    private int texMojang;
    private int texCinder;
    private int texNoise;
    private int fboHalfA;
    private int fboHalfB;
    private int fboQuarterA;
    private int fboQuarterB;
    private int texHalfA;
    private int texHalfB;
    private int texQuarterA;
    private int texQuarterB;
    private int targetHalfW = -1;
    private int targetHalfH = -1;
    private int targetQuarterW = -1;
    private int targetQuarterH = -1;

    private CinderRenderer(MinecraftClient client) {
        this.client = client;
    }

    public static CinderRenderer get() {
        if (instance == null) {
            instance = new CinderRenderer(MinecraftClient.getInstance());
        }
        return instance;
    }

    // ------------------------------------------------------------------ setup

    public void ensureInitialized() {
        if (initialized) {
            return;
        }
        if (failed) {
            throw new IllegalStateException("Cinder renderer is unavailable after an earlier failure");
        }
        try {
            init();
            initialized = true;
        } catch (Throwable t) {
            failed = true;
            release();
            throw new RuntimeException("Cinder renderer initialization failed", t);
        }
    }

    /**
     * Initializes and primes the complete render pipeline before the cinematic
     * timer starts. This must run on the render thread with the GL context current.
     */
    public void warmUp(int width, int height) {
        long warmUpStart = System.nanoTime();
        ensureInitialized();
        int hw = Math.max(1, width / 2);
        int hh = Math.max(1, height / 2);
        int qw = Math.max(1, width / 4);
        int qh = Math.max(1, height / 4);
        ensureTargets(hw, hh, qw, qh);

        GlState state = GlState.push();
        try {
            // Exercise every program against the real-size targets while the
            // loading screen is still visible. Nothing is drawn into Minecraft's
            // main framebuffer, so the first cinematic frame has no lazy GL work.
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboHalfA);
            GlStateManager._viewport(0, 0, hw, hh);
            GlStateManager._disableBlend();
            GlStateManager._clearColor(0f, 0f, 0f, 0f);
            GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT, false);
            float lhh = Math.min(0.75f * hw, hh) * 0.125f;
            drawCine(0.0f, hw, hh, 4f * lhh, lhh, cinderHalfW(hw, hh), cinderHalfH(hw, hh), 1f);
            GlStateManager._enableBlend();
            GlStateManager._blendFunc(GL11.GL_ONE, GL11.GL_ONE);
            drawParticles(0.0f, 1.0f, hw, hh);

            for (int unit = 0; unit < TEX_UNITS; unit++) {
                bindTexture(unit, texNoise);
            }
            blurPass(texHalfA, hw, hh, fboHalfB, hw, hh, 1f, 0f, 1.0f);
            blurPass(texHalfB, hw, hh, fboQuarterA, qw, qh, 0f, 1f, 1.15f);
            blurPass(texQuarterA, qw, qh, fboQuarterB, qw, qh, 1f, 0f, 1.15f);
            blurPass(texQuarterB, qw, qh, fboQuarterA, qw, qh, 0f, 1f, 1.15f);

            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboHalfA);
            GlStateManager._viewport(0, 0, hw, hh);
            GlStateManager._disableBlend();
            GlStateManager._glUseProgram(progBloom);
            bindTexture(0, texHalfB);
            bindTexture(1, texQuarterA);
            GL20.glUniform1f(uBloomStrength, BLOOM_STRENGTH);
            GlStateManager._glBindVertexArray(emptyVao);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        } finally {
            state.pop();
            CinderScreenClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder renderer warm-up took %.2f ms (%dx%d)",
                    (System.nanoTime() - warmUpStart) / 1.0e6, width, height));
        }
    }

    private void init() throws IOException {
        String vsFull = readText("shaders/cinematic.vert");
        String vsParticles = readText("shaders/particles.vert");

        progCine = linkProgram(vsFull, readText("shaders/cinematic.frag"), "cinematic", null);
        uCineMojang = uniform(progCine, "uMojang");
        uCineCinder = uniform(progCine, "uCinder");
        uCineNoise = uniform(progCine, "uNoise");
        uCineRes = uniform(progCine, "uRes");
        uCineTime = uniform(progCine, "uTime");
        uCineLogoRect = uniform(progCine, "uLogoRect");
        uCineCinderRect = uniform(progCine, "uCinderRect");
        uCineMode = uniform(progCine, "uMode");
        GlStateManager._glUseProgram(progCine);
        GL20.glUniform1i(uCineMojang, 0);
        GL20.glUniform1i(uCineCinder, 1);
        GL20.glUniform1i(uCineNoise, 2);

        progParticles = linkProgram(vsParticles, readText("shaders/particles.frag"), "particles",
                new String[]{"aCorner", "aSeed", "aOrigin", "aVel", "aParams"});
        uPartRes = uniform(progParticles, "uRes");
        uPartTime = uniform(progParticles, "uTime");
        uPartTailFade = uniform(progParticles, "uTailFade");

        progBlur = linkProgram(vsFull, readText("shaders/blur.frag"), "blur", null);
        uBlurTex = uniform(progBlur, "uTex");
        uBlurTexel = uniform(progBlur, "uTexel");
        uBlurDir = uniform(progBlur, "uDir");
        uBlurSpread = uniform(progBlur, "uSpread");
        GlStateManager._glUseProgram(progBlur);
        GL20.glUniform1i(uBlurTex, 0);

        progBloom = linkProgram(vsFull, readText("shaders/bloom.frag"), "bloom", null);
        uBloomHalf = uniform(progBloom, "uHalf");
        uBloomQuarter = uniform(progBloom, "uQuarter");
        uBloomStrength = uniform(progBloom, "uStrength");
        GlStateManager._glUseProgram(progBloom);
        GL20.glUniform1i(uBloomHalf, 0);
        GL20.glUniform1i(uBloomQuarter, 1);

        GlStateManager._glUseProgram(0);

        texMojang = uploadTexture("textures/gui/cinder/mojang_sdf.png", false);
        texCinder = uploadTexture("textures/gui/cinder/cinder_sdf.png", false);
        texNoise = uploadTexture("textures/gui/cinder/noise.png", true);

        emptyVao = GlStateManager._glGenVertexArrays();
        buildParticles();
    }

    private String readText(String path) throws IOException {
        try (InputStream in = CinderSounds.openAsset(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private int uploadTexture(String path, boolean repeat) throws IOException {
        NativeImage image;
        try (InputStream in = CinderSounds.openAsset(path)) {
            image = NativeImage.read(in);
        }
        if (image == null) {
            throw new IOException("Could not decode " + path);
        }
        try {
            if (image.getFormat() != NativeImage.Format.RGBA) {
                throw new IOException(path + " must be an RGBA PNG, got " + image.getFormat());
            }
            int w = image.getWidth();
            int h = image.getHeight();
            int tex = GlStateManager._genTexture();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(tex);
            int wrap = repeat ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE;
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA,
                    GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            // Uploads the decoded pixels (a fresh PNG encode would be wrong here;
            // NativeImage.upload writes the raw native pixel buffer).
            image.upload(0, 0, 0, false);
            return tex;
        } finally {
            image.close();
        }
    }

    private static int compileShader(int type, String source, String label) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(shader, 8192);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException("Cinder shader compile error (" + label + "): " + log);
        }
        return shader;
    }

    private static int linkProgram(String vsSource, String fsSource, String label, String[] attributes) {
        int vs = compileShader(GL20.GL_VERTEX_SHADER, vsSource, label + ".vert");
        int fs;
        try {
            fs = compileShader(GL20.GL_FRAGMENT_SHADER, fsSource, label + ".frag");
        } catch (Throwable t) {
            GL20.glDeleteShader(vs);
            throw t;
        }
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vs);
        GL20.glAttachShader(program, fs);
        if (attributes != null) {
            for (int i = 0; i < attributes.length; i++) {
                GL20.glBindAttribLocation(program, i, attributes[i]);
            }
        }
        GL20.glLinkProgram(program);
        GL20.glDeleteShader(vs);
        GL20.glDeleteShader(fs);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
            String log = GL20.glGetProgramInfoLog(program, 8192);
            GL20.glDeleteProgram(program);
            throw new IllegalStateException("Cinder shader link error (" + label + "): " + log);
        }
        return program;
    }

    private static int uniform(int program, String name) {
        int loc = GlStateManager._glGetUniformLocation(program, name);
        if (loc < 0) {
            throw new IllegalStateException("Missing uniform " + name);
        }
        return loc;
    }

    // -------------------------------------------------------------- particles

    private static float range(Random r, float lo, float hi) {
        return lo + (hi - lo) * r.nextFloat();
    }

    private static float gauss(Random r, float mean, float std) {
        return mean + (float) (r.nextGaussian() * std);
    }

    private static float clamp01(float x) {
        return x < 0.0f ? 0.0f : (x > 1.0f ? 1.0f : x);
    }

    /** 0 = ember, 1 = spark, 2 = ash. */
    private static float pickKind(Random r, float pEmber, float pSpark) {
        float v = r.nextFloat();
        return v < pEmber ? 0.0f : (v < pEmber + pSpark ? 1.0f : 2.0f);
    }

    private static int addParticle(float[] data, int particles, Random r, int maxParticles,
                                   float spawn, float life, float size, float kind,
                                   float u, float v, float vx, float vy) {
        if (particles >= maxParticles) {
            return particles;
        }
        float s0 = r.nextFloat();
        float s1 = r.nextFloat();
        float s2 = r.nextFloat();
        float s3 = r.nextFloat();
        int base = particles * 6 * 14;
        for (int c = 0; c < 6; c++) {
            int o = base + c * 14;
            data[o] = CORNERS[c][0];
            data[o + 1] = CORNERS[c][1];
            data[o + 2] = s0;
            data[o + 3] = s1;
            data[o + 4] = s2;
            data[o + 5] = s3;
            data[o + 6] = u;
            data[o + 7] = v;
            data[o + 8] = vx;
            data[o + 9] = vy;
            data[o + 10] = spawn;
            data[o + 11] = life;
            data[o + 12] = size;
            data[o + 13] = kind;
        }
        return particles + 1;
    }

    /**
     * Builds the static particle geometry (identical recipe to tools/preview.py):
     * four waves tied to the logo burn, the CINDER hold, the full-burn front and
     * the settling ember tail.
     */
    private void buildParticles() {
        final int maxParticles = 700;
        float[] data = new float[maxParticles * 6 * 14];
        int count = 0;
        Random r = new Random(0xC1D3E2L);
        float aspect = 16.0f / 9.0f;
        float logoHwU = Math.min(0.75f, 1.0f / aspect) * 0.5f;
        float cHwU = Math.min(0.33f, 0.60f / aspect);

        // wave A: logo burn
        for (int i = 0; i < 190; i++) {
            float kind = pickKind(r, 0.62f, 0.16f);
            float u = 0.5f + (r.nextFloat() - 0.5f) * (2f * logoHwU) * 1.08f;
            float v = 0.5f + (r.nextFloat() - 0.5f) * 0.30f;
            float xfrac = (u - (0.5f - logoHwU)) / (2f * logoHwU);
            float spawn = CinderCinematic.T_LOGO_START + 1.66f * clamp01(0.05f + 0.90f * xfrac + gauss(r, 0f, 0.07f));
            if (kind == 0f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.8f, 2.0f), range(r, 4.0f, 8.5f), kind, u, v, range(r, -0.06f, 0.06f), -range(r, 0.06f, 0.22f));
            } else if (kind == 1f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.40f, 0.85f), range(r, 2.4f, 4.0f), kind, u, v, range(r, -0.24f, 0.24f), -range(r, 0.16f, 0.46f));
            } else {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 1.8f, 3.2f), range(r, 5.0f, 11.0f), kind, u, v, range(r, -0.034f, 0.034f), -range(r, 0.0f, 0.06f));
            }
        }
        // wave B: hold sparkle over CINDER
        for (int i = 0; i < 36; i++) {
            float kind = pickKind(r, 0.74f, 0.06f);
            float u = 0.5f + (r.nextFloat() - 0.5f) * 2f * cHwU * 0.92f;
            float v = 0.5f + (r.nextFloat() - 0.5f) * 0.26f;
            float spawn = range(r, 2.60f, 3.06f);
            if (kind == 0f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.7f, 1.5f), range(r, 3.0f, 6.0f), kind, u, v, range(r, -0.04f, 0.04f), -range(r, 0.05f, 0.16f));
            } else if (kind == 1f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.35f, 0.7f), range(r, 2.0f, 3.2f), kind, u, v, range(r, -0.18f, 0.18f), -range(r, 0.12f, 0.32f));
            } else {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 1.6f, 2.6f), range(r, 4.0f, 8.0f), kind, u, v, range(r, -0.028f, 0.028f), -range(r, 0.0f, 0.04f));
            }
        }
        // wave C: full-screen burn, emitted as the front passes each origin
        for (int i = 0; i < 320; i++) {
            float kind = pickKind(r, 0.60f, 0.20f);
            float u = r.nextFloat();
            float v = r.nextFloat();
            float spawn = CinderCinematic.T_FULL_START + 1.52f * (1.0f - v) + gauss(r, 0f, 0.07f);
            spawn = Math.min(4.60f, Math.max(3.08f, spawn));
            if (kind == 0f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.9f, 2.1f), range(r, 4.0f, 9.0f), kind, u, v, range(r, -0.06f, 0.06f), -range(r, 0.08f, 0.26f));
            } else if (kind == 1f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.40f, 0.90f), range(r, 2.4f, 4.2f), kind, u, v, range(r, -0.30f, 0.30f), -range(r, 0.16f, 0.50f));
            } else {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 2.2f, 3.6f), range(r, 4.5f, 9.0f), kind, u, v, range(r, -0.04f, 0.04f), -range(r, 0.0f, 0.05f));
            }
        }
        // wave D: settle tail
        for (int i = 0; i < 80; i++) {
            float kind = pickKind(r, 0.66f, 0.06f);
            float u = r.nextFloat();
            float v = range(r, 0.10f, 0.98f);
            float spawn = range(r, 4.50f, 5.05f);
            if (kind == 0f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.5f, 1.1f), range(r, 3.5f, 7.0f), kind, u, v, range(r, -0.04f, 0.04f), -range(r, 0.10f, 0.26f));
            } else if (kind == 1f) {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 0.30f, 0.60f), range(r, 2.0f, 3.0f), kind, u, v, range(r, -0.20f, 0.20f), -range(r, 0.14f, 0.36f));
            } else {
                count = addParticle(data, count, r, maxParticles, spawn, range(r, 1.4f, 2.6f), range(r, 4.0f, 8.0f), kind, u, v, range(r, -0.03f, 0.03f), -range(r, 0.0f, 0.04f));
            }
        }

        particleVertices = count * 6;
        ByteBuffer bytes = ByteBuffer.allocateDirect(count * 6 * 14 * 4).order(ByteOrder.nativeOrder());
        bytes.asFloatBuffer().put(data, 0, count * 6 * 14);
        bytes.position(0);

        particleVao = GlStateManager._glGenVertexArrays();
        particleVbo = GlStateManager._glGenBuffers();
        GlStateManager._glBindVertexArray(particleVao);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, particleVbo);
        GlStateManager._glBufferData(GL15.GL_ARRAY_BUFFER, bytes, GL15.GL_STATIC_DRAW);
        int stride = 14 * 4;
        attrib(0, 2, stride, 0L);   // aCorner
        attrib(1, 4, stride, 8L);   // aSeed
        attrib(2, 2, stride, 24L);  // aOrigin
        attrib(3, 2, stride, 32L);  // aVel
        attrib(4, 4, stride, 40L);  // aParams
        GlStateManager._glBindVertexArray(0);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
    }

    private static void attrib(int index, int size, int stride, long offset) {
        GlStateManager._enableVertexAttribArray(index);
        GlStateManager._vertexAttribPointer(index, size, GL11.GL_FLOAT, false, stride, offset);
    }

    // ---------------------------------------------------------- render targets

    private void ensureTargets(int hw, int hh, int qw, int qh) {
        if (hw == targetHalfW && hh == targetHalfH && qw == targetQuarterW && qh == targetQuarterH) {
            return;
        }
        deleteTargets();
        int[] half = createTarget(hw, hh);
        int[] half2 = createTarget(hw, hh);
        int[] quarter = createTarget(qw, qh);
        int[] quarter2 = createTarget(qw, qh);
        fboHalfA = half[0];
        texHalfA = half[1];
        fboHalfB = half2[0];
        texHalfB = half2[1];
        fboQuarterA = quarter[0];
        texQuarterA = quarter[1];
        fboQuarterB = quarter2[0];
        texQuarterB = quarter2[1];
        targetHalfW = hw;
        targetHalfH = hh;
        targetQuarterW = qw;
        targetQuarterH = qh;
    }

    private static int[] createTarget(int w, int h) {
        int tex = GlStateManager._genTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(tex);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        int fbo = GlStateManager.glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
        int status = GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            GlStateManager._glDeleteFramebuffers(fbo);
            GlStateManager._deleteTexture(tex);
            throw new IllegalStateException("Cinder bloom framebuffer incomplete: 0x" + Integer.toHexString(status));
        }
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        return new int[]{fbo, tex};
    }

    private void deleteTargets() {
        if (fboHalfA != 0) {
            GlStateManager._glDeleteFramebuffers(fboHalfA);
            GlStateManager._glDeleteFramebuffers(fboHalfB);
            GlStateManager._glDeleteFramebuffers(fboQuarterA);
            GlStateManager._glDeleteFramebuffers(fboQuarterB);
            GlStateManager._deleteTexture(texHalfA);
            GlStateManager._deleteTexture(texHalfB);
            GlStateManager._deleteTexture(texQuarterA);
            GlStateManager._deleteTexture(texQuarterB);
            fboHalfA = fboHalfB = fboQuarterA = fboQuarterB = 0;
            texHalfA = texHalfB = texQuarterA = texQuarterB = 0;
        }
        targetHalfW = targetHalfH = targetQuarterW = targetQuarterH = -1;
    }

    /** Best-effort cleanup after a failed init; never throws. */
    private void release() {
        try {
            deleteTargets();
            if (progCine != 0) GlStateManager.glDeleteProgram(progCine);
            if (progParticles != 0) GlStateManager.glDeleteProgram(progParticles);
            if (progBlur != 0) GlStateManager.glDeleteProgram(progBlur);
            if (progBloom != 0) GlStateManager.glDeleteProgram(progBloom);
            if (texMojang != 0) GlStateManager._deleteTexture(texMojang);
            if (texCinder != 0) GlStateManager._deleteTexture(texCinder);
            if (texNoise != 0) GlStateManager._deleteTexture(texNoise);
            if (particleVbo != 0) GlStateManager._glDeleteBuffers(particleVbo);
            if (particleVao != 0) GlStateManager._glDeleteVertexArrays(particleVao);
            if (emptyVao != 0) GlStateManager._glDeleteVertexArrays(emptyVao);
        } catch (Throwable ignored) {
            // already in an error path
        }
        progCine = progParticles = progBlur = progBloom = 0;
        texMojang = texCinder = texNoise = 0;
        particleVbo = particleVao = emptyVao = 0;
    }

    // --------------------------------------------------------------- drawing

    private record GpuTimer(int query, int frame) {}

    private void pollGpuTimers() {
        if (pendingGpuTimers.isEmpty()) {
            return;
        }
        Iterator<GpuTimer> timers = pendingGpuTimers.iterator();
        while (timers.hasNext()) {
            GpuTimer timer = timers.next();
            if (GL15.glGetQueryObjecti(timer.query(), GL15.GL_QUERY_RESULT_AVAILABLE) == 0) {
                continue;
            }
            long nanos = ARBTimerQuery.glGetQueryObjectui64(timer.query(), GL15.GL_QUERY_RESULT);
            CinderScreenClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder GPU frame %d: %.2f ms", timer.frame(), nanos / 1.0e6));
            GL15.glDeleteQueries(timer.query());
            timers.remove();
        }
    }

    public void renderOverlayFrame(DrawContext ctx, Screen screen, int mouseX, int mouseY, float delta, float time) {
        pollGpuTimers();
        long frameStart = System.nanoTime();
        int diagnosticFrame = diagnosticFrames;
        boolean diagnose = false;
        ensureInitialized();
        Framebuffer main = client.getFramebuffer();
        int w = main.textureWidth;
        int h = main.textureHeight;
        boolean drawMenu = time >= CinderCinematic.T_FULL_START;
        boolean tailFrame = time >= CinderCinematic.T_FULL_END;
        long menuNanos = 0L;
        if (drawMenu && screen != null) {
            long menuStart = System.nanoTime();
            // Render the live title screen into the main frame buffer first so
            // the burning splash can reveal it in place. The frame buffer is
            // cleared to black underneath so nothing from the previous splash
            // frame can bleed through the panorama.
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.fbo);
            GlStateManager._disableScissorTest();
            GlStateManager._colorMask(true, true, true, true);
            GlStateManager._clearColor(0f, 0f, 0f, 1f);
            GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT, false);
            screen.renderWithTooltip(ctx, mouseX, mouseY, delta);
            ctx.draw();
            menuNanos = System.nanoTime() - menuStart;
            if (CinderCapture.isEnabled()) {
                CinderCapture.afterMenuFrame(client, time);
            }
        }
        int gpuQuery = diagnose && GL.getCapabilities().GL_ARB_timer_query ? GL15.glGenQueries() : 0;
        if (gpuQuery != 0) {
            GL15.glBeginQuery(ARBTimerQuery.GL_TIME_ELAPSED, gpuQuery);
        }
        GlState state = GlState.push();
        try {
            beginMainPass(main, w, h);
            boolean fxActive = time >= CinderCinematic.T_LOGO_START;
            if (fxActive) {
                composite(time, w, h, !tailFrame, !tailFrame, CinderCinematic.tailFade(), main.fbo, diagnose);
            } else {
                // Plain red-to-black fade: one full-screen shader pass only.
                GlStateManager._enableBlend();
                GlStateManager._blendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
                float lhh = Math.min(0.75f * w, h) * 0.125f;
                drawCine(time, w, h, 4f * lhh, lhh, cinderHalfW(w, h), cinderHalfH(w, h), 0f);
                if (diagnose) {
                    CinderScreenClient.LOGGER.info(String.format(Locale.ROOT,
                            "Cinder frame passes: red-fade only, %.2f ms", (System.nanoTime() - frameStart) / 1.0e6));
                }
            }
            if (CinderCapture.isEnabled()) {
                CinderCapture.afterOverlayFrame(client, time);
            }
        } finally {
            state.pop();
            if (gpuQuery != 0) {
                GL15.glEndQuery(ARBTimerQuery.GL_TIME_ELAPSED);
                pendingGpuTimers.addLast(new GpuTimer(gpuQuery, diagnosticFrame + 1));
            }
            if (diagnose) {
                diagnosticFrames++;
                CinderScreenClient.LOGGER.info(String.format(Locale.ROOT,
                        "Cinder frame %d at t=%.3fs: total %.2f ms",
                        diagnosticFrame + 1, time, (System.nanoTime() - frameStart) / 1.0e6));
            }
            if (drawMenu && time < CinderCinematic.T_FULL_START + 0.2f) {
                CinderScreenClient.LOGGER.info(String.format(Locale.ROOT,
                        "Cinder reveal frame t=%.3fs: menu %.1f ms, overlay total %.1f ms",
                        time, menuNanos / 1.0e6, (System.nanoTime() - frameStart) / 1.0e6));
            }
        }
    }

    /** Ember tail drawn after the overlay is gone (from GameRenderer's tail hook). */
    public void renderTailFrame(float time) {
        if (!initialized) {
            return;
        }
        Framebuffer main = client.getFramebuffer();
        int w = main.textureWidth;
        int h = main.textureHeight;
        GlState state = GlState.push();
        try {
            beginMainPass(main, w, h);
            composite(time, w, h, false, false, CinderCinematic.tailFade(), main.fbo, false);
            if (CinderCapture.isEnabled()) {
                CinderCapture.afterTailFrame(client, time);
            }
        } finally {
            state.pop();
        }
    }

    private static void beginMainPass(Framebuffer main, int w, int h) {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.fbo);
        GlStateManager._viewport(0, 0, w, h);
        GlStateManager._disableDepthTest();
        GlStateManager._disableCull();
        GlStateManager._disableScissorTest();
        GlStateManager._colorMask(true, true, true, true);
    }

    private void composite(float time, int w, int h, boolean drawBase, boolean drawEmission, float tailFade,
                           int mainFbo, boolean diagnose) {
        long stageStart = System.nanoTime();
        long targetNanos;
        long emissionNanos;
        long blurNanos;
        int hw = Math.max(1, w / 2);
        int hh = Math.max(1, h / 2);
        int qw = Math.max(1, w / 4);
        int qh = Math.max(1, h / 4);
        ensureTargets(hw, hh, qw, qh);
        targetNanos = System.nanoTime() - stageStart;
        stageStart = System.nanoTime();

        // 1. half-resolution emission source + additive particles (bloom input)
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboHalfA);
        GlStateManager._viewport(0, 0, hw, hh);
        GlStateManager._disableBlend();
        GlStateManager._clearColor(0f, 0f, 0f, 0f);
        GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT, false);
        if (drawEmission) {
            float lhh = Math.min(0.75f * hw, hh) * 0.125f;
            drawCine(time, hw, hh, 4f * lhh, lhh, cinderHalfW(hw, hh), cinderHalfH(hw, hh), 1f);
        }
        GlStateManager._enableBlend();
        GlStateManager._blendFunc(GL11.GL_ONE, GL11.GL_ONE);
        drawParticles(time, tailFade, hw, hh);
        emissionNanos = System.nanoTime() - stageStart;
        stageStart = System.nanoTime();

        // 2. separable Gaussian blur chain: half -> half -> quarter -> quarter -> quarter
        for (int unit = 0; unit < TEX_UNITS; unit++) {
            bindTexture(unit, texNoise);
        }
        blurPass(texHalfA, hw, hh, fboHalfB, hw, hh, 1f, 0f, 1.0f);
        blurPass(texHalfB, hw, hh, fboQuarterA, qw, qh, 0f, 1f, 1.15f);
        blurPass(texQuarterA, qw, qh, fboQuarterB, qw, qh, 1f, 0f, 1.15f);
        blurPass(texQuarterB, qw, qh, fboQuarterA, qw, qh, 0f, 1f, 1.15f);
        blurNanos = System.nanoTime() - stageStart;
        stageStart = System.nanoTime();

        // 3. main frame buffer: premultiplied scene layer over the live menu
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, mainFbo);
        GlStateManager._viewport(0, 0, w, h);
        if (drawBase) {
            GlStateManager._enableBlend();
            GlStateManager._blendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            float lhh = Math.min(0.75f * w, h) * 0.125f;
            drawCine(time, w, h, 4f * lhh, lhh, cinderHalfW(w, h), cinderHalfH(w, h), 0f);
        }

        // 4. additive particles at full resolution
        GlStateManager._enableBlend();
        GlStateManager._blendFunc(GL11.GL_ONE, GL11.GL_ONE);
        drawParticles(time, tailFade, w, h);

        // 5. additive bloom composite
        GlStateManager._glUseProgram(progBloom);
        bindTexture(0, texHalfB);
        bindTexture(1, texQuarterA);
        GL20.glUniform1f(uBloomStrength, BLOOM_STRENGTH);
        GlStateManager._glBindVertexArray(emptyVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        if (diagnose) {
            CinderScreenClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder frame passes: targets %.2f ms, emission %.2f ms, blur %.2f ms, composite %.2f ms",
                    targetNanos / 1.0e6, emissionNanos / 1.0e6, blurNanos / 1.0e6,
                    (System.nanoTime() - stageStart) / 1.0e6));
        }
    }

    private static float cinderHalfW(int w, int h) {
        return Math.min(0.33f * w, 0.60f * h);
    }

    private static float cinderHalfH(int w, int h) {
        return cinderHalfW(w, h) * 0.25f;
    }

    private void drawCine(float time, int w, int h, float logoHalfW, float logoHalfH, float cinderHalfW, float cinderHalfH, float mode) {
        GlStateManager._glUseProgram(progCine);
        bindTexture(0, texMojang);
        bindTexture(1, texCinder);
        bindTexture(2, texNoise);
        GL20.glUniform2f(uCineRes, (float) w, (float) h);
        GL20.glUniform1f(uCineTime, time);
        GL20.glUniform4f(uCineLogoRect, logoHalfW, logoHalfH, 0f, 0f);
        GL20.glUniform4f(uCineCinderRect, cinderHalfW, cinderHalfH, 0f, 0f);
        GL20.glUniform1f(uCineMode, mode);
        GlStateManager._glBindVertexArray(emptyVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
    }

    private void drawParticles(float time, float tailFade, int w, int h) {
        GlStateManager._glUseProgram(progParticles);
        GL20.glUniform2f(uPartRes, (float) w, (float) h);
        GL20.glUniform1f(uPartTime, time);
        GL20.glUniform1f(uPartTailFade, tailFade);
        GlStateManager._glBindVertexArray(particleVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, particleVertices);
    }

    private void blurPass(int srcTex, int srcW, int srcH, int dstFbo, int dstW, int dstH,
                          float dirX, float dirY, float spread) {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, dstFbo);
        GlStateManager._viewport(0, 0, dstW, dstH);
        GlStateManager._disableBlend();
        GlStateManager._glUseProgram(progBlur);
        bindTexture(0, srcTex);
        GL20.glUniform2f(uBlurTexel, 1.0f / srcW, 1.0f / srcH);
        GL20.glUniform2f(uBlurDir, dirX, dirY);
        GL20.glUniform1f(uBlurSpread, spread);
        GlStateManager._glBindVertexArray(emptyVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
    }

    private static void bindTexture(int unit, int texture) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
        GlStateManager._bindTexture(texture);
    }

    // ----------------------------------------------------------- GL state guard

    /**
     * Saves and restores every piece of GL state the cinematic touches, going
     * through GlStateManager so Minecraft's own state caches stay in sync.
     */
    private static final class GlState {
        int program;
        int vao;
        int arrayBuffer;
        int fbo;
        int activeTexture;
        int[] viewport = new int[4];
        int[] textures = new int[TEX_UNITS];
        boolean blend;
        boolean depth;
        boolean cull;
        boolean scissor;
        int blendSrcRgb;
        int blendDstRgb;
        int blendSrcAlpha;
        int blendDstAlpha;
        boolean[] colorMask = new boolean[4];
        float[] clearColor = new float[4];

        static GlState push() {
            GlState s = new GlState();
            s.program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            s.vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            s.arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            s.fbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            s.activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, s.viewport);
            s.blend = GL11.glIsEnabled(GL11.GL_BLEND);
            s.depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            s.cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            s.scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            s.blendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            s.blendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            s.blendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            s.blendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            ByteBuffer mask = ByteBuffer.allocateDirect(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            for (int i = 0; i < 4; i++) {
                s.colorMask[i] = mask.get(i) != 0;
            }
            GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, s.clearColor);
            for (int i = 0; i < TEX_UNITS; i++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + i);
                s.textures[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            }
            GlStateManager._activeTexture(s.activeTexture);
            return s;
        }

        void pop() {
            GlStateManager._glUseProgram(program);
            // Repair vanilla's cached program id (0 is not a ShaderProgram).
            ShaderProgramAccessor.cinder$setActiveProgramGlRef(program == 0 ? -1 : program);
            // Always restore the blend factors, even when blending was off:
            // vanilla re-enables blending later without setting factors again
            // (e.g. the title screen panorama expects the default alpha blend).
            GlStateManager._blendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
            if (blend) {
                GlStateManager._enableBlend();
            } else {
                GlStateManager._disableBlend();
            }
            if (depth) {
                GlStateManager._enableDepthTest();
            } else {
                GlStateManager._disableDepthTest();
            }
            if (cull) {
                GlStateManager._enableCull();
            } else {
                GlStateManager._disableCull();
            }
            if (scissor) {
                GlStateManager._enableScissorTest();
            } else {
                GlStateManager._disableScissorTest();
            }
            GlStateManager._colorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
            GlStateManager._clearColor(clearColor[0], clearColor[1], clearColor[2], clearColor[3]);
            GlStateManager._viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            for (int i = 0; i < TEX_UNITS; i++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + i);
                GlStateManager._bindTexture(textures[i]);
            }
            GlStateManager._activeTexture(activeTexture);
            GlStateManager._glBindVertexArray(vao);
            // Raw VAO binds bypass vanilla's VertexBuffer bind cache; make sure
            // the next vanilla draw re-binds its own VAO instead of trusting it.
            net.minecraft.client.render.BufferRenderer.resetCurrentVertexBuffer();
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        }
    }
}
