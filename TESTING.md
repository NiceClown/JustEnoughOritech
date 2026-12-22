# Minecraft 1.21.1 port verification

Just Enough Oritech 1.1.1 by **NiceClown**. Tests used Java 21, Minecraft 1.21.1 and NeoForge 21.1.262. The original Minecraft 26.1.2 benchmarks follow in a separate section.

Both Gradle builds passed all 214 tests with zero skips, once with the Oritech 1.2.13 fixture and once with 1.2.14.

## Game clients

| Oritech | Client viewers | Coverage |
| --- | --- | --- |
| 1.2.13 | EMI 1.1.24+1.21.1 alone | Reactor editing, accelerator, guide, Simple and Advanced modes, return navigation |
| 1.2.13 | JEI 19.44.0.403 alone | Same editing and navigation checks |
| 1.2.14 | EMI alone | Both controller lookups, editing, simulation, both accelerator modes, projection, printer, changed reactor config, packaged JAR in survival |
| 1.2.14 | EMI and JEI | Packaged JAR, both controller lookups, simulation, both accelerator modes, projection, 117-block creative print |

The live smoke tests ran in isolated flat worlds using the integrated server. A local test driver sent NeoForge mouse events at the rendered widget positions and checked the resulting state. It opened the printer menu and inserted a written blueprint through the menu slot on the server. The driver is excluded from the mod JAR. Dedicated multiplayer and large modpacks have not been tested on this branch.

- Both simulators reported verified physics. The server supplied four fuel entries and eleven collision recipes.
- With EMI, each controller had one JEO page indexed by input and output. Both left-click placement and right-click removal worked. Changing the reactor width from 3 to 4 preserved interaction.
- One single rod with an interior height of three produced 192 RF/t at `rfPerPulse = 64` and 231 RF/t at `77`. The test config was restored afterwards.
- The world projection could be cancelled. The printer waited for redstone and completed all 117 placements on a clear site.
- In survival the powered printer stopped at 0/117 with no supplies. It consumed ten blocks from an adjacent chest and 107 from the owner inventory and finished at 117/117. Both inventories were empty afterwards.
- EMI development mode logged untranslated tags. With JEI also present, EMI logged duplicate IDs under `jei:/c/` and `jei:/minecraft/`. No duplicate JEO entries appeared in the controller queries.

## Packaged JAR verification on Oritech 1.2.14

A separate test driver ran 82 UI checks per viewer in two clean profiles. They passed in EMI alone with English at GUI scale 2 and JEI alone with Russian at GUI scale 3. These checks included core edits, overlay toggles, simulation controls, the Simple and Advanced modes, the guide, four design priorities, undo and redo, and navigation between screens. They cover selected actions and do not exhaust every nested option.

Seven reactor layouts matched Oritech over 416 controller ticks for generated energy, component heat, rod pulses, remaining fuel and coolant, and unstable tick count. The runs stopped before explosions.

All eleven default collision recipes produced the intended items. The generated accelerators used a solid floor, vanilla wiring and droppers, and motor buffers replenished each tick. Motor RF error is relative to the measured total. Special portal and black hole goals were tested in the model only.

| Output | Forecast J | Measured J | Forecast RF | Measured RF | RF error |
| --- | ---: | ---: | ---: | ---: | ---: |
| `minecraft:diamond` | 811 | 703 | 3,276,450 | 2,460,510 | +33.16% |
| `oritech:enderic_compound` | 811 | 703 | 3,276,450 | 2,460,510 | +33.16% |
| `oritech:platinum_dust` | 811 | 703 | 3,276,450 | 2,460,510 | +33.16% |
| `minecraft:echo_shard` | 1,449 | 1,295 | 10,476,280 | 8,365,710 | +25.23% |
| `oritech:fluxite` | 1,449 | 1,295 | 10,476,280 | 8,365,710 | +25.23% |
| `minecraft:netherite_scrap` | 3,329 | 3,036 | 55,361,280 | 46,063,150 | +20.19% |
| `oritech:plutonium_dust` | 3,329 | 3,090 | 55,361,280 | 47,728,360 | +15.99% |
| `oritech:overcharged_crystal` | 6,064 | 5,720 | 183,769,530 | 163,506,210 | +12.39% |
| `minecraft:heavy_core` | 11,496 | 11,020 | 660,617,650 | 607,036,710 | +8.83% |
| `minecraft:elytra` | 11,496 | 10,929 | 660,617,650 | 597,093,550 | +10.64% |
| `minecraft:nether_star` | 17,396 | 16,612 | 1,512,843,150 | 1,379,543,550 | +9.66% |

## Reproducing checks

Run `./gradlew build -Djeo.oritech.jar=/absolute/path/to/oritech.jar` once per Oritech fixture. Use the 1.21.1 NeoForge JAR of Oritech 1.2.13 or 1.2.14. Tests that inspect Oritech bytecode or assets require a fixture. You can also set `JEO_ORITECH_JAR`.

For interactive checks put Oritech and its dependencies in `run/mods`. The test environment used Architectury 13.0.11, Athena 4.0.6 and GeckoLib 4.9.3. Jade 15.10.6 was present in the development client and absent from the separate packaged-JAR client. Start the game with `./gradlew runClient -Pviewer=emi`, `-Pviewer=jei` or `-Pviewer=both`. Avoid adding another copy of those viewers to the mods directory. On Windows use `.\gradlew.bat`.

Open a flat creative world, press **K**, increase the core width, choose a rod and place it. Start the simulation, remove the rod with right-click, open Accelerator, start the guide and toggle Advanced. Return to Reactor and write a blueprint containing a rod. Check the projection with **R**, **Y** and **N**. Insert the blueprint into an unpowered printer with clear space above, then supply redstone and compare the result with the material list.

---

# Historical benchmarks for Minecraft 26.1.2

## Compatibility & Performance Comparison: Default Oritech vs. FTB Evolution 2 (`v1.12.0`)

This document summarizes automated static audits and live in-game verification of **Just Enough Oritech** running on **Oritech `2.0.0-exp16`** (`Minecraft 26.1.2` / `NeoForge 26.1.2.130`) across two environments:

1. **Default Oritech (`2.0.0-exp16`)** — standard Oritech config values (`9` mods).
2. **FTB Evolution 2 (`v1.12.0`)** — full 441-mod pack (`JEI 29.54.0.123`, `Jade 26.1.12+neoforge`, `oritechthings 0.1.9`, `applied_oritech 1.0.9`, `kubejs 8.0.8`) with custom balance overrides in `config/oritech-common.toml` and FTB unification datapacks.

## Summary

**Result: 100% compatible, 0 JEO log errors, exact 1:1 live RF/t and heat parity in both environments.**

| Run | Loaded Mods | Physics SHA-256 | JEO Status Badge | Live Checks | JEO Log Errors | Fuels / Coolants |
|---|---:|---|---|---:|---:|---|
| **Default Oritech** | 9 | **14 / 14 PASS** | `VERIFIED (2.0.0-exp16)` | **24 / 24 PASS** | **0** | 4 / 3 |
| **FTB Evolution 2 v1.12.0** | 441 | **14 / 14 PASS** | `VERIFIED (2.0.0-exp16)` | **24 / 24 PASS** | **0** | 4 / 3 |

- **14/14 Reactor Bytecode Fingerprints**: All 14 watched reactor `.class` files in `oritech-2.0.0-exp16.jar` match `PhysicsCompatibility` SHA-256 hashes byte-for-byte (0 reactor class changes between `exp12`, `exp14`, and `exp16`). Starting in **1.0.2**, JEO trusts exact 14/14 SHA-256 + config/block/recipe verification automatically instead of a hardcoded version string list, so compatible minor Oritech updates show a green verified version badge while any future physics change is immediately caught and blocked.
- **Server-Authoritative Config Sync**: On login and `/reload`, `ServerConfigReader` reads all 10 active reactor parameters from `config/oritech-common.toml`, fuel recipes from `RecipeManager`, and coolant items from `#oritech:reactor_coolant_items`. The JEI simulator, Auto-Layout solver (`ReactorDesigner`), 3D thermal heatmap, Blueprint stats tooltip, 3D Printer, and world scanner all adapt automatically.
- **1:1 Live World Parity**: After 3D-printing the same `3×3×2` reactor (`92` blocks) and running Oritech's own `NuclearReactorControllerBlockEntity` for 21 server ticks, measured in-world energy generation matched JEO's prediction with zero remainder (`rem = 0`): **`1,024 == 1,024 RF/t`** on Default and **`304 == 304 RF/t`** in FTB Evolution 2.

---

## Animated Comparison Overview

The master card below pairs the key `config/oritech-common.toml` differences between Default Oritech and FTB Evolution 2 `v1.12.0` with synchronized live recordings from both clients (**5×5×5 simulation**, **360° 3D thermal cutaway**, and **3D Printer + 1:1 live parity**):

<p align="center">
  <img src="docs/media/testing/ftb2_vs_default_table_overview.gif" alt="Default Oritech vs FTB Evolution 2 v1.12.0 Animated Comparison Overview" width="100%"/>
</p>

---

## Reactor Config Diff: Default Oritech vs. FTB Evolution 2 (`v1.12.0`)

All 10 reactor config fields synchronized by JEO (plus related pack overrides in `config/oritech-common.toml`):

| Parameter (`oritech-common.toml`) | Default (`2.0.0-exp16`) | FTB Evolution 2 (`v1.12.0`) | Delta | Gameplay & JEO Impact |
|---|---:|---:|---|---|
| `maxSize` *(outer / interior)* | `66` / **`64×64×64`** | `16` / **`14×14×14`** | **-50/axis** (`95.5×` smaller volume) | JEO clamps grid buttons, validation, Auto-Layout, and 3D Printer to `14×14×14` (`15` is rejected with `gui.just_enough_oritech.dimensions`) |
| `rfPerPulse` | **`128`** RF/pulse | **`38`** RF/pulse | **-70.31%** (`0.297×`) | Identical cores output 70.3% less RF/t and RF per fuel pellet |
| `reactorMaxEnergyOutput` *(per port)* | **`25,000`** RF/t | **`75,000`** RF/t | **3.0× per port** | Combined with `-70.3%` RF/pulse, builds need roughly **~10× fewer** energy ports |
| `maxHeat` | **`2,000`** °C | **`4,000`** °C | **2.0× heat cap** | Peak passive cooling per Heat Vent jumps from `24` to **`44 heat/t` (+83.3%)**, flipping borderline `2,001–4,000 °C` quad-rod builds from `MELTDOWN` to `STEADY` with zero ice |
| `maxUnstableTicks` | **`600`** ticks (30s) | **`400`** ticks (20s) | **-33.3%** | 10 seconds less grace time once heat actually exceeds `maxHeat` |
| `absorberRate` | `16` | `16` | unchanged | Active ice absorber cooling rate unchanged |
| `ventBaseRate` | `4` | `4` | unchanged | Base Heat Vent cooling unchanged |
| `ventRelativeRate` | `100` | `100` | unchanged | Relative Heat Vent scaling (`+1` per `100` heat) unchanged |
| `safeMode` | `false` | `false` | unchanged | Overheating triggers meltdown rather than cooldown shutdown |
| `safeModeCooldown` | `2,400` ticks | `2,400` ticks | unchanged | Safe-mode cooldown unchanged |
| `reactorMaxEnergyStored` *(extra)* | `50,000,000` RF | **`500,000,000`** RF | **10.0× buffer** | Larger internal controller buffer (does not change steady RF/t) |

### Fuels, Coolants, Recipes & Steel Unification

| Area | FTB Evolution 2 `v1.12.0` Status | Details |
|---|---|---|
| **Reactor Fuels (4 recipes)** | **0 overrides** | `small_uranium_pellet` (`400t`), `uranium_pellet` (`4,000t`), `small_plutonium_pellet` (`4,000t`), `plutonium_pellet` (`40,000t`) — read dynamically from `RecipeManager` |
| **Coolants (`#oritech:reactor_coolant_items`)** | **0 overrides** | `minecraft:ice`, `minecraft:packed_ice`, `minecraft:blue_ice` — synced from server item tags |
| **Reactor & JEO Printer Recipes** | **0 removals/conflicts** | `just_enough_oritech:reactor_printer`, blueprints, and all Oritech reactor blocks load cleanly |
| **Steel Tag `#c:ingots/steel`** | **Seamless** | `ftb-unification` removes `oritech:biosteel_ingot` from `#c:ingots/steel` and unifies steel to **`ftbmaterials:steel_ingot`**; JEO's `reactor_printer` and Oritech's `reactor_wall` / `reactor_heat_absorber` use `#c:ingots/steel` and accept `ftbmaterials:steel_ingot` out of the box |
| **Cheaper Motors / Coils** | **Faster progression** | FTB datapack replaces steel with nickel + iron in `oritech:motor` and `oritech:magnetic_coil`, lowering the cost of `reactor_heat_vent` and `just_enough_oritech:reactor_printer` |

---

## Side-by-Side Live Comparison GIFs

All frames were captured synchronously in live Minecraft `26.1.2` clients (`1280×720`, `guiScale=2`) using identical input designs and target values.

### 1. Identical `5×5×5` Quad Reactor: `MELTDOWN` vs. `STEADY`

| Metric (`5×5×5`: 4 Quad Rods + 12 Heat Vents, 1 Port, Uranium Pellet) | Default Oritech (`2.0.0-exp16`) | FTB Evolution 2 (`v1.12.0`) |
|---|---|---|
| **Power Generation** | `30,720 RF/t` | **`9,120 RF/t`** (`-70.3%`) |
| **Export Rate (1 Port)** | **`25,000 RF/t` (port-capped)** | **`9,120 RF/t`** (uncapped up to `75,000 RF/t`) |
| **Peak Heat** | **`2,275 / 2,000 °C`** (`113.8%`, **RED**) | **`2,275 / 4,000 °C`** (`56.9%`, **GREEN**) |
| **Outcome** | **`MELTDOWN` at tick 673** | **`STEADY` at tick 686 (Passive, 0 ice)** |

Because rod heat and Heat Vent cooling formulas (`4 + heat / 100`) are unchanged, both configs settle at the exact same **`2,275 °C`** peak. Under Default (`maxHeat = 2,000`), that triggers a meltdown and hits the `25,000 RF/t` single-port cap. Under FTB2 (`maxHeat = 4,000`, `75,000 RF/t` per port), the exact same layout becomes a completely safe passive reactor — and JEO immediately reflects the difference in heat bars, port caps, and stability status.

<p align="center">
  <img src="docs/media/testing/ftb2_vs_default_01_simulation.gif" alt="Scene 1: Identical 5x5x5 Quad Reactor — Meltdown in Default vs Steady in FTB Evolution 2" width="100%"/>
</p>

---

### 2. Auto-Layout Solver on the Same `50,000 RF/t` Target

| Solver Result (`Balanced` / `Auto Cooling` / `Resize On`) | Default Oritech (`2.0.0-exp16`) | FTB Evolution 2 (`v1.12.0`) |
|---|---|---|
| **Solved Core Size** | **`6×6×6`** | **`8×8×8`** *(fits within `maxSize = 14`)* |
| **Rod Blocks** | `72` | **`224`** *(compensates for `rfPerPulse = 38`)* |
| **Energy Ports** | **`2` ports** (`25,000 RF/t` each) | **`1` port** (`75,000 RF/t` cap) |
| **Export Rate** | `50,000 RF/t` *(gen `52,224 RF/t`)* | **`51,072 RF/t`** *(uncapped)* |
| **Peak Heat & Cooling** | `900 / 2,000 °C` (`Passive`, `36.0/m` uranium) | **`3,200 / 4,000 °C`** (`Passive`, `115/m` uranium) |

`ReactorDesigner` adapts automatically to the server config: in FTB2 it scales up to `8×8×8` to compensate for `38 RF/pulse`, stays inside `maxSize = 14`, drops down to **1 energy port**, and leverages the `4,000 °C` ceiling (`3,200 °C` peak) to stay 100% passive without ice consumption.

<p align="center">
  <img src="docs/media/testing/ftb2_vs_default_02_autolayout.gif" alt="Scene 2: Auto-Layout for 50,000 RF/t — 6x6x6 with 2 ports in Default vs 8x8x8 with 1 port in FTB2" width="100%"/>
</p>

---

### 3. 360° 3D Thermal Heatmap Cutaway (`5×5×5` Core)

| 3D Heatmap Metric | Default Oritech (`maxHeat = 2,000 °C`) | FTB Evolution 2 (`maxHeat = 4,000 °C`) |
|---|---|---|
| **Relative Heat** | **`113.8%`** (`≥100%`, critical red) | **`56.9%`** (`<65%`, safe green) |
| **Max Cooling per Heat Vent** | `24 heat/t` (at `2,000 °C`) | **`44 heat/t`** (`+83.3%` at `4,000 °C`) |
| **Operating State** | **MELTDOWN** | **STEADY (Passive)** |

Color thresholds (`<65%` green, `65–<100%` yellow, `≥100%` red) scale dynamically from `config.maxHeat()`, so players always see true thermal headroom for the server they are playing on.

<p align="center">
  <img src="docs/media/testing/ftb2_vs_default_03_heatmap3d.gif" alt="Scene 3: 360-degree 3D Thermal Heatmap — Red Meltdown in Default vs Green Steady in FTB2" width="100%"/>
</p>

---

### 4. Live 3D Printer, Jade HUD & 1:1 Oritech Controller Parity

| Live World Metric (`3×3×2`, 92 blocks, 1 Double Rod + 4 Vents, 1 Port) | Default Oritech (9 mods) | FTB Evolution 2 `v1.12.0` (441 mods) |
|---|---|---|
| **Blueprint Shift Stats Tooltip** | `92` blocks / **`1,024 RF/t`** | `92` blocks / **`304 RF/t`** |
| **3D Printer + Jade HUD** | `COMPLETE (92/92)`, live Speed & `~ETA` | `COMPLETE (92/92)`, live Speed & `~ETA` |
| **`NuclearReactorController.init()`** | `active = true`, loaded 16 `uranium_pellet` | `active = true`, loaded 16 `uranium_pellet` |
| **21-Tick Live Server Measurement** | `ΔE = 21,504 RF / 21t` = **`1,024 RF/t` (`rem = 0`)** | `ΔE = 6,384 RF / 21t` = **`304 RF/t` (`rem = 0`)** |
| **JEO Sim vs. Live Oritech Parity** | **`1,024 == 1,024 RF/t`** (`pulses=4`, `heat 12==12`) | **`304 == 304 RF/t`** (`pulses=4`, `heat 12==12`) |
| **World Scanner Round-Trip (`ReactorWorldScanner`)** | `3×3×2, ports=1, cellsMatch=true` | `3×3×2, ports=1, cellsMatch=true` |

<p align="center">
  <img src="docs/media/testing/ftb2_vs_default_04_world_parity.gif" alt="Scene 4: 3D Printer with Jade HUD and Live Oritech Controller 1:1 Parity" width="100%"/>
</p>

---

## Scaling Reference Benchmarks (`FTB2 maxSize = 14`)

Simulated benchmarks comparing Default Oritech and FTB Evolution 2 `v1.12.0` up to FTB2's legal `14×14×14` interior ceiling:

| Design | Default Oritech (`2.0.0-exp16`) | FTB Evolution 2 (`v1.12.0`) |
|---|---|---|
| **Built-in JEO Presets** (`3×3×3`, `5×5×5`, `7×7×8`) | All 4 valid (`7×7×8`: `49,152 RF/t`, 2 ports) | All 4 valid (`≤14`), `7×7×8`: `14,592 RF/t`, **1 port** |
| **`14×14×10` Tiled High Output** *(aligned to 1000t ice)* | `245,760 RF/t`, **10 ports**, `6.4` ice/s | **`72,960 RF/t`**, **1 port**, `6.4` ice/s |
| **`14×14×14` Max-FTB2 Tiled High Output** *(pack ceiling)* | `344,064 RF/t`, **14 ports**, `8.89` ice/s | **`102,144 RF/t`**, **2 ports**, `8.89` ice/s |

## Edge Case Caught & Fixed in `1.0.2`

During the FTB Evolution 2 audit, we noticed one minor cross-server edge case: if a player left a core larger than `14×14×14` open in the JEI Workbench on a Default server (`maxSize = 64`) and then switched without restarting to an FTB Evolution 2 server (`maxSize = 14`), `ReactorDesigner.find()` rejected the oversized starting layout even when **Resize to reach target** was enabled. Version **1.0.2** clamps oversized starting layouts to the active server's `maxSize` whenever `allowResize` is enabled (while keeping strict rejection when `allowResize` is off).
