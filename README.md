# Cinder Screen

Client-side Fabric mod for Minecraft Java 1.20.1. Cinder Screen adds a GPU-rendered Cinder burn transition to the title screen and a custom loading screen for opening singleplayer worlds and joining multiplayer servers.

## Features

### Title-screen cinematic

- Replaces the first title-screen splash transition of each client session with a short cinematic: the Mojang wordmark burns away to reveal the CINDER Ember Sigil, then the burning layer reveals the live title screen underneath.
- Uses real-time GLSL shaders for the burn, glow, bloom and embers; it is rendered live rather than played as a video.
- Plays one original OGG cue through Minecraft's sound engine. Title-screen music crossfades in as the cinematic ends.
- Later returns to the title screen and in-game resource reloads use vanilla behavior.

### World and server loading

- Shows a full-screen, warm-graded background with the CINDER wordmark, a tip and an ember progress bar.
- Ships with 20 example backgrounds and 20 example tips. Tips and backgrounds rotate randomly every 5 seconds by default and fade through black between selections; the loading bar stays visible during the fade.
- The wordmark has a pulsing ember glow, small rising sparks and a soft highlight that sweeps from right to left while loading.
- Uses Minecraft's localized status text, including `Generating world`, `Joining world...`, `Loading terrain...` and live server connection statuses.
- Singleplayer world generation uses Minecraft's real chunk-generation percentage. Connection and terrain-loading phases use a smooth animated bar because Minecraft does not expose numeric progress for those stages.
- Fades in when the loading screen appears and fades to black before revealing the world when the join/loading screen closes.
- Scales the layout to the current GUI size. If disabled or if its renderer fails, vanilla loading screens remain available.

## Install

1. Install Fabric Loader 0.15 or newer for Minecraft 1.20.1.
2. Copy `build/libs/cinder-screen-1.0.0.jar` into the instance's `mods` folder.
3. Launch the game.

Fabric API is not required. Java 17 or newer is required.

## Configuration

On first launch the mod writes:

- `config/cinder_screen.properties` — feature toggles, volume and rotation interval.
- `config/cinder_screen/loading_tips.txt` — the list of loading-screen tips.
- `config/cinder_screen/loading_backgrounds.txt` — the list of loading-screen background filenames.
- `config/cinder_screen/backgrounds/` — the 20 bundled example backgrounds, `world_01.jpg` through `world_20.jpg`.

`config/cinder_screen.properties`:

```properties
splashEnabled=true
loadingEnabled=true
volume=1.0
rotationSeconds=5
```

- `splashEnabled=false` disables the title-screen cinematic.
- `loadingEnabled=false` disables the custom world/server loading screen.
- `volume` is a `0.0`–`1.0` multiplier for the cinematic cue; Minecraft's master volume still applies.
- `rotationSeconds` controls how often a random tip and background are selected (default 5 seconds; valid range 1–3600).

`config/cinder_screen/loading_tips.txt` contains one tip per paragraph. Put each displayed line of a tip on its own line and separate tips with a blank line. Lines starting with `#` are ignored. For example:

```text
The world is yours
to shape.

Every block begins
with a single choice.
```

`config/cinder_screen/loading_backgrounds.txt` contains one image filename per line. Lines starting with `#` are ignored. Images are loaded from `config/cinder_screen/backgrounds/`; PNG and JPEG files are supported. Add your own images to that folder and list their filenames in the text file.

If upgrading from an older build, copy any settings you want to keep from `config/cinder_splash.properties` to the new `config/cinder_screen.properties` file.

## Build

Requires JDK 17 or newer:

```bat
gradlew.bat build
```

The mod jar is written to `build/libs/cinder-screen-1.0.0.jar`; a sources jar is also produced.

## Development tools

The `tools/` directory contains scripts for baking textures, synthesizing the audio cue and previewing the cinematic/loading-screen design:

- `bake_assets.py` bakes the Mojang and CINDER SDF wordmarks and noise texture. The CINDER Ember Sigil uses Bookman Old Style Bold (`C:\Windows\Fonts\BOOKOSB.TTF`).
- `bake_sounds.py` synthesizes `cinder_theme.ogg`.
- `bake_loading_assets.py` bakes the fallback loading-screen background and wordmark. It expects a vanilla panorama face at `tools/preview/panorama_0.png`.
- `bake_loading_examples.py` bakes the 20 bundled example loading backgrounds (`world_01.jpg`–`world_20.jpg`) and their filename list from the panorama faces in `tools/preview/`.
- `mockup_loading.py` generates `tools/preview/loading_mockup.png`; it expects the panorama and `tools/preview/ascii_font.png` helper image in `tools/preview/`.
- `preview.py` renders the shader preview; `sheet.py` builds a contact sheet from preview frames.

The Python bake/preview scripts use Pillow, NumPy and SciPy (the exact imports vary by script). The `-Dcinder.capture=<dir>` development option captures the title-screen cinematic frames; optionally use `-Dcinder.capture.exit=true` to close the client after the capture schedule. Capture mode is inert in normal play.

## Validation

Build validation is available with `gradlew.bat build`. The title-screen cinematic has also been run end-to-end in a Minecraft 1.20.1 Fabric development client, including its live-menu reveal and ember tail. The loading screen hooks compile as part of the same build.

## License

Original Cinder Screen source code, shaders, tips, and synthesized audio are licensed under the MIT License; see [`LICENSE`](LICENSE). Minecraft/Mojang-derived textures and logos, and artwork derived from third-party fonts, are not relicensed by the MIT License. Those materials remain subject to their respective owners' terms and permissions.
