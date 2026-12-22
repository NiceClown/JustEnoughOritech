# Just Enough Oritech 1.1.1 for Minecraft 1.21.1

By **NiceClown** · [Changelog](CHANGELOG.md) · [Test results](TESTING.md) · [Issues](https://github.com/NiceClown/JustEnoughOritech/issues)

Design Oritech nuclear reactors and particle accelerators, inspect the simulation in 3D, then build from a hologram or feed a blueprint to the 3D printer.

## Installation

Use Java 21 and NeoForge for Minecraft **1.21.1**. Install Oritech with its dependencies and `just_enough_oritech-neoforge-1.21.1-1.1.1.jar` on both client and server. Use a matching mod version on both sides. This branch targets Oritech 1.2.x. [The original release](https://github.com/NiceClown/JustEnoughOritech/tree/v1.1.1) targets Minecraft 26.1.2.

- Tested with NeoForge 21.1.262 and Oritech 1.2.13 and 1.2.14.
- Choose EMI 1.1.24+1.21.1 or JEI 19.44.0.403 on the client. EMI works independently. When both are installed, simulator shortcuts prefer EMI. With neither viewer available, press **K** for the standalone editor.
- Jade is optional. It adds printer progress to the block tooltip.

The server supplies the Oritech settings and recipes. A compatibility badge indicates whether the relevant Oritech methods match the tested implementation. Treat unverified results as estimates. The accelerator model assumes a continuous power supply and uses deterministic samples for collector behavior.

**Accelerator estimates.** All eleven default collision recipes produced the intended items on Oritech 1.2.14. Actual redstone timing can differ from the prediction. Total motor RF estimates ran about 9% to 33% high in these tests. See the [test details](TESTING.md).

## What's New in 1.1.1

The Particle Accelerator opens in **Simple Mode**. Pick a recipe and choose **How to start** for a five-step walkthrough. Click a label on the model to focus the camera on a controller, sensor, switch or collision point. **Show all** brings the whole build back into view.

- Choose **Balanced**, **Compact**, **Fast** or **Low cost** in Settings. Advanced Mode retains the full editor and adds clickable minimap labels.
- The Reactor and Accelerator now share a consistent frame, blueprint controls and materials list.
- End and Nether Portal layouts now use head-on collisions. The Black Hole guide explains how to aim at an active portal.
- Custom collision recipes support targets up to 100,000 J, including repeater delays above the speed sensor limit.

See the [full 1.1.1 changelog](CHANGELOG.md) for compatibility details and fixes.

## Controls & Workflow

1. **Open Simulator**: press **`K`** (configurable), **`Shift + RMB`** a written blueprint in air, or view recipes/uses of the Nuclear Reactor Controller or any Particle Accelerator block in EMI or JEI. Switch between **Reactor** and **Accelerator** with 1 click in the simulator header.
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

Run `./gradlew build` (`.\gradlew.bat build` on Windows) with Java 21. Output is written to `build/libs/`. See [testing](TESTING.md) for viewer selection and real Oritech fixtures.

## AI Disclosure & License

Licensed under the [MIT License](LICENSE). For details on where AI tools were used during development, see [AI_DISCLOSURE.md](AI_DISCLOSURE.md).
