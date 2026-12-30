# Cinder Splash

Client-only Fabric mod for Minecraft Java 1.20.1. It replaces the title-screen splash for the first launch of a game session:

1. **Loading** keeps the normal Mojang red screen and wordmark, with the progress bar hidden.
2. **0.00–0.55 s** the red background fades to black.
3. **0.85–2.55 s** the Mojang wordmark burns away left to right in a GPU-rendered fire front, revealing **CINDER**.
4. **2.55–3.10 s** CINDER holds on black with a warm ember rim.
5. **3.10–4.65 s** the whole splash burns away bottom to top, revealing the live title screen underneath.
6. **4.65–5.50 s** the ember tail settles over the now-interactive menu; input unlocks at 4.65 s.

The sequence runs once per client session. In-game resource reloads (e.g. F3+T) and later returns to the title screen use vanilla behaviour.

## Install

1. Install Fabric Loader 0.15+ for Minecraft 1.20.1.
2. Copy `build/libs/cinder-splash-1.0.0.jar` into the instance's `mods` folder.
3. Launch the game.

Fabric API is **not** required. Only Java 17+ is needed.

## Configuration

On first launch the mod writes `config/cinder_splash.properties`:

```properties
enabled=true
volume=1.0
```

- `enabled=false` disables the cinematic entirely and leaves the vanilla splash and title screen untouched.
- `volume` (0.0–1.0) scales the cinematic sound cue. Minecraft's own master volume still applies.

## Wordmark

The CINDER wordmark is the **Ember Sigil** design: set in Bookman Old Style Bold with wide tracking, with a solid four-point star crest fused onto the top-left corner of the C. It is baked into `cinder_sdf.png` as a signed-distance texture (R = distance field, G = tight ink blur, B = wide ink blur), so the shader can draw crisp edges, a warm ember rim and bloom at any resolution.

## How it works

- **Real-time shaders, not video.** The burn fronts, wordmarks, glow, bloom and particles are evaluated per pixel by GLSL 150 shaders from baked SDF textures and a tileable noise texture. There is no video decoding, no frame-sequence playback, no per-frame texture uploads and no per-frame disk I/O. The output is resolution independent.
- **Live menu reveal.** During the final burn the mod draws the actual `TitleScreen` (panorama, logo, buttons, splash text) into the main framebuffer first, then composites the burning splash over it, so the reveal shows the real menu rather than a recording.
- **Particles** are a single static vertex buffer animated analytically in the vertex shader.
- **Audio** uses one original, offline-synthesized OGG Vorbis cue (`cinder_theme`, 5.5 s) played through Minecraft's sound engine: a soft warm pad, a quiet low humming melody, airy breath and high glassy shimmer with sparse fire crackles through the burns, following the timeline and fading out over a long smooth release together with the ember tail. Vanilla title-screen music is started early at 4.45 s, crossfading as the cue fades out. The cue is registered directly with the sound manager, which is why Fabric API is not needed.
- **Safety.** If the renderer fails to initialize or draw, the error is logged and the overlay is dropped, falling back to the vanilla title screen. GL state touched by the renderer is saved and restored, including Minecraft's shader and vertex-buffer caches.

## Build

Requires JDK 17 or newer.

```bat
gradlew.bat build
```

The mod jar is written to `build/libs/cinder-splash-1.0.0.jar` (`-sources.jar` alongside it).

## Development tools

`tools/` holds the reproducible asset and verification scripts:

- `bake_assets.py` – bakes the Mojang and CINDER SDF wordmark textures and the noise texture. The CINDER wordmark is typeset from `C:\Windows\Fonts\BOOKOSB.TTF` (Bookman Old Style Bold) and the star crest geometry lives in `render_cinder_mask()`; re-run `python tools/bake_assets.py` after changing it.
- `bake_sounds.py` – synthesizes the continuous gentle OGG cue (`cinder_theme.ogg`).
- `preview.py` – offline preview renderer used to tune the shaders.
- `sheet.py` – builds a contact sheet from preview frames.
- `preview/ingame/` and `preview/_ingame_sheet.png` – frames captured from a real Fabric development client run at 854×480 (the default dev window size), covering the full timeline plus the final idle menu.

Frame capture in a dev client is enabled with `-Dcinder.capture=<dir>` (and optionally `-Dcinder.capture.exit=true`); it is inert in normal play.

## Tested

The built cinematic was run end-to-end in the Minecraft 1.20.1 Fabric development client: loading screen, full burn timeline, live-menu reveal, ember tail, clean final title screen, and no OpenGL errors in the game log.
