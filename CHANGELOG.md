# Changelog

## 1.1.1 for Minecraft 1.21.1 • NeoForge

Just Enough Oritech by **NiceClown**.

- Ported the reactor and both accelerator editors, 3D previews, auto-design, world guides, blueprints, scanner and printer to Minecraft 1.21.1 and Java 21.
- Added native EMI categories and controller lookups. JEI remains available separately. With both installed the simulator opens in EMI by default.
- Adapted reactor IDs, physics checks, recipes, server configuration, block placement, data components, input handling and rendering to Oritech 1.2.x and NeoForge 21.1.
- Updated the English and Russian viewer hints and Jade settings.

### Installation

Use Minecraft 1.21.1, NeoForge 21.1.200 or newer for this game version and 64-bit Java 21. Install the same JEO build on both sides with Oritech and its dependencies. EMI, JEI and Jade are optional client integrations.

### Known limitation

All 11 default collision recipes produced the expected items in tests with Oritech 1.2.14. Automatic redstone timing can differ in the world. Treat collision energy, duration and motor RF as estimates. In these tests the simulation overestimated total motor RF by about 9% to 33%.

## Earlier releases for Minecraft 26.1.2

## 1.1.1 — Unified Simulator UI, Guided Simple Mode, Interactive 3D Labels & Portal/Modpack Fixes

Just Enough Oritech by **NiceClown**.

Version **1.1.1** unifies the Nuclear Reactor and Particle Accelerator JEI simulators into a single consistent **`516×232`** studio interface, introduces a guided **Simple Mode** (default) with interactive clickable 3D callout labels (`C1`, `C2`, `S`, `SW`, `X`), smooth camera flights, a step-by-step **"How to start"** walkthrough, and inline layout presets (`Balanced`, `Compact`, `Fast`, `Low cost`), fixes Oritech's **End Portal** and **Nether Portal** presets to match Oritech's exact `ParticleAcceleratorBlockEntity` head-on collision bytecode, clarifies **Black Hole** active-portal aiming & explosion safety, and hardens **custom modpack / KubeJS / datapack** recipe support up to `100,000 J` (including calibrated post-`Lv. 15` delay repeater banks above the Speed Sensor's `15,001 m/s` ceiling).

- **Unified Simulator Frame & Consistent Controls (`SimulatorFrame`, `SimulatorWidget`, `AcceleratorSimulatorWidget`)**:
  - Reactor, Simple Accelerator, and Advanced Accelerator now share the exact same `516×232` outer frame, header bar, version/compatibility badge, top-right navigation buttons, and integrated Blueprint column (`Write Blueprint`, world projection controls, and Creative mode hint) so switching between editors never shifts panels.
  - Moved Reactor **Copy** / **Paste** cleanly into the top header bar, aligned symmetry above the 3D preview, and placed layer/port counters directly above their steppers.
  - Added a unified target progress meter bar (`Collision / Speed vs Target`) shared between Simple and Advanced modes (with hover outcome details), a zoom readout button above the Advanced 3D preview that doubles as a camera reset, and draggable scrollbar + hover block-name tooltips in the materials lists.

- **Guided Simple Mode, Interactive 3D Callout Labels & Camera Navigation (`AcceleratorTour`, `AcceleratorSimulatorWidget`, `AssemblyPreview`, `AcceleratorWorkbench`, `ClientPreferences`, `JEIPlugin`)**:
  - Spacious 2-panel **Simple Mode** is now the default Accelerator view in JEI: panoramic 3D model on the left (`264×157`) with toggleable **`Labels`** (`C1`, `C2`, `S`, `SW`, `X`) projected directly from the 3D frame and **`Show all`** camera reset, paired on the right with an untruncated Target Picker, interactive recipe formula strip (`[Input A] C1 + [Input B] C2 → [Output]` — LMB zooms the 3D camera onto the matching component, RMB opens JEI recipes), unified energy/speed progress bar, and expandable 8-row **`Materials`** list.
  - Added an interactive **"How to start"** guided walkthrough right inside Simple Mode that steps through motor power, item loading, redstone timing/portal warnings, launch button, and output collection (`C1`/`C2` controllers & hoppers underneath) while smoothly flying the 3D camera (`300ms` ease) to each component.
  - Added an inline **`Settings`** drawer in Simple Mode (`Balanced`, `Compact`, `Fast`, `Low cost` layout presets, 1-click **`Auto` / `Manual`** Plug-and-Play Auto-Redstone toggle — ON by default on fresh profiles — and direct access to **`Redstone guide`**). Fixed Simple Mode `Custom Speed` targets to build `Switch-Ring` exit layouts matching the single-input formula.
  - Upgraded **Advanced Mode** with the same clickable 3D & 2D minimap callout labels (anti-overlap placement; clicking a minimap label flies the 3D camera without painting blocks), **`Fit` / `C1` / `C2` / `S` / `SW` / `X`** quick-focus bar with automatic disabled state for unavailable points, and a persistent **`Advanced` / `‹ Simple`** header toggle (`ClientPreferences`).

- **End Portal & Nether Portal Head-On Collisions (`AcceleratorConfig`, `AcceleratorDesigner`, `AcceleratorWorkbench`, `AcceleratorTargetPickerScreen`, `AcceleratorAutoDesignScreen`, `AcceleratorRedstoneScreen`)**:
  - Switched `END_PORTAL` and `NETHER_PORTAL` from `Switch-Ring Exit Beam` (`SINGLE_BEAM_SWITCH`) to **2-controller head-on collisions (`AUTO_DELAYED` / `DELAYED_COLLIDER`)** measured in **`J`**, displaying **`Ender Pearl + Ender Pearl`** and **`Fire Charge + Fire Charge`** input icons in the Target Picker, main Target hover tooltip, and Redstone Setup Assistant.
  - Enforced Oritech's strict `>` threshold checks (`collisionEnergy > endPortalRequiredSpeed`, `collisionEnergy > netherPortalRequiredSpeed`, `particleSpeed > blackHoleRequiredSpeed`), automatically targeting `threshold + 1` (e.g., `10,001 J` default End Portal and **`15,001 J` (`Lv. 15`) in FTB Evolution 2** where `endPortalRequiredSpeed = 15000`, preventing `10,000 J` / `Lv. 14` under-energy collisions).
  - Replaced output-hopper instructions on portal goals with explicit in-ring portal spawn & block-conversion warnings (`~8`-block End Stone/Chorus radius for End Portal, `~12`-block Netherrack/Fire radius for Nether Portal).
- **Black Hole Active-Portal Guidance**:
  - Updated Target Picker, main tooltip, and Redstone Assistant for `BLACK_HOLE` (`> 15,000 m/s` -> `15,001+ m/s`, `Switch Ring`) to clearly state that the exiting beam must hit an **active (lit) Nether or End Portal block** (unlit frames do not trigger) placed `12+` blocks outside `SW` due to the power-10 explosion.
- **Full Custom Modpack & High-Energy (`> 15,001 J` .. `100,000 J`) Recipe Support (`ServerConfigReader`, `AcceleratorSimulation`, `AcceleratorDesigner`, `AcceleratorRedstoneGuide`, `AcceleratorWorkbench`)**:
  - Fixed `AcceleratorSimulation` quantized Comparator mode to trigger honestly at Oritech's `Lv. 15` hardware ceiling (`15,001 m/s`) instead of pretending the sensor waited for `> 15,001 J` targets, and added calibrated **post-filter delay repeater chains** in Plug-and-Play Auto-Redstone (plus exact `4`-tick repeater counts in the Redstone Assistant) so custom modpack recipes from `15,002 J` up to `100,000 J` work out of the box without derailing.
  - Hardened `ServerConfigReader.extractCollisionRecipes` against malformed recipes (`itemInputs.size() != 2`, non-empty `fluidInput`, or throwing third-party custom ingredients/unbound tags), relaxed `AcceleratorConfig.isValid()` to accept valid `0` Oritech config bounds, omitted `Integer.MAX_VALUE`-disabled special goals cleanly, preserved active custom `selectedRecipeId` across live `/reload`, and displayed `×N` output counts on multi-output custom recipes.
  - Preserved NeoForge network protocol `"1.1.0"` for seamless compatibility with `1.1.0` servers (e.g., `FTB Evolution 2`).

## 1.1.0 — Particle Accelerator Simulator, Plug-and-Play Auto-Redstone, Redstone Assistant & Universal Verification

Just Enough Oritech by **NiceClown**.

Version **1.1.0** introduces a complete **Particle Accelerator Simulator, Flexible Delay-Safe Auto-Designer with Plug-and-Play Vanilla Auto-Redstone, Interactive Redstone Setup Assistant, Planar Pan-First 3D Camera, Exact-Angle 3D Printer & Auto-Orienting Ghost Projection** suite alongside a major architectural upgrade to **universal Java 25 `ClassFile` method-level physics verification** with a non-blocking soft `UNVERIFIED` mode.

### Universal Method-Level Physics Verification & Soft `UNVERIFIED` Mode

- **Normalized method-level bytecode hashing (`PhysicsCompatibility`)**: replaced whole-class SHA-256 hashing with Java 25 `java.lang.classfile.ClassFile` symbolic instruction normalization across only the actual physics methods (`13` Reactor methods, `19` Accelerator methods). Constant-pool renumbering, line numbers, debug tables, and changes to non-physics methods (`init()`, GUI packets, sounds, NBT) no longer break compatibility — Reactor physics hashes are now identical across `2.0.0-exp12` through `2.0.0-exp17` and future bugfix builds.
- **Soft amber `UNVERIFIED` mode (`ServerConfigReader`, `ClientRuntimeConfig`, `SimulatorWidget`, `AcceleratorSimulatorWidget`)**: when Oritech's config fields, blocks, recipes, and API methods are intact and only a physics method's bytecode differs from tested builds, JEO now shows an amber **`Unverified (<version>)`** badge with a hover explanation while keeping simulation, Auto-Design, Blueprints, and the 3D Printer active using live server configs. Red blocking `INCOMPATIBLE` is reserved strictly for missing/broken APIs, invalid configs, or missing blocks/recipes.

### Full Particle Accelerator Suite

- **JEI Particle Accelerator Simulator & Planar Pan-First 3D Camera (`JEIPlugin`, `AcceleratorWorkbench`, `AcceleratorSimulatorWidget`, `AssemblyPreview`)**:
  - Dedicated **Oritech Accelerator** JEI category registered on all 5 accelerator blocks (`particle_accelerator`, `accelerator_ring`, `accelerator_motor`, `accelerator_sensor`, `tachyon_absorber`), plus a 1-click **`[Accelerator ›]` / `[‹ Reactor]`** header switcher between both simulators.
  - **3-column simulator layout** mirroring the Nuclear Reactor simulator: Left high-contrast 2D pan/zoom vector track editor (mirror symmetry `Off`/`X`/`Z`/`4×`, 32-step Undo/Redo, MMB eyedropper/pan); Center tall, high-clarity **3D Accelerator Assembly** scene angled at a **`36°` top-down planar tilt** with `1:1` cursor-locked planar pan on **`LMB` drag**, 3D orbit on **`Shift + LMB` / `MMB`**, wheel zoom, `RMB` reset, **Quick-Focus POI bar (`Fit`, `C1`, `C2`, `S`, `SW`)**, studio face-normal shading on custom Oritech bent-ring/motor models, toggleable 3D particle beam guide & live orbiting 3D particle packets; Right **Target Picker**, **`Redstone`** assistant trigger, playback controls (`1x`/`4x`/`12x`), and single-column Telemetry Summary / scrollable Block Material list.
  - **Scrollable, searchable Recipe & Target Picker Table (`AcceleratorTargetPickerScreen`)**: replaces `<` / `>` arrow cycling in both the JEI Simulator and Auto-Designer with a modal table displaying all synced `oritech:particle_collision` server recipes (Output icon + name, Input A + Input B icons with tag cycling, required `J`, recipe ID tooltip, `[All]`/`[Items]` tabs, live search box, mouse-wheel + draggable scrollbar — ready for modpacks adding dozens or hundreds of custom recipes) alongside Nether Portal, End Portal, Black Hole, and Custom Speed goals.
- **Exact Oritech Particle Physics, `0.05 s/tick` Ramp Timing & Realistic `12`-Tick Redstone Propagation (`AcceleratorConfig`, `AcceleratorSimulation`, `ServerConfigReader`, `ReactorConfigPayload`)**:
  - Syncs all 10 `[particleAccelerator]` & black-hole server config values, probes `bendTripleMin` (`3·min + max` on `exp17+` vs `a + b` on `exp12–16`), and discovers all `oritech:particle_collision` server recipes (`500 J` – `15,000 J`) via `ItemStackTemplate`.
  - Exact replica of `AcceleratorParticleLogic`: Lap-1 `maxGateDist = 2.0`, 45° bent rings, redstone switch rings (unpowered/powered/auto-eject), motor RF cost & buffer checks, opposing outer-CCW vs inner-CW head-on collisions, and tachyon collector absorption.
  - Models real `AcceleratorSensorBlockEntity` `15`-level comparator quantization (`Lv. 14` = `> 10,000 m/s`, `Lv. 15` = `> 15,000 m/s`) and vanilla comparator + repeater propagation delay (`12` ticks) alongside real `0.05 s/tick` startup physics so high-energy colliders (`Heavy Core 8,000 J`, `Elytra 10,000 J`, `Nether Star 15,000 J`) never overshoot and derail (`EXITED_FAST`) in real worlds, with explicit physics-floor diagnostics whenever a requested sub-second ramp time is physically impossible on standard Oritech configs.
- **Co-Located `C1` / `C2` / `Sensor` Control Station & Plug-and-Play Vanilla Auto-Redstone (`AcceleratorDesigner`, `AcceleratorAutoDesignScreen`, `AcceleratorParts`, `PlacementStates`, `PrinterEntity`)**:
  - Supports **Collision Recipes**, **Black Hole (`15,000 m/s`)**, **End Portal (`10,000 m/s`)**, **Nether Portal (`5,000 m/s`)**, and **Custom Speed (`1–50,000 m/s`)** with configurable **Max Ramp Time (seconds)**, **Max Cycles / Laps**, **Max Motors**, **Max Footprint (`7–128`)**, **Injection Topology** (`Single-Ring Delayed Collider`, `Simultaneous Dual-Launch`, `Switch-Ring Exit Beam`), **Optimization Priority** (`Balanced`, `Compact`, `Fastest Ramp`, `Low Cost`), plus optional **Speed Sensor** and **Tachyon Collectors**. Automatically adds diagonal guide motors for `D >= 3` and verifies every candidate through `AcceleratorSimulation`.
  - Co-locates **`C1`**, **`C2`**, and the **Speed Sensor (`S`)** adjacent on the south straight to eliminate long-wire repeater lag.
  - Optional **`✓ Auto-Redstone (Plug & Play)`** toggle in Auto-Design embeds a complete calibrated vanilla redstone circuit (`Droppers` facing `DOWN` into `C1`/`C2`, `Stone Button` on `C1`, `Comparator` reading `S`, chordless `N`-dust threshold line routed `>= 2` blocks away from `45°` bent rings, and parity-matched `1`-Repeater trigger) directly into Blueprints, 2D/3D Previews, `Blocks` BOM, multi-layer World Ghost Projections (`V` layer slicing + manual auto-orientation), and the **Reactor 3D Printer** (support-safe ascending-`Y` build and reverse dismantle order).
- **Interactive Redstone Setup Assistant (`AcceleratorRedstoneScreen`, `AcceleratorRedstoneGuide`, `ClientPreferences`)**:
  - Accessible via the **`Redstone`** button in the simulator, with persistent **`Detailed`** and **`Compact`** window modes, **`Filter: Dust`** vs **`Filter: No Dust`** (`Comparator Subtract`) tabs, a `15`-level Speed Sensor comparator reference table, plain-language step-by-step wiring instructions for players unfamiliar with vanilla comparator strength, and a dedicated **Redstone Delay & Routing Warning** explaining exponential speed overshoot during repeater delays and why redstone lines must stay `>= 2` blocks clear of `45°` corner rings.
- **Automatic Orientation Solver, Exact-Angle 3D Printer & Manual Ghost Auto-Orient (`AcceleratorOrientationSolver`, `BuildableLayout`, `PlacementStates`, `GhostOrientRequest`, `PrinterEntity`, `ProjectionController`)**:
  - Solves all 8 45° bent-ring cases, straight rings, 3-way switch rings, perpendicular motor/sensor tubes, outer/inner controller facings, tachyon collector directions, and vanilla redstone component orientations (`dropper`, `comparator`, `repeater`, `stone_button`) across all rotations and mirrors.
  - **3D Printer** prints full accelerators (including Plug-and-Play Auto-Redstone layers) with exact `facing`/`bent`/`redstone_state` (zero manual right-clicking), fixes wrong-angle blocks in place at zero item cost, and clears Oritech's static `AcceleratorParticleLogic` gate cache automatically.
  - **Manual Ghost-Placement Auto-Orient**: while an accelerator ghost projection is locked in the world, manually placing rings/motors/sensors/controllers/redstone components onto matching ghost cells automatically applies the ghost's exact angle and bend on the server (`GhostOrientRequest`) and refreshes Oritech's gate cache.
- **Accelerator World Scanner & Built-in Presets (`AcceleratorWorldScanner`, `BlueprintLibrary`, `ReactorBlueprintItem`)**:
  - `Shift + RMB` any accelerator block with a Blueprint (or click **Scan** in JEI) to scan built accelerators into blueprints; includes 4 built-in presets (`Compact 500J Collider`, `Balanced 2500J Collider`, `High-Energy 5000J Collider`, `Black Hole 15000 Ejector`). Full backward compatibility with `1.0.x` Reactor blueprints (`blueprints.json` & world items).

### Verification

- **203 / 203** JUnit 5 tests passing (`0` failures), including Java 25 `ClassFile` method-level hashing parity on real `exp12` & `exp17` JARs, synthetic physics vs non-physics mutation tests, all 8 bent-ring angles across all 8 rotations/mirrors, co-located `C1`/`C2`/`S` delay-safe simulation (`12`-tick comparator quantization & repeater propagation), Plug-and-Play vanilla redstone geometry & ascending-`Y` 3D Printer ordering, Redstone Setup Assistant & planar 3D camera regressions, modpack-scale (150-recipe) target picker filtering, `1.0.x` JSON backward compatibility, and EN/RU localization parity.
- **Live end-to-end verification** in isolated Minecraft `26.1.2` + `Oritech 2.0.0-exp17` (`0` JEO log errors/warnings): verified `VERIFIED` status for both Reactor & Accelerator, 11 synced collision recipes, scrollable recipe table search/filtering, live manual ghost-placement auto-orient (`bent=2, facing=west`), 3D-printed octagonal `500 J` collider (`22/22` exact blockstates, `0` derailments up to `511 m/s`, real Oritech head-on collision crafting `minecraft:diamond`), **3D-printed `37×34×3` (`127`-block) Plug-and-Play Auto-Redstone `10,000 J` Elytra collider (`127/127` exact blockstates printed, `11,050 m/s` peak speed, successful head-on collision crafting `minecraft:elytra` in the `C1` controller slot from a single button press)**, `AcceleratorWorldScanner` round-trip, and Reactor `512 == 512 RF/t` parity regression.

## 1.0.3 — Oritech `2.0.0-exp17` Compatibility Update

Just Enough Oritech by **NiceClown**.

Version **1.0.3** adds verified compatibility for **Oritech `2.0.0-exp17`** while keeping full backward compatibility with **`2.0.0-exp12`–`2.0.0-exp16`**.

- **Oritech `2.0.0-exp17` physics fingerprint support (`PhysicsCompatibility`, `ClientRuntimeConfig`)**: Oritech `2.0.0-exp17` fixed a cached component rebuild bug inside `NuclearReactorControllerBlockEntity.init()`, which changed that class's SHA-256 hash without changing any reactor physics (`serverTick`, `rebuildSimulation`, `expandWall`, pulse/heat/cooling formulas, config fields, fuel recipes, and coolant tags remain identical). `PhysicsCompatibility` now accepts both verified `NuclearReactorControllerBlockEntity.class` SHA-256 hashes (`exp12–exp16` and `exp17`) while still enforcing all 14 reactor classes strictly.
- **Verification**: `170` executed JUnit 5 tests (`21` suites, `0` failures) including real `oritech-2.0.0-exp17.jar` schema/asset/fingerprint checks + live MC `26.1.2` / NeoForge / JEI / Jade / Oritech `2.0.0-exp17` end-to-end run (`22/22` checks passed, `0` JEO errors, exact `512 == 512 RF/t` and `peakHeat = 6` live parity, 3D Printer build & World Scanner round-trip verified).

## 1.0.2 — Automatic 14-Hash Oritech Verification & FTB Evolution 2 (`exp16`) Polish

Just Enough Oritech by **NiceClown**.

Version **1.0.2** replaces the hardcoded Oritech version-string badge check with automatic cryptographic verification against all 14 reactor physics class SHA-256 hashes, adds full verification for **Oritech `2.0.0-exp16`** and **FTB Evolution 2 `v1.12.0`** (441 mods), and fixes a cross-server Auto-Layout resize edge case.

- **Automatic 14-class SHA-256 compatibility badge (`ClientRuntimeConfig`, `SimulatorWidget`)**: removed the hardcoded `VERIFIED_VERSIONS` string allowlist (`exp12`/`exp14`) and redundant `UNVERIFIED` alert state. Any Oritech build whose server snapshot passes all **14/14** `PhysicsCompatibility` reactor `.class` SHA-256 fingerprints, all 10 config parameters, required blocks, fuel recipes, and coolant tags now automatically displays a green verified version badge (e.g. `2.0.0-exp16` and future compatible `exp17+` builds) while immediately blocking simulation (`INCOMPATIBLE`) if reactor bytecode ever changes.
- **Auto-Layout oversized-start clamp (`ReactorDesigner`)**: when switching from a larger-limit server (e.g. default `maxSize = 64`) to a smaller-limit modpack server (e.g. **FTB Evolution 2** `maxSize = 14`), running Auto-Layout with **Resize to reach target** enabled now clamps the oversized starting dimensions to the active server's `maxSize` instead of returning empty (strict rejection is preserved when resize is disabled).
- **Performance & Modpack Comparison Docs ([`TESTING.md`](TESTING.md))**: added full Default Oritech vs. **FTB Evolution 2 `v1.12.0`** (`Oritech 2.0.0-exp16`, NeoForge `26.1.2.130`, 441 mods) verification benchmarks and 5 synchronized side-by-side comparison GIFs confirming exact 1:1 live RF/t and heat parity (`1,024 == 1,024 RF/t` Default, `304 == 304 RF/t` FTB2, 0 JEO log errors).

## 1.0.1 — Layer Slice Ghosts, In-Hand Blueprints, Editor QoL & Printer ETA

Just Enough Oritech by **NiceClown**.

Version **1.0.1** focuses on everyday building and reactor-editing ergonomics: layer-by-layer world ghost slicing, direct in-hand **Reactor Blueprint** actions and Shift stats tooltips, middle-click eyedropper / Undo-Redo / mirror symmetry brushing in the JEI simulator, and live build speed + ETA readouts in both the 3D Printer GUI and Jade HUD.

- **Layer-by-layer world ghost slicing (`ProjectionController`)**: press **`V`** (`key.just_enough_oritech.projection_layer`) while a world projection is active to toggle single-layer mode, snapping to the lowest incomplete layer, highlighting the active slice with a horizontal frame, stepping layers via **`[` / `]`** or **`Alt + Mouse Wheel`**, and automatically advancing to the next incomplete layer once the current slice is complete.
- **Right-click Reactor Blueprint in hand & Shift stats tooltip (`ReactorBlueprintItem`, `ProjectionController`)**: right-click a written **Reactor Blueprint** in hand to toggle its world projection directly (anchored or free-aim), **`Shift + RMB`** in air to load it into the simulator and open JEI (keeping `Shift + RMB` on a Reactor Controller for world scanning), and hold **`Shift`** over the item tooltip to view total block count, estimated raw RF/t, and hand-use shortcuts.
- **Core Editor QoL (`Workbench`, `SimulatorWidget`, `ClientBootstrap`)**: added **middle-click (MMB)** block eyedropper, bounded 32-step **Undo / Redo** (`Ctrl+Z` / `Ctrl+Y` / `Ctrl+Shift+Z`), a **Mirror Symmetry Brush** (`Off` / `X` / `Z` / `4×`) with live cyan mirrored drag previews, and **Copy & Paste Pattern Stamp / Tiling** (`Shift+LMB` drag to copy any block pattern, `Ctrl+C` / `Ctrl+V`, `Copy`/`Paste` button, live hover stamp preview, LMB click to stamp once or drag to tile across a region, `RMB`/`Esc` to exit stamp mode).
- **Printer Build Speed & ETA Display (`PrinterControlRequest`, `PrinterScreen`, `JEOJadePlugin`)**: added shared `etaSeconds` / `formatEta` helpers, live `~ETA` inside the 3D Printer progress bar with a hover tooltip showing speed (`blk/t`, `blk/s`) and remaining blocks/ETA, and a matching speed + ETA line in the optional **Jade** HUD (without extra NBT tags).

## 1.0.0 — Oritech UI Redesign, Translucent Ghosts, Blueprint Bench & Mega-Reactors

Just Enough Oritech by **NiceClown**.

Version **1.0.0** completely rebuilds every mod GUI and block texture around Oritech's industrial design language, replaces wireframe-only projections with real translucent Oritech block ghosts, introduces a server-backed Blueprint Drafting Table with your full inventory, unlocks full 360° trackball orbit and wheel zoom in all 3D previews, scales up to 256×256×256 mega-reactors with linear 3D Printer speed scaling, and lets the 3D Printer operate autonomously in any loaded chunk.

### Visual overhaul, 16×16 textures & mixin hardening

- **Unified Oritech industrial UI** (`OritechTheme`, `OritechButton`, `TextViewport`): rebuilt `SimulatorWidget`, `PrinterScreen`, `AutoDesignScreen`, `LayoutToolsScreen`, `BlueprintLibraryScreen`, and `BlueprintBenchScreen` with crisp Oritech panels, dark insets, orange trim, and clean dark-on-light typography without double shadow blur.
- **Crisp 16×16 assets**: replaced all legacy 32×32 textures with pixel-aligned **16×16** assets (`reactor_printer_{front,side,top,bottom}.png` and `reactor_blueprint.png`) and directional blockstates (`north`/`east`/`south`/`west`) so the mod never causes texture shimmer in modpacks.
- **Mixin hardening**: updated `just_enough_oritech.mixins.json` (`JAVA_25`, `overwrites.requireAnnotations = true`) and `KeyboardHandlerMixin` with explicit descriptor targeting and null guards.

### Translucent ghost blocks & interactive JEI simulator

- **Real translucent Oritech ghost blocks in world (`ProjectionController`)**: renders actual baked Oritech block models (`RenderTypes.entityTranslucent`) sorted back-to-front for builds up to 4,096 placements (skipping blocks already placed correctly and highlighting obstructions in red), falling back cleanly to color wireframes (`4,097–12,000`) and outer prisms + controller highlights above `12,000`.
- **Blueprint Drafting Table (`BlueprintBenchMenu`, `BlueprintBenchScreen`)**: clicking **Write Blueprint** in JEI opens a server-backed crafting container with your full 36-slot player inventory, blueprint name editor, world anchor toggle, real **Paper** input slot, and **Reactor Blueprint** result slot (Shift-click crafts one blueprint at a time cleanly in Survival or Creative).
- **Selected Part Icon Slot & Warcraft-3 box selection (`SimulatorWidget`)**: shows the active Oritech block item in an inventory slot between `<` and `>` (click or scroll to cycle) and supports click-and-drag rectangular fill (LMB) and rectangular clear (RMB) on the 5×5 core grid.
- **360° Trackball Orbit, Scroll Zoom & Enhanced 3D Thermal Heatmap (`T°`)**: full quaternion 360° rotation (`LMB` drag), `0.4×–4.0×` mouse-wheel zoom on hover, and `RMB` view reset in all 3D previews (`SimulatorWidget`, `BlueprintBenchScreen`, `PrinterScreen`). Clicking **`T°`** auto-starts simulation if stopped, hides outer casing walls, and draws a continuous green-to-red thermal gradient with translucent glow overlays and peak heat readout.
- **Blueprint Library & World Scanner**: includes 4 verified steady built-in presets (`Starter Passive`, `Balanced Passive`, `Active Ice Core`, and a re-tuned non-overheating `Compact High Output` `7×7×8` design at `49,152 RF/t`), local saved library (`config/just_enough_oritech/blueprints.json`), and a **Scan** world reactor reader (`Shift + right-click` a Reactor Controller or click **Scan** in JEI).

### Autonomous 3D Printer 2.0, Mega-Reactors & Jade HUD

- **No 32-block player radius restriction (`PrinterEntity`)**: the Reactor 3D Printer now builds and dismantles autonomously in any loaded chunk (even while the owner is far away, in another dimension, or offline) using adjacent item storage first and owner `FakePlayer` claim context for land-protection compatibility; if the owner is online in the same dimension, player inventory fallback and Creative mode continue to work at any distance. `SET_ANCHOR` packet range increased to 256 blocks (`PrinterControlRequest`).
- **Linear build/dismantle speed scaling (`≤ 3 minutes` for vanilla `66×66×66` max)**: `PrinterControlRequest.blocksPerTick` scales from `1 block/tick` (`≤ 3,600` blocks) linearly up to **`512 blocks/tick`** — a maximum vanilla `66×66×66` reactor (`287,496` blocks) runs at **`80 blocks/tick`** and completes within **3 minutes**.
- **Mega-reactor support up to `256×256×256`**: raised `PrinterLayout.LIMIT` and `ReactorDesigner.growthLimit` from `64` to `256`, packed `PrinterMenu` progress/total `DataSlot`s to 32-bit, switched `ReactorLayout.blockCounts()` to `long`, and made 3D UI previews `O(surface)`. *(Note: Oritech's own server config `config/oritech-common.toml` defaults `maxSize = 66` (`64` interior), so servers wanting world reactors larger than `66` must raise `maxSize` there.)*
- **Keep screen open on world projection**: toggling **Show proj.** inside `PrinterScreen` keeps the GUI open.
- **Redstone modes, Reverse Dismantle, Comparator & Jade HUD**: added 3 redstone modes (`RS: High` / `RS: Low` / `RS: On`), reverse **Dismantle** mode returning blocks to adjacent storage/owner, `0..15` comparator output, clickable JEI recipe lookups in Missing Materials, and optional **Jade** HUD integration (`JEOJadePlugin`).

### Verification

- **162 / 162** JUnit 5 tests passing across 19 test suites (including 100M+ RF/t mega-reactor simulation, all 4 built-in presets reaching `STEADY` under both Default and FTB configs, linear printer speed scaling, blueprint bench codecs, and 32-bit `PrinterMenu`).
- End-to-end verified in live MC `26.1.2` clients with `0` mod/Mixin/Jade errors across:
  - Standalone Oritech `2.0.0-exp12` (**87 / 87** checks),
  - **All the Mods 11** (**301 mods**, Sodium/Iris/Jade, Oritech `exp12`, **68 / 68** checks),
  - **FTB Evolution 2** (**437 mods**, Jade/`oritechthings`/`applied_oritech`, Oritech `exp14`, **68 / 68** checks).
  All three E2E runs verified remote autonomous printing at **48 blocks** distance, live world Nuclear Reactor Controller activation, and complete block recovery on Dismantle.

## 0.6.0 — Reactor Blueprints and 3D Printer overhaul

Just Enough Oritech by **NiceClown**.

This release overhauls the Reactor 3D Printer workflow around physical **Reactor Blueprint** items, adds a floating Blueprint Card to the JEI Reactor Simulator, supports both pre-anchored and auto-placed projections, and brings full orientation and positioning controls directly into the 3D Printer GUI.

### Reactor Blueprint item and JEI Blueprint Card

- **Added the Reactor Blueprint item (`just_enough_oritech:reactor_blueprint`)**: stores the reactor layout, energy port count, and optional world anchor (coordinates, dimension, rotation, and mirror state), with custom item artwork and a detailed tooltip showing core dimensions, block count, and placement mode.
- **Floating Blueprint Card in the JEI Reactor Simulator**: appears neatly beside the simulator panel with a Paper input slot, a write arrow (`→`), a Blueprint output slot, and quick world-anchor controls (`Set in world` / `Clear`).
- **Paper-to-Blueprint writing**: place vanilla Paper in the input slot (consumed in Survival, free in Creative) and click the write arrow to generate a Reactor Blueprint for the current design.

### Two-path 3D Printer workflow

- **Path 1 — Pre-anchored in world**: lock a world projection (`Y`) before writing the blueprint to embed its exact world coordinates and rotation. Inserting that blueprint into a 3D Printer binds the saved placement immediately.
- **Path 2 — Auto-placed above printer**: insert an unanchored blueprint straight into a 3D Printer's blueprint slot and the printer automatically positions the projection flush above its **Top** face (falling back to other faces if needed).
- **Physical Blueprint Slot**: the 3D Printer now uses a dedicated blueprint slot (supports Shift-clicking, persists with the block entity, drops the blueprint when the printer is broken, and cleanly clears the active job when removed while keeping already-placed blocks).

### Full in-GUI 3D Printer controls

- **Attach Side selector**: snap the build flush against any face of the printer (`Top`, `Bottom`, `North`, `South`, `East`, `West`) or keep `Anchored` coordinates.
- **Full orientation controls**: rotate 90° counterclockwise/clockwise (`↺` / `↻`) and mirror across X or Z (`Flip X` / `Flip Z`) with automatic Nuclear Reactor Controller facing updates (full 8-way rotation and mirror symmetry).
- **Axis nudging, world aiming and preview**: nudge offsets along `X`, `Y`, and `Z` (`±1` click, `±10` with Shift, `±50` with Ctrl), re-aim in the world (`Aim in world`), toggle the world hologram (`Show proj.` / `Hide proj.`), reset offsets (`Reset pos`), or restart build progress (`Reset prog.`).
- **3D preview and localization polish**: added live orientation and controller-facing badges to the interactive 3D preview and updated both English (`en_us`) and Russian (`ru_ru`) translations with crisp, non-clipping labels.

### Network and compatibility

- Network protocol updated to **`0.6.0`** (`WriteBlueprintRequest` and `PrinterControlRequest` replace legacy `PrintRequest`). Both client and server must update to `0.6.0`.
- Minecraft **26.1.2**, NeoForge **26.1.2.109+**, Java **25**.
- Verified with Oritech **2.0.0-exp12** and **2.0.0-exp14**; JEI **29.53.0.115** verified.

### Tests and modpack verification

- **152/152** automated JUnit 5 tests pass across 17 suites (blueprint codecs, rotation/mirror symmetry, packet validation, printer state machine, UI bounds, and resource/translation parity).
- Verified end-to-end in live clients (`44/44` assertions, 0 mod errors/warnings) across standalone Oritech `2.0.0-exp12`, **All the Mods 11** (301 pack mods, `Oritech 2.0.0-exp12`), and **FTB Evolution 2** (437 pack mods, `Oritech 2.0.0-exp14` + `oritechthings` + `applied_oritech`, including live Nuclear Reactor Controller activation and FTB Chunks claim-protection checks).

## 0.5.6 — Oritech maxSize, FTB recipe and hardening fix release

Just Enough Oritech by **NiceClown**.

This release fixes the Oritech `maxSize` outer-vs-interior off-by-2 bug, makes the Reactor Printer craftable in FTB Evolution 2 via `#c:ingots/steel`, adds the missing Layout button tooltip translation, and hardens simulation, printer, network and client edge cases. 0.5.6 supersedes 0.5.5.

### Oritech compatibility and recipes

- **Fixed `maxSize` off-by-2 limit (`ServerConfigReader`, `ReactorConfig`, `ReactorDesigner`, `PrinterLayout`)**: Oritech's `NuclearReactorControllerBlockEntity.expandWall` treats `OritechConfig.maxSize` as the **outer** multiblock span (`maxInterior = maxSize - 2`). The server config reader now converts `maxSize` to the true interior limit (**64** in default/ATM11 instead of 66; **14** in FTB Evolution 2 instead of 16), preventing `reactor_edge_invalid` failures on max-size builds.
- **Fixed Reactor Printer recipe in FTB Evolution 2**: replaced hardcoded `oritech:steel_ingot` with `#c:ingots/steel` in `reactor_printer.json` so unified steel ingots (such as `ftbmaterials:steel_ingot`) work seamlessly.
- **Hardened server config & compatibility checks**: deterministic sorted fuel discovery, `Items.AIR` filtering, non-public/anonymous `Recipe<?>` support for KubeJS/modded recipes, strict `int` range checks, `PhysicsCompatibility` classloader fallback + `LinkageError` handling, and symmetric `4096` collection bounds in `ReactorConfigPayload`.

### Client, printer and simulation fixes

- Added the missing `gui.just_enough_oritech.control.layout_tools` translation key in `en_us.json` and `ru_ru.json`, and updated `physics_changed` messaging for verified `exp12`/`exp14` builds.
- `ProjectionController`: drain stale queued key clicks on `begin()`, guard `previewPrinter()` when no level is loaded, and null-guard world access.
- `AutoDesignScreen`, `SimulatorWidget`, `LayoutToolsScreen`, `TextViewport`: guarded NPE on null results, cancelled in-flight searches in `removed()`, fixed off-by-one block list hover tooltip, null-checked clipboard access, and routed `LayoutToolsScreen` labels through `TextViewport` to prevent overflow in Russian/narrow scales.
- `ReactorSimulation`, `ReactorInputs`, `ReactorParts`, `ReactorLayout`, `ReactorDesigner`, `PrinterEntity`, `PrinterLayout`, `BuildInspection`, `JEIPlugin`: guarded `ventRelativeRate <= 0` division, malformed snapshot IDs, `humanize()` empty segments, null owners/empty Transfer API resources, `BuildInspection` scan overflow, and null registry keys.

### Tests and pack verification

- Expanded automated suite from 27 to **148 passing JUnit 5 tests** across 17 suites (sim, multi-version Oritech `exp12`/`exp14`/legacy `1.2.x` compatibility, network codecs, printer layout/inspection, client lifecycle/widgets, and resource/lang/recipe validation).
- Verified with PIT 1.30.2 (`STRONGER`, 15 mutators) mutation testing on Java 25 (`ReactorLayout` 96.3%, `ReactorSimulation` 94.6%, `PrinterLayout` 90.0%, `ReactorConfigPayload` 90.3%, `ClientRuntimeConfig` & `DesignGuard` 100%).
- Verified live in isolated **ATM11** (302 mods, `oritech-2.0.0-exp12`) and **FTB Evolution 2** (439 mods, `oritech-2.0.0-exp14` + `oritechthings` + `applied_oritech`): 0 errors/warnings, live 20-tick RF/t and per-cell heat equivalence against Oritech's controller, live `14` vs `15` max-size boundary check, and live `#c:ingots/steel` crafting with `ftbmaterials:steel_ingot`.

### Compatibility

- Minecraft **26.1.2**, NeoForge **26.1.2.109+**, Java **25**.
- Oritech **2.0.0-exp12** and **2.0.0-exp14**; JEI **29.53.0.115** verified.
- Client and server both need the mod.

## 0.5.5 — keybind and in-pack UI fix release

Just Enough Oritech by **NiceClown**.

This release changes the simulator shortcut to **K**, migrates the old **J** binding once, and includes the 0.5.4 layout tools and input-routing work. 0.5.5 supersedes 0.5.3 and the local 0.5.4 build.

### Keybind

- The default **Open reactor simulator** key is now **K** instead of **J**. J collided with JourneyMap, ToastControl, Witchery, Advanced AE and other mods in large packs.
- Existing profiles with the old J binding are migrated once to K and saved. Custom player bindings other than J are left untouched.
- README and the in-game key category now refer to K.

### Simulator and layout tools

- Mouse input is routed to the visible simulator controls before JEI uses it for recipe navigation. The core editor, wheel panning and material scrollbar use the rendered viewport.
- Added the **Layout** screen: exact core dimensions and port count, repeating the core along both horizontal axes, adding or trimming rows and columns, and copying or pasting blueprints as JSON.
- Layout changes are validated against the server's block limit and the maximum number of energy ports. Replacing the core requires confirmation.
- The simulator continues to use the server's Oritech configuration and recipes; no client-side config values are used.

### Tests and pack verification

- Added a regression test for `ReactorLayout.tile()`: it checks both axes, the repeated cell pattern, and rejection of zero or oversized copy counts.
- **27 automated tests** pass, including planner targets from 10 to 1,000,000 RF/t, layout tiling, client lifecycle and the simulation stability detector.
- The full planner matrix was re-run on 0.5.5: **72/72** combinations of 3 risk modes, 3 cooling modes and 8 targets from 10 to 100,000,000 RF/t returned a safe `STEADY` design.
- ATM11 and FTB Evolution 2 were re-tested in fresh isolated copies with the real client and JEI. Buttons were clicked through the actual screen input path. Both packs passed; ATM11 reached 100,000 RF/t with a 7×7×8 core, FTB Evolution 2 reached 51,072 RF/t with an 8×8×8 core.

### Compatibility

- Minecraft **26.1.2**, NeoForge **26.1.2.109+**, Java **25**.
- Oritech **2.0.0-exp12** and **2.0.0-exp14**; JEI **29.53.0.115** verified.
- Client and server both need the mod.

## 0.5.4

Just Enough Oritech by **NiceClown**.

- Route mouse input to the visible reactor simulator controls before JEI can consume it for recipe navigation. The editor, wheel panning, and material scrollbar use the rendered viewport.
- Added a layout tools screen for exact core dimensions and port counts, repeating patterns along both axes, adding or trimming rows and columns, and sharing blueprints as JSON.
- The simulator continues to use the server's Oritech configuration and recipes.

## 0.5.3 — planner and client lifecycle fix release

Just Enough Oritech by **NiceClown**.

This release fixes the remaining v0.5.2 planner review findings, hardens the auto-design screen against stale and disconnected state, and updates server data after a datapack reload. 0.5.3 supersedes 0.5.2.

### Auto planner

- **Height growth is no longer blocked by the shared seen set.** Duplicate checks made before a height adjustment now use a per-search local set at the starting height, and a candidate enters the shared set only after its final height is known. A 3×3×3 start can grow to 3×3×4 or taller instead of jumping straight to a wider footprint.
- **Cooling can pay for reflectors.** Local search may replace EMPTY, vent, pipe or absorber cells around cold rods with reflectors. Combined moves place a vent or absorber over EMPTY, pipe or reflector cells, and in AUTO and WITH_ICE modes an absorber may replace a vent.
- **Hot and cold moves are considered together.** A hot group no longer suppresses cold upgrades, reflector swaps or paired cooling-and-upgrade moves in the same local-search iteration; the simulation still accepts or rejects each candidate. Economy moves also run when the target is exactly met, while a move that drops below the target still loses. The need-more phase no longer tries a losing lone reflector-to-cooler replacement.
- **Refinement seeds are fully independent.** Each Top-K seed gets a private seen set and starts from its own height-refined design, so mutations of one seed cannot prevent another seed from running.
- **Cheaper duplicate checks.** The layout key is computed once per candidate when the height is unchanged. Square footprints skip transposed pitch pairs, hot rod groups use their hottest cell, and an expired deadline is checked before refinement and local search.

### Client lifecycle

- Editing the target, risk, cooling mode or rod set after a completed search now clears and disables both apply buttons, so a normal click cannot dereference a removed result.
- Completed results remember the workbench revision and server snapshot they were produced for. Applying a safe result or confirming a risky one re-checks both, including after the confirmation screen, and refuses a stale result.
- Client runtime settings and the workbench reset on disconnect. A new server snapshot with equal values is validated again after the connection state changes, so joining another server cannot keep stale capabilities.
- The server re-sends reactor settings, fuel recipes and coolant tags to connected clients after a datapack reload; the client invalidates results computed from the previous snapshot.

### Tests

- Added planner phase regressions for height growth from the original cube, local search on a filled grid, near-limit cooling versus cold-group upgrades, surplus and exact-target economy moves, independent Top-K seed starts, and a budget-cutoff candidate that must not enter the shared seen set.
- Added client lifecycle regressions for disconnect cleanup, a revalidated reload snapshot, unreachable-server state, workbench invalidation, and result guards following blueprint and snapshot changes.
- The isolated client smoke starts Minecraft 26.1.2 with JEI, Oritech and the packaged addon, opens the JEI simulator, runs real auto-design searches, verifies that editing invalidates the completed result, triggers an integrated-server datapack reload, confirms that the held result is refused as stale, and applies a freshly recomputed result.

### Compatibility

- Minecraft **26.1.2**, NeoForge **26.1.2.109**, Java **25**.
- Supports Oritech **2.0.0-exp12** and **2.0.0-exp14**; the packaged release was client-smoke tested with Oritech **2.0.0-exp12** and JEI **29.53.0.115**.
- Client and server both need the mod.

## 0.5.2 — test fix release

Just Enough Oritech by **NiceClown**.

This release fixes the second planner review (the v0.5.1 findings) and adds regressions for the refined cooling and resize paths. 0.5.2 supersedes 0.5.1.

### Top-K refinement

- **Every refinement seed is independent.** Each seed now gets a fresh search with `best = null` and `danger = null`. The seed is first simulated with its own height policy, then `refineBest` mutates that seed's local winner. Previously the global winner was injected as the baseline, so after the first mutation seeds #2–#5 were silently refining seed #1 again.
- Results from every seed are merged into the global winner with the normal `better(...)` comparator for both stable and dangerous candidates.
- **Refinement budget is a pool.** A single `REFINE_BUDGET` is split through `child()` / `absorb()`, so a fast seed returns its unused budget to the next seed. The loop also stops when the pool reports the deadline or cancellation.

### Cooling and search

- **One-absorber-side patterns fixed.** Absorbers are now placed perpendicular to the pipe channels. With `verticalChannels == true` pipes run on Z and absorbers on X; with `false` pipes run on X and absorbers on Z. The previous argument placed both on the same axis, so no absorber was ever placed and the pattern degenerated to a passive vent-only layout.
- **Stretched initial layouts skip the fixed phase.** When resizing is enabled and the starting reactor is not balanced, the fixed search is skipped entirely. This saves the fixed budget and keeps stretched candidates out of the top-K shortlist, so they cannot win later on raw export.
- **Goal-driven local search.** The hard “75% heat” split was replaced with an optimisation goal:
  - when more power, a target shortfall or resizing is in play, cold rod groups are upgraded, reflectors are added and combined “upgrade + adjacent vent/absorber” moves are tried while the peak is below the risk limit;
  - when the heat ceiling is reached, pipes/reflectors are replaced with vents or absorbers to create headroom;
  - when a positive target is already exceeded, the hottest groups are downgraded and spare reflectors are removed to save fuel, blocks and heat.
- Removed the dead `EMPTY → vent/absorber` local moves. Cooling upgrades now replace `PIPE` or `REFLECTOR` cells, or are combined with a rod upgrade, so they do not lose immediately on block count.
- Combined moves allow the extra cooler to be paid for by a higher per-layer output or a lower refined height.

### Deduplication and height

- The `LayoutKey` set is shared between the fixed and growth phases, and a separate set is shared by all top-K refinement seeds.
- Duplicate checks now happen twice: an early 2D check before simulation, and a final key check after height adjustment. Seeds with different starting heights that converge to the same final layout are skipped correctly.
- Added a comment documenting the deliberate transposed-layout canonicalisation trade-off: rotations are deduplicated for speed, but the simulation's `HashMap` iteration order can differ by a few edge ticks.

### Tests

- Added `oneAbsorberSidePlacesAbsorbersPerpendicularToPipes`, checking both channel orientations.
- Added `resizesStretchedLayoutToBalancedShape`, which starts from a 2×10×10 reactor and verifies a balanced result within the 2:1 limit.
- 13 planner/simulation tests now pass, including 10, 100, 2,000, 10,000 and 1,000,000 RF/t targets.

### Compatibility

- Minecraft **26.1.2**, NeoForge **26.1.2.109**, Java **25**.
- Verified with Oritech **2.0.0-exp12** and **2.0.0-exp14**.
- Client and server both need the mod.

## 0.5.1 — test fix release

Just Enough Oritech by **NiceClown**.

This test release fixes the issues found in the 0.5.0 planner review. It focuses on correctness, search quality and the stability detector. 0.5.1 supersedes 0.5.0; the first test release is kept for history.

### Reactor simulation

- **Unified stability detector.** Removed the separate passive `steadyTicks >= 200` branch. Passive reactors now use the same full-state cycle detector as reactors with coolant. A fixed point is accepted after 1–2 ticks, and a short safe oscillation (for example a 2-tick vent cycle) is accepted after 2–4 ticks instead of burning the full 3,600-tick limit and being discarded.
- **Risk-aware early stop.** For cautious and balanced modes, the simulation stops as soon as the observed peak heat exceeds the selected risk threshold (65% or 100% of the configured limit). Such a design can never pass the final risk check, so the remaining ticks were wasted.
- **O(1) thermal pre-check.** Before the first tick, the designer now rejects a candidate when:
  - any rod has no adjacent heat pipe, vent or absorber; or
  - the total generated heat per tick is greater than the maximum possible cooling at the selected risk ceiling. The bound counts vent capacity at the ceiling temperature and absorber contacts with rods and heat pipes.
- **Corrected passive coolant value.** Passive designs now report `0.0` coolant per second explicitly, without relying on the removed passive branch.
- **Regression tests.** Added a simulation test that verifies a passive fixed point reaches `STEADY` within a few ticks.

### Auto-layout search

- **Fixed boundary detection.** `replaceRodRing` now uses the bounding box of all rod cells (`minX`, `maxX`, `minZ`, `maxZ`) instead of requiring four rod neighbours. With the auto-layout pitches that condition was impossible, so every rod was treated as a boundary rod and the core pass was dead code.
- **Fixed checkerboard mixing.** Mixed rod types now use the ordinal indices of the unique rod X and Z coordinates, not the world-coordinate parity `(x + z) & 1`. The old code degenerated to a single rod type on odd reactor sizes with even pitches.
- **Atomic pipe-ring refinement.** The refinement pass now builds and tests “first ring = heat pipe, second ring = vent/absorber” as one layout. The intermediate pipe-only layout is no longer simulated and can no longer prevent the second ring from being created. Second-ring cells may also be replaced when they already contain a vent or absorber.
- **Orientation-aware cooling.** Pitch pairs now carry a `verticalChannels` flag. Reflectors, pipes, outer reflectors, outer absorbers and the pipe/reflector axes all swap consistently for transposed pitches such as `{2,1}`, `{3,1}` and `{3,2}`. The previous code always used X for reflectors and Z for pipes, which blocked the only cooling channel on transposed layouts.
- **Centre-line cooling.** Odd-sized reactors now place outer reflectors and absorbers on both sides of a centre-line rod when the cells are empty. Previously `outward == 0` compared the rod with itself, so the centre line always stayed uncooled.
- **Height refinement.** The refinement search now receives the resize state and can lower the reactor height when stronger rods, reflectors or a better cooling ring increase generation per layer. It respects the balanced minimum height and the 2:1 aspect limit instead of keeping the old, unnecessarily tall shape.
- **Candidate deduplication.** Every search phase keeps a canonical `LayoutKey` (dimensions, height and ordered part IDs). Exact duplicates and transposed duplicates are skipped before a new simulation is constructed. Footprints no longer generate both `(side, side + 1)` and `(side + 1, side)`.
- **Per-footprint growth quota.** The growth budget is divided between the remaining footprints, with unused budget returned to the pool. A single large footprint can no longer consume the entire growth phase before the anisotropic or neighbouring sizes are tried.
- **Top-K refinement seeds.** The main search now keeps a small diversified shortlist (up to five candidates, keyed by shape, cooling composition and rod types). Each seed receives a share of the refinement budget, so a candidate that lost on homogeneous rods can still win after a mixed-rod or cooling-ring upgrade.
- **Temperature-guided local search.** The current winner is refined with up to 24 symmetric hill-climb steps using the actual per-cell temperatures:
  - with temperature headroom, the coldest rod groups are upgraded to a stronger rod type or get an adjacent neutron reflector;
  - near the heat limit, the hottest groups are downgraded or get an adjacent vent/absorber in place of an empty, pipe or reflector cell.
- **Corrected mixed-rod metrics.** Fuel demand and rod-block counts are calculated from the final layout, so mixed single/double/quad layouts are compared correctly.

### Build and tests

- Added eleven planner/simulation regression tests covering stable design search, 10, 100, 2,000, 10,000 and 1,000,000 RF/t targets, cautious heat limits, wide layouts, cancellation, missing cooling components and fast passive stabilisation. All tests pass; the 1,000,000 RF/t target is covered by a 15x15x15 result in the current test fixture.
- The build now has a test source set wired to the main NeoForge classpath and JUnit 5.

### Compatibility

- Minecraft **26.1.2**, NeoForge **26.1.2.109**, Java **25**.
- Verified with Oritech **2.0.0-exp12** and **2.0.0-exp14**; the reactor physics classes are identical in both builds.
- Client and server both need the mod.

### Notes

- Auto layout is still a bounded heuristic, not an exhaustive solver. The new search and local refinement improve the result but do not guarantee a mathematical global optimum.
- The search is capped by phase budgets and a 20-second wall-clock deadline. On very large reactors it returns the best candidate found so far.
- Please report a design that melts down unexpectedly together with its dimensions, rod types and selected risk mode.

## 0.5.0 — test release

Just Enough Oritech by **NiceClown**.

This is a test release focused on the auto-layout planner. The search now explores more shapes, refines its best result with mixed rod types and alternative cooling rings, and can be cancelled cleanly when you close the screen or start another search.

### Auto layout

- Expanded the rod layout search from a single spacing to anisotropic pitch pairs. The planner now tries dense and sparse arrangements on each axis independently, including `1x2`, `2x1`, `1x3`, `3x1`, `2x3` and `3x2` patterns in addition to the original `2x2`, `3x3` and `4x4` layouts. This lets heat escape along a dense axis while cooling channels remain open on the other.
- Added both rectangle orientations. A `side x (side + 1)` footprint is now searched together with its `(side + 1) x side` transpose instead of only one orientation.
- Added a wider set of candidate rod counts around the estimated ideal: `ideal - 2`, `ideal - 1`, `ideal`, `ideal + 1`, `ideal + 2`, `3/4 ideal`, `5/4 ideal`, the maximum and a single rod group.
- Added a refinement pass after the main search. The best layout is now tested with:
  - every permitted rod type in all rod positions;
  - boundary rods and inner core rods changed to a different rod type;
  - mixed rod layouts: checkerboard mixes and centre/edge splits (for example quad rods in the core and single rods near the walls);
  - the first cooling ring replaced with absorbers, vents, heat pipes or neutron reflectors;
  - a second cooling ring of absorbers or vents behind the heat-pipe ring.
- The refinement pass keeps the best result from every variant, so it can only improve the final candidate within its budget.

### Search reliability and performance

- Replaced the per-footprint budget with separate fixed, growth, refinement and risk budgets, plus one shared wall-clock deadline. A single large reactor can no longer consume the entire search budget before the growth or refinement pass starts.
- Added a dedicated `JustEnoughOritech Auto Design` worker thread. The search no longer runs on the common ForkJoin pool.
- Added real cancellation. Closing the auto-design screen, starting a new search, or replacing the screen now cancels the running search and ignores its late callback.
- Added budget and cancellation checks before candidate construction, inside the cooling loops, and during each simulated tick. The search no longer keeps building and placing full layouts after its budget is already exhausted.
- Protected the UI from stale results with a generation counter: a result from an older request can no longer overwrite a newer one.
- The search now stops early when the budget or deadline is reached and returns the best candidate found so far instead of continuing to build candidates in the background.

### Planner comparison fixes

- When two candidates have the same shape, fuel use, block count, coolant use and peak heat, the planner now prefers the higher export rate. Previously the final tie-breaker preferred the lower export, which could discard a free improvement from extra energy ports.
- The ceiling-port validation now compares the number of ceiling ports against the actual interior ceiling area (`width * length`) instead of the full outer ceiling area, which made the old check unreachable.
- Fuel and rod metrics are now computed from the final layout, so mixed rod types (single, double and quad in one reactor) are compared correctly.

### Compatibility

- Verified with Oritech **2.0.0-exp12** and **2.0.0-exp14**. The reactor classes that define heat, pulses, absorbers, vents, pipes, reflectors and ports are identical in both versions.
- Both exp12 and exp14 are now marked as verified on the client. The previous label only accepted exp12 and could show exp14 as `UNVERIFIED` even when the physics fingerprint matched.
- Updated the README to list Oritech 2.0.0-exp14 as the current verified version.
- The existing physics fingerprint check is unchanged: an unknown Oritech build still shows `UNVERIFIED` or `INCOMPATIBLE` instead of silently using different reactor rules.

### Notes for testers

- Auto layout is still a bounded heuristic, not an exhaustive solver. The refinement pass improves the best candidate but does not guarantee a global optimum.
- The default search can take longer on large reactors now that it explores anisotropic layouts and a refinement pass. The 20-second wall-clock limit and the phase budgets keep it bounded.
- If a safe layout cannot meet the requested RF/t, the planner still keeps the best stable result and, in aggressive mode, can offer a dangerous candidate for review.
- Please report layouts that melt down unexpectedly, especially mixed-rod and second-ring designs, with the reactor dimensions, rod types and the selected risk mode.

## 0.4.2

Just Enough Oritech by **NiceClown**.

- Fixed the English reactor editor labels for decreasing width, length, height, and energy port count.
- Restored the multiplication sign between the core dimensions and the ellipses in the layout search and printer supply status messages.

## 0.4.1

Just Enough Oritech by **NiceClown**. This stable release covers the changes since 0.3.3.

### Reactor editor

- Fixed Shift + mouse wheel panning over the reactor grid, including when the simulator is opened through the Reactor Controller's JEI listing. JEI category navigation still works outside the grid.
- Added a green outline that tracks the editable grid area in both assembly and layer previews. The eye button toggles the outline, and the preview shows the current X and Z ranges.
- Size and energy-port controls step by 1 on a regular click, by 10 with Shift, and by 50 with Ctrl. Ctrl takes priority when both are held.
- Added a temperature legend, expanded tooltips for abbreviated controls, and separated the fuel and coolant counters into fixed rows.

### Projection and 3D printer

- Rotate the world projection in 90-degree steps with R while aiming. Use Y to lock it and N to cancel.
- Import a blueprint by locking the projection to any face of the intended 3D printer, then selecting **Send to printer** in JEI.
- Drag the 3D model in the printer menu to inspect it from different angles. The printer item and menu include usage instructions.

### Compatibility

- Minecraft **26.1.2**, **NeoForge**, and **Java 25**. Requires **Oritech** and **Just Enough Items (JEI)** on the client.
- Verified with **NeoForge 26.1.2.109**, **Oritech 2.0.0-exp12**, and **JEI 29.53.0.115**.
- For multiplayer, install Just Enough Oritech and Oritech on the server and client. Update from 0.3.3 on both sides for printer blueprint compatibility.

Report bugs on [GitHub Issues](https://github.com/NiceClown/JustEnoughOritech/issues).
