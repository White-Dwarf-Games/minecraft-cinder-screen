"""Offscreen preview of the exact Cinder GLSL shaders using moderngl.

Usage: python tools/preview.py 0.0 0.55 0.85 1.3 1.7 2.55 2.9 3.4 4.0 4.3 4.65 5.0
Frames land in tools/preview/frame_<time>.png (1280x720).
"""
import sys
from pathlib import Path

import moderngl
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SHADERS = ROOT / "src/main/resources/assets/cinder_screen/shaders"
TEXDIR = ROOT / "src/main/resources/assets/cinder_screen/textures/gui/cinder"
OUT = ROOT / "tools/preview"
OUT.mkdir(exist_ok=True)

W, H = 1280, 720
VIEW_H = 1080.0  # reference height for particle sizes

# timeline mirror of the Java side
T_LOGO_START, T_LOGO_END, T_FULL_START, T_FULL_END, T_TAIL_END = 0.85, 2.55, 3.10, 4.65, 5.50
LOGO_PARTICLES, HOLD_PARTICLES, BURN_PARTICLES, TAIL_PARTICLES = 190, 36, 320, 80


def load_tex(ctx, name, repeat=False):
    im = Image.open(TEXDIR / name).convert("RGBA")
    tex = ctx.texture(im.size, 4, im.tobytes())
    tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
    tex.repeat_x = repeat
    tex.repeat_y = repeat
    return tex


def make_menu_bg(w, h):
    """A stand-in for the live title screen (panorama-ish gradient + buttons)."""
    rng = np.random.default_rng(7)
    y = np.broadcast_to(np.linspace(0, 1, h)[:, None], (h, w))
    x = np.broadcast_to(np.linspace(0, 1, w)[None, :], (h, w))
    sky = np.stack([0.36 + 0.30 * (1 - y) + 0.05 * np.sin(x * 5), 0.48 + 0.22 * (1 - y), 0.62 + 0.16 * (1 - y)], -1)
    hills = np.zeros((h, w))
    for k in range(3):
        ridge = 0.62 + 0.07 * k + 0.05 * np.sin(x * (4 + 2 * k) + k * 1.7) + 0.02 * np.sin(x * 19 + k)
        hills += (y > ridge) * 1.0
    cover = np.clip(hills, 0, 1)[..., None]
    img = sky * (1 - 0.35 * cover) + np.array([0.12, 0.20, 0.14]) * 0.35 * cover
    noise = rng.normal(0, 0.015, (h, w, 1))
    img = np.clip(img + noise, 0, 1)
    pil = Image.fromarray((img * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(3))
    d = ImageDraw.Draw(pil)
    # faux title + buttons
    for i, (cw, bh) in enumerate([(420, 56), (420, 56), (420, 56), (420, 56), (204, 56), (204, 56)]):
        bx = w // 2 - cw // 2 if i < 4 else (w // 2 - 214 if i == 4 else w // 2 + 10)
        by = int(h * 0.58) + (i // 2) * 64 if i < 4 else int(h * 0.58) + 128
        d.rectangle([bx, by, bx + cw, by + bh - 6], fill=(40, 40, 44), outline=(150, 150, 150), width=2)
    d.rectangle([w // 2 - 260, int(h * 0.16), w // 2 + 260, int(h * 0.16) + 96], fill=(175, 175, 175))
    return pil


def gen_particles():
    rng = np.random.default_rng(0xC1D3E2)
    parts = []  # (spawn, life, size, kind, u, v, vx, vy, seed(4))

    def add(spawn, life, size, kind, u, v, vx, vy):
        parts.append((spawn, life, size, kind, u, v, vx, vy, rng.random(4)))

    aspect = W / H
    logo_hw_u = min(0.75, 1.0 / aspect) * 0.5
    c_hw_u = min(0.33, 0.60 / aspect)

    def kind_pick(p_ember, p_spark):
        r = rng.random()
        return 0.0 if r < p_ember else (1.0 if r < p_ember + p_spark else 2.0)

    # wave A: logo burn
    for _ in range(LOGO_PARTICLES):
        kind = kind_pick(0.62, 0.16)
        u = 0.5 + (rng.random() - 0.5) * (2 * logo_hw_u) * 1.08
        v = 0.5 + (rng.random() - 0.5) * 0.30
        xfrac = (u - (0.5 - logo_hw_u)) / (2 * logo_hw_u)
        spawn = T_LOGO_START + 1.66 * min(1.0, max(0.0, 0.05 + 0.90 * xfrac + rng.normal(0, 0.07)))
        if kind == 0:
            add(spawn, rng.uniform(0.8, 2.0), rng.uniform(4.0, 8.5), 0.0, u, v, rng.uniform(-0.06, 0.06), -rng.uniform(0.06, 0.22))
        elif kind == 1:
            add(spawn, rng.uniform(0.40, 0.85), rng.uniform(2.4, 4.0), 1.0, u, v, rng.uniform(-0.24, 0.24), -rng.uniform(0.16, 0.46))
        else:
            add(spawn, rng.uniform(1.8, 3.2), rng.uniform(5.0, 11.0), 2.0, u, v, rng.uniform(-0.034, 0.034), -rng.uniform(0.0, 0.06))
    # wave B: hold sparkle over CINDER
    for _ in range(HOLD_PARTICLES):
        kind = kind_pick(0.74, 0.06)
        u = 0.5 + (rng.random() - 0.5) * 2 * c_hw_u * 0.92
        v = 0.5 + (rng.random() - 0.5) * 0.26
        spawn = rng.uniform(2.60, 3.06)
        if kind == 0:
            add(spawn, rng.uniform(0.7, 1.5), rng.uniform(3.0, 6.0), 0.0, u, v, rng.uniform(-0.04, 0.04), -rng.uniform(0.05, 0.16))
        elif kind == 1:
            add(spawn, rng.uniform(0.35, 0.7), rng.uniform(2.0, 3.2), 1.0, u, v, rng.uniform(-0.18, 0.18), -rng.uniform(0.12, 0.32))
        else:
            add(spawn, rng.uniform(1.6, 2.6), rng.uniform(4.0, 8.0), 2.0, u, v, rng.uniform(-0.028, 0.028), -rng.uniform(0.0, 0.04))
    # wave C: full-screen burn, emitted as the front passes each origin
    for _ in range(BURN_PARTICLES):
        kind = kind_pick(0.60, 0.20)
        u, v = rng.random(), rng.random()
        spawn = T_FULL_START + 1.52 * (1.0 - v) + rng.normal(0, 0.07)
        spawn = min(4.60, max(3.08, spawn))
        if kind == 0:
            add(spawn, rng.uniform(0.9, 2.1), rng.uniform(4.0, 9.0), 0.0, u, v, rng.uniform(-0.06, 0.06), -rng.uniform(0.08, 0.26))
        elif kind == 1:
            add(spawn, rng.uniform(0.40, 0.90), rng.uniform(2.4, 4.2), 1.0, u, v, rng.uniform(-0.30, 0.30), -rng.uniform(0.16, 0.50))
        else:
            add(spawn, rng.uniform(2.2, 3.6), rng.uniform(4.5, 9.0), 2.0, u, v, rng.uniform(-0.04, 0.04), -rng.uniform(0.0, 0.05))
    # wave D: settle tail
    for _ in range(TAIL_PARTICLES):
        kind = kind_pick(0.66, 0.06)
        u, v = rng.random(), rng.uniform(0.10, 0.98)
        spawn = rng.uniform(4.50, 5.05)
        if kind == 0:
            add(spawn, rng.uniform(0.5, 1.1), rng.uniform(3.5, 7.0), 0.0, u, v, rng.uniform(-0.04, 0.04), -rng.uniform(0.10, 0.26))
        elif kind == 1:
            add(spawn, rng.uniform(0.30, 0.60), rng.uniform(2.0, 3.0), 1.0, u, v, rng.uniform(-0.20, 0.20), -rng.uniform(0.14, 0.36))
        else:
            add(spawn, rng.uniform(1.4, 2.6), rng.uniform(4.0, 8.0), 2.0, u, v, rng.uniform(-0.03, 0.03), -rng.uniform(0.0, 0.04))

    corners = [(-1, -1), (1, -1), (1, 1), (-1, -1), (1, 1), (-1, 1)]
    data = np.zeros((len(parts) * 6, 14), dtype="f4")
    i = 0
    for spawn, life, size, kind, u, v, vx, vy, seed in parts:
        for cx, cy in corners:
            data[i] = [cx, cy, seed[0], seed[1], seed[2], seed[3], u, v, vx, vy, spawn, life, size, kind]
            i += 1
    return data, len(parts)


class Preview:
    def __init__(self):
        self.ctx = moderngl.create_standalone_context()
        ctx = self.ctx
        vs_full = (SHADERS / "cinematic.vert").read_text()

        def prog(vs, fs):
            return ctx.program(vertex_shader=vs, fragment_shader=(SHADERS / fs).read_text())

        self.p_cine = prog(vs_full, "cinematic.frag")
        self.p_part = prog((SHADERS / "particles.vert").read_text(), "particles.frag")
        self.p_blur = prog(vs_full, "blur.frag")
        self.p_bloom = prog(vs_full, "bloom.frag")
        self.empty_vao = {id(p): ctx.vertex_array(p, []) for p in (self.p_cine, self.p_blur, self.p_bloom)}

        self.t_mojang = load_tex(ctx, "mojang_sdf.png")
        self.t_cinder = load_tex(ctx, "cinder_sdf.png")
        self.t_noise = load_tex(ctx, "noise.png", repeat=True)

        data, self.n_parts = gen_particles()
        self.part_buffer = ctx.buffer(data.tobytes())
        fmt = "2f 4f 2f 2f 4f"
        names = ["aCorner", "aSeed", "aOrigin", "aVel", "aParams"]
        self.part_vao = ctx.vertex_array(self.p_part, [(self.part_buffer, fmt, *names)])

        self.fb_main = ctx.framebuffer(color_attachments=[ctx.texture((W, H), 4)])
        self.fb_menu = ctx.framebuffer(color_attachments=[ctx.texture((W, H), 4)])
        self.fb_half_a = self.make_fbo(W // 2, H // 2)
        self.fb_half_b = self.make_fbo(W // 2, H // 2)
        self.fb_q_a = self.make_fbo(W // 4, H // 4)
        self.fb_q_b = self.make_fbo(W // 4, H // 4)

        menu = make_menu_bg(W, H).transpose(Image.Transpose.FLIP_TOP_BOTTOM)
        self.menu_tex = ctx.texture((W, H), 4, menu.convert("RGBA").tobytes())
        self.menu_tex.filter = (moderngl.LINEAR, moderngl.LINEAR)
        # textured copy program used to paint the synthetic menu into the main FBO
        self.copy_prog = ctx.program(
            vertex_shader=vs_full,
            fragment_shader="#version 150\nuniform sampler2D uTex;\nin vec2 vUv;\nout vec4 fragColor;\nvoid main(){ fragColor = vec4(texture2D(uTex, vUv).rgb, 1.0); }",
        )
        self.copy_vao = ctx.vertex_array(self.copy_prog, [])
        self.copy_prog["uTex"] = 0

        self.p_cine["uMojang"] = 0
        self.p_cine["uCinder"] = 1
        self.p_cine["uNoise"] = 2

    def bind_cine_textures(self):
        self.t_mojang.use(0)
        self.t_cinder.use(1)
        self.t_noise.use(2)

    def make_fbo(self, w, h):
        self.ctx.viewport = (0, 0, w, h)
        return self.ctx.framebuffer(color_attachments=[self.ctx.texture((w, h), 4)])

    def fullscreen(self, prog, key, n=3):
        self.empty_vao[key].render(moderngl.TRIANGLES, vertices=n)

    def rects(self):
        w, h = W, H
        logo_hh = min(0.75 * w, h) * 0.125
        logo_hw = 4.0 * logo_hh
        c_hw = min(0.33 * w, 0.60 * h)
        c_hh = c_hw / 4.0
        return (logo_hw, logo_hh, 0.0, 0.0), (c_hw, c_hh, 0.0, 0.0)

    def blur(self, src, dst, direction, spread):
        dst.use()
        self.ctx.disable(moderngl.BLEND)
        src.color_attachments[0].use(0)
        p = self.p_blur
        p["uTex"] = 0
        p["uTexel"] = (1.0 / src.width, 1.0 / src.height)
        p["uDir"] = direction
        p["uSpread"] = spread
        self.fullscreen(p, id(p))

    def render(self, t, bloom_strength=0.9, use_particles=True, use_bloom=True, dump=None):
        ctx = self.ctx

        def save_fbo(fbo, name):
            if dump is None:
                return
            w, h = fbo.size
            raw = fbo.read(components=3)
            Image.frombytes("RGB", (w, h), raw).transpose(Image.Transpose.FLIP_TOP_BOTTOM).save(
                OUT / f"_dbg_{dump}_{name}.png")
        logo, cinder = self.rects()
        tail_fade = 1.0 - min(1.0, max(0.0, (t - 4.85) / (T_TAIL_END - 4.85)))
        base_on = t < T_FULL_END
        emission_on = t < T_FULL_END

        ctx.disable(moderngl.DEPTH_TEST)
        ctx.disable(moderngl.CULL_FACE)
        ctx.scissor = None

        # --- emission source (half res) ---
        self.fb_half_a.use()
        self.fb_half_a.clear(0, 0, 0, 0)
        ctx.disable(moderngl.BLEND)
        if emission_on:
            # Emission is evaluated at half resolution: pass half-res pixels and
            # half-res rect extents so the image is a true downscale of the base.
            self.bind_cine_textures()
            p = self.p_cine
            hw, hh = W // 2, H // 2
            sx, sy = hw / W, hh / H
            p["uRes"] = (float(hw), float(hh))
            p["uTime"] = t
            p["uLogoRect"] = (logo[0] * sx, logo[1] * sy, 0.0, 0.0)
            p["uCinderRect"] = (cinder[0] * sx, cinder[1] * sy, 0.0, 0.0)
            p["uMode"] = 1.0
            self.fullscreen(p, id(p))
        save_fbo(self.fb_half_a, "half_a_emission")
        ctx.enable(moderngl.BLEND)
        ctx.blend_func = (moderngl.ONE, moderngl.ONE)
        if use_particles:
            self.draw_particles(t, tail_fade)
        save_fbo(self.fb_half_a, "half_a_plus_particles")

        # --- blur chain ---
        # Park a non-target texture on units 0..3 so no blur target is ever
        # still bound from a previous pass (feedback hazard on Intel GL).
        for unit in range(4):
            self.t_noise.use(unit)
        self.blur(self.fb_half_a, self.fb_half_b, (1.0, 0.0), 1.0)
        self.blur(self.fb_half_b, self.fb_q_a, (0.0, 1.0), 1.15)
        self.blur(self.fb_q_a, self.fb_q_b, (1.0, 0.0), 1.15)
        self.blur(self.fb_q_b, self.fb_q_a, (0.0, 1.0), 1.15)
        save_fbo(self.fb_half_b, "half_b")
        save_fbo(self.fb_q_a, "q_a")

        # --- main ---
        self.fb_main.use()
        ctx.disable(moderngl.BLEND)
        self.fb_main.clear(0, 0, 0, 1)
        if t >= T_FULL_START:
            self.menu_tex.use(0)
            self.copy_vao.render(moderngl.TRIANGLES, vertices=3)
        if t < T_FULL_END:
            ctx.enable(moderngl.BLEND)
            ctx.blend_func = (moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA)
            self.bind_cine_textures()
            p = self.p_cine
            p["uRes"] = (float(W), float(H))
            p["uTime"] = t
            p["uLogoRect"] = logo
            p["uCinderRect"] = cinder
            p["uMode"] = 0.0
            self.fullscreen(p, id(p))

        save_fbo(self.fb_main, "main_base")
        # particles (additive, full res)
        ctx.enable(moderngl.BLEND)
        ctx.blend_func = (moderngl.ONE, moderngl.ONE)
        if use_particles:
            self.draw_particles(t, tail_fade)
        save_fbo(self.fb_main, "main_plus_particles")
        if not use_bloom:
            raw = self.fb_main.read(components=3)
            return Image.frombytes("RGB", (W, H), raw).transpose(Image.Transpose.FLIP_TOP_BOTTOM)

        # bloom composite
        ctx.enable(moderngl.BLEND)
        ctx.blend_func = (moderngl.ONE, moderngl.ONE)
        p = self.p_bloom
        self.fb_half_b.color_attachments[0].use(0)
        self.fb_q_a.color_attachments[0].use(1)
        p["uHalf"] = 0
        p["uQuarter"] = 1
        p["uStrength"] = bloom_strength
        self.fullscreen(p, id(p))

        raw = self.fb_main.read(components=3)
        im = Image.frombytes("RGB", (W, H), raw).transpose(Image.Transpose.FLIP_TOP_BOTTOM)
        return im

    def draw_particles(self, t, tail_fade):
        p = self.p_part
        p["uRes"] = (float(W), float(H))
        p["uTime"] = t
        p["uTailFade"] = tail_fade
        self.part_vao.render(moderngl.TRIANGLES, vertices=self.n_parts * 6)


if __name__ == "__main__":
    times = [float(a) for a in sys.argv[1:]] or [0.0, 0.55, 0.85, 1.35, 1.75, 2.2, 2.55, 2.9, 3.35, 3.8, 4.15, 4.45, 4.7, 5.0, 5.3]
    pv = Preview()
    for t in times:
        im = pv.render(t)
        im.save(OUT / f"frame_{t:05.2f}.png")
        print("saved", t)
