# Just Enough Oritech

JEI multiblock planner, live 3D simulator, auto-orienting world hologram guide, and autonomous 3D Printer for **Oritech's Nuclear Reactor & Particle Accelerator** (Minecraft **26.1.2** / NeoForge).

Created by **NiceClown**. See the [Changelog](CHANGELOG.md) for full release notes, [TESTING.md](TESTING.md) for Default vs. **FTB Evolution 2** live comparison benchmarks & GIFs, and [GitHub Issues](https://github.com/NiceClown/JustEnoughOritech/issues) for bug reports.

<p align="center">
  <a href="https://youtu.be/0PBCaVPYrmg">
    <img src="docs/media/youtube-poster-101.jpg" alt="Watch Just Enough Oritech 1.0.1 Feature Walkthrough on YouTube" width="90%"/>
  </a>
</p>

<p align="center">
  <a href="https://youtu.be/0PBCaVPYrmg"><strong>▶ Watch the 1.0.1 Feature Walkthrough on YouTube</strong></a>
</p>

<p align="center">
  <img src="docs/media/demo-101-intro.gif" alt="Just Enough Oritech 1.0.1 Feature Walkthrough: Symmetry, Copy & Paste, Blueprint Actions, Layer Slicing, Printer ETA & Jade" width="90%"/>
</p>

<p align="center">
  <img src="docs/media/demo-heatmap-orbit.gif" alt="3D Thermal Heatmap and 360-degree Orbit" width="49%"/>
  <img src="docs/media/demo-printer-build.gif" alt="Translucent Ghost Projection and Autonomous 3D Printer" width="49%"/>
</p>

## What's New in 1.1.1

The Particle Accelerator opens in **Simple Mode**. Pick a recipe and choose **How to start** for a five-step walkthrough. Click a label on the model to focus the camera on a controller, sensor, switch or collision point. **Show all** brings the whole build back into view.

- Choose **Balanced**, **Compact**, **Fast** or **Low cost** in Settings. Advanced Mode retains the full editor and adds clickable minimap labels.
- The Reactor and Accelerator now share a consistent frame, blueprint controls and materials list.
- End and Nether Portal layouts now use head-on collisions. The Black Hole guide explains how to aim at an active portal.
- Custom collision recipes support targets up to 100,000 J, including repeater delays above the speed sensor limit.

See the [full 1.1.1 changelog](CHANGELOG.md) for compatibility details and fixes.

## What's New in 1.1.0

- **Particle Accelerator JEI Simulator & Planar Pan-First 3D Camera**: dedicated **Oritech Accelerator** JEI category with 1-click `[Accelerator ›]` / `[‹ Reactor]` switcher, 3-column UI matching the Reactor Simulator, high-contrast 2D vector track editor, **`36°` planar pan-first 3D Assembly view** (`LMB` cursor-locked pan, `Shift + LMB` / `MMB` 3D orbit, wheel zoom, `RMB` reset, and Quick-Focus POI buttons `Fit` / `C1` / `C2` / `S` / `SW`), toggleable 3D particle beam & live orbiting packets, and a **scrollable & searchable Recipe/Target Picker Table** ready for custom modpack `oritech:particle_collision` recipes.
- **Co-Located Delay-Safe Auto-Designer & Plug-and-Play Vanilla Auto-Redstone**: co-locates `C1`, `C2`, and `Speed Sensor (S)` on the same straight and models realistic `12`-tick comparator quantization + repeater propagation latency alongside `0.05 s/tick` Oritech startup physics so high-energy colliders (`8,000–15,000 J`) never derail from signal lag. Toggle **`✓ Auto-Redstone (Plug & Play)`** in Auto-Design to embed a complete calibrated vanilla circuit (droppers, start button, comparator, chordless dust line `>= 2` blocks clear of `45°` corners, and parity-matched repeater) directly into Blueprints, 2D/3D Previews, BOM, multi-layer World Ghosts, and the 3D Printer.
- **Interactive Redstone Setup Assistant**: click **`Redstone`** in the simulator for persistent **`Detailed`** and **`Compact`** modes, **`Filter: Dust`** vs **`Filter: No Dust`** (`Comparator Subtract`) tabs, a `15`-level Speed Sensor comparator table, beginner-friendly step-by-step wiring guidance, and a **Redstone Delay & Routing Warning** covering repeater overshoot and safe corner clearance.
- **Exact-Angle 3D Printer & Auto-Angle Ghost Placement**: automatically solves all 8 `45°` corner bends, switch rings, perpendicular motor/sensor tubes, opposing controllers, and vanilla redstone component orientations. Both the **3D Printer** (support-safe ascending-`Y` build & reverse dismantle) and **manual building along locked world ghosts** apply the exact block angle & bend automatically and refresh Oritech's gate cache — zero manual right-clicking. Includes `AcceleratorWorldScanner` and 4 built-in presets.
- **Universal Method-Level Physics Verification & Soft `UNVERIFIED` Mode**: hashes only the actual Reactor & Accelerator physics methods via Java 25 `ClassFile` symbolic normalization so unrelated Oritech updates stay `VERIFIED`, and shows a non-blocking amber `Unverified` badge if physics bytecode changes while configs/blocks/recipes remain intact.

## What's New in 1.0.3

- **Oritech `2.0.0-exp17` Support**: added the verified `2.0.0-exp17` `NuclearReactorControllerBlockEntity` SHA-256 fingerprint alongside `exp12`–`exp16` after verifying via bytecode diff and live MC `26.1.2` testing (`22/22` live checks, `0` errors, exact `1:1` live RF/t and heat parity) that `exp17` only fixes component-cache rebuilding in `init()` without changing reactor physics.

## What's New in 1.0.2

- **Automatic 14-Hash Physics Verification Badge**: removed the hardcoded Oritech version allowlist (`exp12`/`exp14`). Any Oritech build matching all 14 reactor `.class` SHA-256 fingerprints, server configs, blocks, fuels, and coolants now automatically displays a green verified version badge (including **`2.0.0-exp16`** and future compatible updates), while still flagging incompatible physics changes automatically.
- **Cross-Server Auto-Layout Clamp**: running **Auto layout** with **Resize to reach target** enabled after switching from a higher `maxSize` server (`64`) to a stricter modpack server (e.g. **FTB Evolution 2** `14`) now clamps the starting dimensions cleanly instead of returning empty.
- **Modpack Testing & Comparison GIFs**: see [TESTING.md](TESTING.md) for side-by-side animated comparisons of Default Oritech vs. **FTB Evolution 2 `v1.12.0`** (`441` mods, `Oritech 2.0.0-exp16`).

## What's New in 1.0.1

- **Copy & Paste Pattern Stamp / Tiling**: hold **`Shift + LMB` drag** (gold selection box) on the core grid — or press **`Ctrl+C`** / click **Copy** — to copy any block module, preview it live under your cursor, **LMB click** to stamp once, or **LMB drag** to tile repetitive modules across a region cleanly (`RMB` or `Esc` exits stamp mode; single-step `Ctrl+Z` undoes the entire paste).
- **Core Editor QoL**: **Middle-Click (MMB)** block eyedropper, 32-step **Undo / Redo** (`Ctrl+Z` / `Ctrl+Y` / `Ctrl+Shift+Z`), and a **Mirror Symmetry Brush** (`Off` / `X` / `Z` / `4×`) with live cyan mirrored drag previews.
- **Layer-by-Layer World Ghost Slicing**: press **`V`** while a world hologram is active to isolate a single horizontal layer with a glowing frame and remaining-block counter; step layers with **`[` / `]`** or **`Alt + Mouse Wheel`**, and automatically advance to the next incomplete layer once the current layer is finished.
- **In-Hand Reactor Blueprint Actions & Shift Stats Tooltip**: **RMB** a written Reactor Blueprint in hand to toggle its world projection directly, **`Shift + RMB`** in air to load it straight into the JEI simulator (keeping `Shift + RMB` on a Nuclear Reactor Controller for world scanning), and hold **`Shift`** over the item tooltip to view total block count, estimated raw RF/t, and hand shortcuts.
- **3D Printer Speed & Live `~ETA` Readout**: live `~ETA` inside the 3D Printer progress bar, hover tooltip showing exact build speed (`blk/t`, `blk/s`) and remaining blocks/ETA, plus a matching Speed + `~ETA` line in the optional **Jade** HUD.

## Core Highlights (`1.0.0+`)

- **Real Oritech Translucent Ghost Blocks in World**: builds up to `4,096` blocks project actual translucent Oritech block models in-world (hiding already-placed blocks and highlighting obstructions in red), switching to color wireframes and outer prisms for massive reactors up to `256×256×256`.
- **Blueprint Drafting Table with Full Inventory**: click **Write Blueprint** in JEI to open a dedicated container screen showing your 36-slot inventory, custom blueprint naming box, world-anchor button, real **Paper** input slot, and **Reactor Blueprint** output slot.
- **360° Trackball Orbit, Scroll Zoom & Live 3D Heatmap (`T°`)**: freely orbit (`LMB` drag), zoom (`0.4×–4.0×` mouse wheel), and reset (`RMB`) all 3D previews. Click **`T°`** to auto-start simulation, hide casing walls, and inspect core heat with glowing gradient overlays.
- **Warcraft-3 Box Placement & Part Icon Selector**: click or scroll the active block icon between `<` and `>`, and drag **LMB** (green marquee) or **RMB** (red marquee) on the 5×5 core grid to fill or clear rectangles at once.
- **Autonomous, Fast Chunk-Loaded Reactor 3D Printer**:
  - Works in **any loaded chunk** without requiring the owner within 32 blocks (uses adjacent chests/barrels first and respects land claims via the owner's `FakePlayer` UUID; online Creative mode & inventory fallback work at any distance in the same dimension).
  - Scales build and dismantle speed linearly from `1 block/tick` up to **`512 blocks/tick`** — a maximum vanilla `66×66×66` reactor (`287,496` blocks) builds at `80 blocks/tick` (**under 3 minutes**).
  - Supports 3 redstone modes (`RS: High` / `RS: Low` / `RS: On`), reverse **Dismantle** mode, `0..15` comparator progress signal, clickable JEI recipe lookups for missing items, and optional **Jade** HUD tooltips.
- **Mega-Reactors (`256×256×256`)**: internal limits in JEO reach `256` per interior axis (`100M+ RF/t`). *(Note: Oritech's own server config `config/oritech-common.toml` defaults `maxSize = 66` (`64` interior) and `reactorMaxEnergyOutput = 25000`; raise `maxSize` on your server to assemble reactors larger than `66×66×66` in-world.)*

## Supported Environment

- **Minecraft**: `26.1.2`
- **NeoForge**: `26.1.2.109+` (verified up to `26.1.2.130`)
- **Java**: `25`
- **JEI**: `29.53.0.115+` (verified up to `29.54.0.123`)
- **Oritech**: `2.0.0-exp12` – `2.0.0-exp17+` (universal Java 25 `ClassFile` method-level physics verification + soft non-blocking `Unverified` mode for future builds; tested in Standalone `exp12`/`exp16`/`exp17`, **ATM11** with 301 mods, and **FTB Evolution 2 v1.12.0** with 441 mods — see [TESTING.md](TESTING.md))
- **Optional**: **Jade** (`26.1.12+`) for in-world 3D Printer HUD details

Install **Just Enough Oritech** on both client and server. At login and datapack reload, the server synchronizes Oritech's active reactor config, fuel recipes, and coolant tags cleanly.

## Screenshots

| Copy & Paste + Mirror Symmetry (`1.0.1`) | Layer-by-Layer Ghost Slice (`1.0.1`) |
| :---: | :---: |
| ![Copy & Paste and Symmetry](docs/media/10-editor-copy-paste-symmetry.png) | ![Layer-by-Layer Ghost Slice](docs/media/11-layer-slice-ghost.png) |

| Printer Speed & ETA + Jade HUD (`1.0.1`) | JEI Reactor Simulator |
| :---: | :---: |
| ![Printer ETA & Jade HUD](docs/media/12-printer-eta-jade.png) | ![JEI Reactor Simulator](docs/media/01-jei-simulator.png) |

| 3D Thermal Heatmap (`T°`) | Blueprint Drafting Table |
| :---: | :---: |
| ![3D Thermal Heatmap](docs/media/02-thermal-heatmap-3d.png) | ![Blueprint Drafting Table](docs/media/05-blueprint-drafting-table.png) |

| Translucent Oritech Ghosts in World | Auto Layout Designer |
| :---: | :---: |
| ![World Ghost Projection](docs/media/06-world-ghost-projection.png) | ![Auto Designer](docs/media/03-auto-designer.png) |

| Blueprint Library (Presets & Saved) | Reactor 3D Printer GUI |
| :---: | :---: |
| ![Blueprint Library](docs/media/04-blueprint-library.png) | ![3D Printer GUI](docs/media/07-printer-gui.png) |

## Controls & Workflow

1. **Open Simulator**: press **`K`** (configurable), **`Shift + RMB`** a written blueprint in air, or view recipes/uses of the Nuclear Reactor Controller or any Particle Accelerator block in JEI. Switch between **Reactor** and **Accelerator** with 1 click in the simulator header.
2. **Design Reactor or Accelerator**:
   - **Reactor**: drag `LMB`/`RMB` to batch-place/clear, **`MMB`** to pick a block, toggle **`Sym` (`Off`/`X`/`Z`/`4×`)**, **`Shift + LMB`** drag (or `Ctrl+C`) to copy/stamp/tile patterns, **`Ctrl+Z` / `Ctrl+Y`** to undo/redo, use **`T°`** for 3D thermal analysis, or open **Auto layout** / **Library**.
   - **Accelerator**: pick any synced collision recipe or speed target from the searchable table, run **Auto-Design** with optional **`Auto-Redstone (Plug & Play)`** to generate a delay-safe co-located collider with calibrated vanilla wiring, inspect the **`36°` planar 3D Assembly** (`LMB` pan, `Shift + LMB` / `MMB` orbit, `Fit`/`C1`/`C2`/`S`/`SW` quick-focus), or open **`Redstone`** for the interactive `Detailed`/`Compact` wiring assistant.
3. **Write & Use Blueprints**: click **Write Blueprint** to craft a **Reactor Blueprint** on **Paper**, hold **`Shift`** on the item for block count & stats, **`RMB`** in hand to toggle its world projection (`V` for layer-by-layer slice mode with `[`/`]` or `Alt + Scroll` and auto-advance, `R` to rotate, `Y` to lock, `N` to cancel). Placing accelerator blocks onto locked world ghosts auto-orients bends and redstone directions automatically.
4. **Automate with the Reactor 3D Printer**:
   - Crafted from `#c:ingots/steel`, motors, a tier-three machine core, processing unit, and dispenser.
   - Insert your **Reactor Blueprint** (auto-anchors above the **Top** face if unanchored, or uses the embedded world coordinates), adjust **Attach Side**, **Rotation / Flip**, **Offsets** (`±1` / `Shift ±10` / `Ctrl ±50`), **Redstone** (`High` / `Low` / `Always On`), or toggle **Build / Dismantle**.
   - Click **Show proj.** at any time without closing the printer UI to inspect translucent ghosts in-world.
   - Supply blocks in adjacent chests/barrels/storage and power redstone — the printer works in any loaded chunk even when you leave the area.

## Languages

Full **English** (`en_us`) and **Russian** (`ru_ru`) interfaces included.

## Build from Source

Run `./gradlew build` (`.\gradlew.bat build` on Windows) with Java 25. Output is written to `build/libs/`.

## AI Disclosure & License

Licensed under the [MIT License](LICENSE). For details on where AI tools were used during development, see [AI_DISCLOSURE.md](AI_DISCLOSURE.md).
