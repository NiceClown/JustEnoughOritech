package com.justenoughoritech.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.justenoughoritech.client.ClientRuntimeConfig;
import com.justenoughoritech.network.ReactorConfigPayload;
import com.justenoughoritech.sim.ReactorConfig;
import com.justenoughoritech.sim.ReactorInputs;
import com.justenoughoritech.sim.ReactorLayout;
import com.justenoughoritech.sim.ReactorParts;
import com.justenoughoritech.sim.ReactorSimulation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/** Oritech 1.21.1 jar schemas, data, configuration overrides and client compatibility states. */
class OritechMultiVersionCompatTest {
    @AfterEach
    void resetClientRuntime() {
        ClientRuntimeConfig.reset();
    }

    // --- Real JAR bytecode, schema, and data inspection tests ---

    @Test
    void oritech1213And1214ExposeExpectedConfigRecipeAndTagSchemas() throws IOException {
        try (ZipFile zip = new ZipFile(OritechTestJar.require().toFile())) {
            assertTrue(java.util.Set.of("1.2.13", "1.2.14").contains(readModVersion(zip)));
            verifyClassSchemas(zip);
            verifyDataAssets(zip);
        }
    }

    @Test
    void defaultAndCustomTomlProfilesEnforceInteriorLimits() {
        String defaultToml = """
                [reactor]
                    safeMode = false
                    safeModeCooldown = 2400
                    maxSize = 64
                    reactorMaxEnergyStored = 50000000
                    reactorMaxEnergyOutput = 25000
                    rfPerPulse = 64
                    absorberRate = 16
                    ventBaseRate = 4
                    ventRelativeRate = 100
                    maxHeat = 2000
                    maxUnstableTicks = 600
                [arcane]
                    stabilized_enchanterCostMultiplier = 5
                """;
        String customToml = """
                [reactor]
                    safeMode = false
                    safeModeCooldown = 2400
                    maxSize = 16
                    reactorMaxEnergyStored = 500000000
                    reactorMaxEnergyOutput = 75000
                    rfPerPulse = 38
                    absorberRate = 16
                    ventBaseRate = 4
                    ventRelativeRate = 100
                    maxHeat = 4000
                    maxUnstableTicks = 400
                [arcane]
                    stabilized_enchanterCostMultiplier = 5
                """;
        assertProfiles(defaultToml, customToml);
    }

    private static void assertProfiles(String defaultToml, String customToml) {
        Map<String, String> defaults = parseReactorSection(defaultToml);
        Map<String, String> custom = parseReactorSection(customToml);

        // Oritech defaults (outer 64 -> interior 62)
        assertEquals(64, Integer.parseInt(defaults.get("maxSize")));
        assertEquals(64, Integer.parseInt(defaults.get("rfPerPulse")));
        assertEquals(2000, Integer.parseInt(defaults.get("maxHeat")));
        assertEquals(25_000, Integer.parseInt(defaults.get("reactorMaxEnergyOutput")));
        assertEquals(600, Integer.parseInt(defaults.get("maxUnstableTicks")));

        // Custom profile overrides reactor balance heavily (outer 16 -> interior 14!)
        assertEquals(16, Integer.parseInt(custom.get("maxSize")));
        assertEquals(38, Integer.parseInt(custom.get("rfPerPulse")));
        assertEquals(4000, Integer.parseInt(custom.get("maxHeat")));
        assertEquals(75_000, Integer.parseInt(custom.get("reactorMaxEnergyOutput")));
        assertEquals(400, Integer.parseInt(custom.get("maxUnstableTicks")));

        // Confirm outer-to-interior conversion matches Oritech expandWall (outer = interior + 2 <= maxSize)
        int customInteriorLimit = Integer.parseInt(custom.get("maxSize")) - 2;
        assertEquals(14, customInteriorLimit);
        var layoutAtLimit = singleRodLayout(customInteriorLimit, customInteriorLimit, customInteriorLimit);
        assertTrue(layoutAtLimit.validationErrors(customInteriorLimit).isEmpty());
        assertEquals(16, layoutAtLimit.width() + 2);

        var oversizedLayout = singleRodLayout(15, 15, 15);
        assertFalse(oversizedLayout.validationErrors(customInteriorLimit).isEmpty(),
                "15x15x15 interior (17x17x17 outer) exceeds the configured maxSize=16 and must be rejected");
    }

    // --- Self-contained multi-version physics & compatibility matrix tests (always run) ---

    @Test
    void clientUsesPhysicsAndSchemaStatusIndependentlyOfVersionString() {
        var fuel = List.of(new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000));
        var coolant = List.of("minecraft:ice");

        ClientRuntimeConfig.accept(new ReactorConfigPayload("1.2.13", true,
                62, 64, 16, 4, 100, 2000, 600, 25_000, false, 2400, fuel, coolant, ""));
        assertEquals(ClientRuntimeConfig.Compatibility.VERIFIED, ClientRuntimeConfig.compatibility());
        assertEquals(ReactorConfig.DEFAULT, ClientRuntimeConfig.config());

        ClientRuntimeConfig.accept(new ReactorConfigPayload("1.2.14", true,
                14, 38, 16, 4, 100, 4000, 400, 75_000, false, 2400, fuel, coolant, ""));
        assertEquals(ClientRuntimeConfig.Compatibility.VERIFIED, ClientRuntimeConfig.compatibility());
        assertEquals(14, ClientRuntimeConfig.config().maxSize());
        assertEquals(38, ClientRuntimeConfig.config().rfPerPulse());
        assertEquals(4000, ClientRuntimeConfig.config().maxHeat());
        assertEquals(75_000, ClientRuntimeConfig.config().maxEnergyOutputPerPort());

        ClientRuntimeConfig.accept(new ReactorConfigPayload("1.2.14", true, false,
                14, 38, 16, 4, 100, 4000, 400, 75_000, false, 2400, fuel, coolant,
                "gui.just_enough_oritech.physics_unverified", false, false, "", null, List.of()));
        assertEquals(ClientRuntimeConfig.Compatibility.UNVERIFIED, ClientRuntimeConfig.compatibility());
        assertEquals("gui.just_enough_oritech.physics_unverified", ClientRuntimeConfig.runtimeIssue());

        ClientRuntimeConfig.accept(new ReactorConfigPayload("unknown", false,
                0, 0, 0, 0, 0, 0, 0, 0, false, 0, List.of(), List.of(), "gui.just_enough_oritech.missing_data"));
        assertEquals(ClientRuntimeConfig.Compatibility.INCOMPATIBLE, ClientRuntimeConfig.compatibility());
        assertEquals("gui.just_enough_oritech.missing_data", ClientRuntimeConfig.runtimeIssue());
    }

    @Test
    void simulationMatchesOritechAcrossDefaultCustomAndSafeModeConfigs() {
        // Display stacks require Minecraft registry bootstrap and do not affect simulation.
        var fuel = new ReactorInputs.Fuel(null, 4000);
        var singleRod = part("oritech:reactor_rod", ReactorParts.Kind.ROD, 1, 1);
        var doubleRod = part("oritech:reactor_double_rod", ReactorParts.Kind.ROD, 2, 4);
        var quadRod = part("oritech:reactor_quad_rod", ReactorParts.Kind.ROD, 4, 12);
        var reflector = part("oritech:reactor_reflector", ReactorParts.Kind.REFLECTOR, 0, 0);
        var pipe = part("oritech:reactor_heat_pipe", ReactorParts.Kind.PIPE, 0, 0);
        var vent = part("oritech:reactor_vent", ReactorParts.Kind.VENT, 0, 0);
        var absorber = part("oritech:reactor_condenser", ReactorParts.Kind.ABSORBER, 0, 0);

        // 1. Verify exact pulse & generation formulas from ReactorControllerBlockEntity.rebuildSimulation & serverTick:
        // quadRod (4 rods, 12 internal) next to doubleRod (2 rods, 4 internal) and reflector (+4 for quad):
        //   quad pulses = 12 + 2 (double) + 4 (reflector) = 18
        //   double pulses = 4 + 4 (quad) = 8
        var defaultConfig = ReactorConfig.DEFAULT;
        var pulseLayout = new ReactorLayout();
        pulseLayout.resize(3, 1, defaultConfig.maxSize());
        pulseLayout.setHeight(2, defaultConfig.maxSize());
        pulseLayout.set(0, 0, reflector);
        pulseLayout.set(1, 0, quadRod);
        pulseLayout.set(2, 0, doubleRod);

        var customConfig = new ReactorConfig(14, 38, 16, 4, 100, 4000, 400, 75_000, false, 2400);

        var defaultSim = new ReactorSimulation(pulseLayout, defaultConfig, fuel, null);
        assertEquals(18, defaultSim.cell(1, 0).pulses);
        assertEquals(8, defaultSim.cell(2, 0).pulses);
        defaultSim.start();
        defaultSim.tick();
        // Generation = rfPerPulse * (18 + 8) * height(2) = 64 * 26 * 2 = 3328 RF/t
        assertEquals(3328L, defaultSim.generation());
        // Heat tick 1: quad = (18/2)*18 + 4 = 166, double = (8/2)*8 + 4 = 36
        assertEquals(166, defaultSim.cell(1, 0).heat);
        assertEquals(36, defaultSim.cell(2, 0).heat);

        var customSim = new ReactorSimulation(pulseLayout, customConfig, fuel, null);
        customSim.start();
        customSim.tick();
        // Custom profile rfPerPulse=38 -> 38 * 26 * 2 = 1976 RF/t, same heat
        assertEquals(1976L, customSim.generation());
        assertEquals(166, customSim.cell(1, 0).heat);

        // 2. Verify meltdown vs safeMode timing: unstableTicks > maxUnstableTicks (triggers on tick maxUnstableTicks + 1 over maxHeat).
        var hotLayout = new ReactorLayout();
        hotLayout.resize(1, 1, 14);
        hotLayout.setHeight(1, 14);
        hotLayout.set(0, 0, quadRod); // +76 heat/tick: exceeds maxHeat=100 on tick 2 (heat=152)

        var meltdownCfg = new ReactorConfig(14, 38, 16, 4, 100, 100, 3, 75_000, false, 2400);
        var meltdownSim = new ReactorSimulation(hotLayout, meltdownCfg, fuel, null);
        meltdownSim.start();
        meltdownSim.tick(); // heat 76 (<=100), unstable=0
        assertEquals(0, meltdownSim.unstableTicks());
        for (int i = 1; i <= 3; i++) {
            meltdownSim.tick(); // unstable = 1, 2, 3
            assertEquals(ReactorSimulation.Status.RUNNING, meltdownSim.status());
            assertEquals(i, meltdownSim.unstableTicks());
        }
        meltdownSim.tick(); // unstable = 4 > 3 -> MELTDOWN
        assertEquals(ReactorSimulation.Status.MELTDOWN, meltdownSim.status());

        var safeCfg = new ReactorConfig(14, 38, 16, 4, 100, 100, 3, 75_000, true, 1200);
        var safeSim = new ReactorSimulation(hotLayout, safeCfg, fuel, null);
        safeSim.start();
        for (int i = 0; i < 5; i++) safeSim.tick();
        assertEquals(ReactorSimulation.Status.SAFE_COOLDOWN, safeSim.status());

        // 3. Verify absorber negative-heat & coolant capacity (1000) behavior matches Oritech bytecode:
        // singleRod (+4 heat/tick) next to absorber (absorberRate=16): neighbor heat drops below 0 (4 - 16 = -12)
        // when absorber runs after rod, and height=3 (1000 % 3 != 0) reaches steady periodic state with positive coolant usage.
        var absorberLayout = new ReactorLayout();
        absorberLayout.resize(2, 1, defaultConfig.maxSize());
        absorberLayout.setHeight(3, defaultConfig.maxSize());
        absorberLayout.set(0, 0, singleRod);
        absorberLayout.set(1, 0, absorber);
        var absSim = new ReactorSimulation(absorberLayout, defaultConfig, fuel, null);
        absSim.start();
        for (int t = 0; t < 5000 && absSim.status() == ReactorSimulation.Status.RUNNING; t++) absSim.tick();
        assertEquals(ReactorSimulation.Status.STEADY, absSim.status());
        assertTrue(absSim.steadyCoolantPerSecond() > 0.0);
        assertTrue(absSim.coolantItems() >= 2, "Should cross at least one 1000-unit coolant refill cycle");

        // 4. Verify pipe + vent passive cooling reaches STEADY cleanly under custom config
        var passiveLayout = new ReactorLayout();
        passiveLayout.resize(3, 1, 14);
        passiveLayout.setHeight(2, 14);
        passiveLayout.set(0, 0, singleRod);
        passiveLayout.set(1, 0, pipe);
        passiveLayout.set(2, 0, vent);
        var passiveSim = new ReactorSimulation(passiveLayout, customConfig, fuel, null);
        passiveSim.start();
        for (int t = 0; t < 500 && passiveSim.status() == ReactorSimulation.Status.RUNNING; t++) passiveSim.tick();
        assertEquals(ReactorSimulation.Status.STEADY, passiveSim.status());
        assertEquals(0.0, passiveSim.steadyCoolantPerSecond());
    }

    @Test
    void oritechExpandWallMultiblockFormationMatchesMaxInteriorLimitAcrossAllRotations() {
        var rod = part("oritech:reactor_rod", ReactorParts.Kind.ROD, 1, 1);
        var absorber = part("oritech:reactor_condenser", ReactorParts.Kind.ABSORBER, 0, 0);

        // Custom profile (Oritech maxSize=16 -> maxInterior=14): 14x14x14 forms for ALL 4 rotations, 15x15x15 fails!
        var customMaxLayout = new ReactorLayout();
        customMaxLayout.resize(14, 14, 14);
        customMaxLayout.setHeight(14, 14);
        customMaxLayout.set(0, 0, rod);
        customMaxLayout.set(1, 0, absorber);
        for (Rotation rot : Rotation.values()) {
            assertTrue(oritechControllerInitForms(customMaxLayout.placements(rot), 16),
                    "14x14x14 interior (16x16x16 outer) must form under custom maxSize=16 for rotation " + rot);
        }

        var customOversized = new ReactorLayout();
        customOversized.resize(15, 15, 15);
        customOversized.setHeight(15, 15);
        customOversized.set(0, 0, rod);
        for (Rotation rot : Rotation.values()) {
            assertFalse(oritechControllerInitForms(customOversized.placements(rot), 16),
                    "15x15x15 interior (17x17x17 outer) must FAIL Oritech expandWall under maxSize=16 for rotation " + rot);
        }

        // Minimum valid reactor: maxSize=3 -> maxInterior=1 (3x3x3 outer) forms for ALL 4 rotations, fails under maxSize=2.
        var tiny = singleRodLayout(1, 1, 1);
        for (Rotation rot : Rotation.values()) {
            assertTrue(oritechControllerInitForms(tiny.placements(rot), 3),
                    "1x1x1 interior (3x3x3 outer) must form under maxSize=3 for rotation " + rot);
            assertFalse(oritechControllerInitForms(tiny.placements(rot), 2),
                    "1x1x1 interior cannot form under maxSize=2 for rotation " + rot);
        }
    }

    /**
     * Model of Oritech 1.2.13 {@code ReactorControllerBlockEntity.init} and {@code expandWall}
     * verified from {@code javap -c -p} bytecode.
     */
    private static boolean oritechControllerInitForms(List<ReactorLayout.Placement> placements, int oritechMaxSize) {
        var world = new HashMap<BlockPos, String>(placements.size());
        BlockPos controllerPos = null;
        for (var p : placements) {
            BlockPos pos = new BlockPos(p.x(), p.y(), p.z());
            world.put(pos, p.blockId());
            if (ReactorLayout.CONTROLLER.equals(p.blockId())) controllerPos = pos;
        }
        if (controllerPos == null) return false;

        // Exact expandWall sequence from ReactorControllerBlockEntity.init()
        BlockPos areaMin = expandWall(world, controllerPos, new Vec3i(0, -1, 0), true, oritechMaxSize);
        areaMin = expandWall(world, areaMin, new Vec3i(0, 0, -1), false, oritechMaxSize);
        areaMin = expandWall(world, areaMin, new Vec3i(-1, 0, 0), false, oritechMaxSize);
        areaMin = expandWall(world, areaMin, new Vec3i(0, 0, -1), false, oritechMaxSize);

        BlockPos areaMax = areaMin;
        areaMax = expandWall(world, areaMax, new Vec3i(0, 1, 0), false, oritechMaxSize);
        areaMax = expandWall(world, areaMax, new Vec3i(0, 0, 1), false, oritechMaxSize);
        areaMax = expandWall(world, areaMax, new Vec3i(1, 0, 0), false, oritechMaxSize);

        if (areaMin.equals(controllerPos) || areaMax.equals(controllerPos) || areaMin.equals(areaMax)
                || areaMin.getX() == areaMax.getX() || areaMin.getY() == areaMax.getY() || areaMin.getZ() == areaMax.getZ()) {
            return false;
        }

        // Verify shell edges and walls
        for (int y = areaMin.getY(); y <= areaMax.getY(); y++) {
            for (int z = areaMin.getZ(); z <= areaMax.getZ(); z++) {
                for (int x = areaMin.getX(); x <= areaMax.getX(); x++) {
                    int boundaryAxes = (x == areaMin.getX() || x == areaMax.getX() ? 1 : 0)
                            + (y == areaMin.getY() || y == areaMax.getY() ? 1 : 0)
                            + (z == areaMin.getZ() || z == areaMax.getZ() ? 1 : 0);
                    String id = world.get(new BlockPos(x, y, z));
                    if (boundaryAxes >= 2) {
                        if (!ReactorLayout.WALL.equals(id)) return false;
                    } else if (boundaryAxes == 1) {
                        if (id != null && !Set.of(ReactorLayout.WALL, ReactorLayout.CONTROLLER,
                                ReactorLayout.ENERGY_PORT, ReactorLayout.FUEL_PORT,
                                ReactorLayout.COOLANT_PORT, "oritech:reactor_vent",
                                "oritech:reactor_redstone_port").contains(id)) {
                            return false;
                        }
                    }
                }
            }
        }

        // Verify uniform interior columns and required ceiling ports
        int stackHeight = areaMax.getY() - areaMin.getY() - 1;
        if (stackHeight <= 0) return false;
        for (int z = areaMin.getZ() + 1; z <= areaMax.getZ() - 1; z++) {
            for (int x = areaMin.getX() + 1; x <= areaMax.getX() - 1; x++) {
                String base = world.get(new BlockPos(x, areaMin.getY() + 1, z));
                if (base == null) continue;
                for (int dy = 1; dy < stackHeight; dy++) {
                    if (!base.equals(world.get(new BlockPos(x, areaMin.getY() + 1 + dy, z)))) return false;
                }
                String ceiling = world.get(new BlockPos(x, areaMin.getY() + 1 + stackHeight, z));
                if (base.contains("_rod") && !ReactorLayout.FUEL_PORT.equals(ceiling)) return false;
                if ("oritech:reactor_condenser".equals(base) && !ReactorLayout.COOLANT_PORT.equals(ceiling)) return false;
            }
        }
        return true;
    }

    private static BlockPos expandWall(Map<BlockPos, String> world, BlockPos start, Vec3i dir,
                                       boolean allowAnyReactorBlock, int maxSize) {
        BlockPos last = start;
        for (int i = 1; i < maxSize; i++) {
            BlockPos next = start.offset(dir.multiply(i));
            String id = world.get(next);
            if (!allowAnyReactorBlock && !ReactorLayout.WALL.equals(id)) return last;
            if (allowAnyReactorBlock && id == null) return last;
            last = next;
        }
        return last;
    }

    // --- Helpers ---

    private static void verifyClassSchemas(ZipFile zip) throws IOException {
        var config = parseClass(zip, "rearth/oritech/init/OritechConfig.class");
        var fields = publicStaticFields(config);
        for (var name : List.of("maxSize", "rfPerPulse", "absorberRate", "ventBaseRate", "ventRelativeRate",
                "maxHeat", "maxUnstableTicks", "reactorMaxEnergyOutput", "safeMode", "safeModeCooldown",
                "maxGateDist", "bendFactor", "accelerationRFCost", "acceleratorMotorRFCapacity",
                "netherPortalRequiredSpeed", "endPortalRequiredSpeed", "blackHoleRequiredSpeed",
                "collectorEnergyStorage", "tachyonCollisionEnergyFactor", "blackHoleTachyonEnergy")) {
            String holder = switch (name) {
                case "safeMode" -> "BooleanValue";
                case "bendFactor", "tachyonCollisionEnergyFactor" -> "DoubleValue";
                case "acceleratorMotorRFCapacity" -> "LongValue";
                default -> "IntValue";
            };
            assertEquals("Lnet/neoforged/neoforge/common/ModConfigSpec$" + holder + ";", fields.get(name), name);
        }

        var content = publicStaticFields(parseClass(zip, "rearth/oritech/init/recipes/RecipeContent.class"));
        for (var name : List.of("REACTOR", "PARTICLE_COLLISION")) {
            assertEquals("Lrearth/oritech/init/recipes/OritechRecipeType;", content.get(name));
        }
        var type = parseClass(zip, "rearth/oritech/init/recipes/OritechRecipeType.class");
        assertTrue(type.interfaces.contains("net/minecraft/world/item/crafting/RecipeType"));
        var recipe = parseClass(zip, "rearth/oritech/init/recipes/OritechRecipe.class");
        assertPublicMethods(recipe, "getInputs()Ljava/util/List;", "getResults()Ljava/util/List;", "getTime()I",
                "getType()Lnet/minecraft/world/item/crafting/RecipeType;",
                "getFluidInput()Lrearth/oritech/util/FluidIngredient;");
        assertPublicMethods(parseClass(zip, "rearth/oritech/util/FluidIngredient.class"), "amount()J");

        var tags = publicStaticFields(parseClass(zip, "rearth/oritech/init/TagContent.class"));
        assertEquals("Lnet/minecraft/tags/TagKey;", tags.get("REACTOR_COOLANT"));
        assertPublicMethods(parseClass(zip, "rearth/oritech/block/blocks/reactor/ReactorRodBlock.class"),
                "getRodCount()I", "getInternalPulseCount()I");
        var controller = parseClass(zip, "rearth/oritech/block/entity/reactor/ReactorControllerBlockEntity.class");
        assertEquals("I", publicStaticFields(controller).get("MAX_SIZE"));
        assertTrue(controller.methods.stream().anyMatch(m -> m.name.equals("expandWall")));
    }

    private static Map<String, String> publicStaticFields(ClassNode node) {
        int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
        return node.fields.stream().filter(f -> (f.access & flags) == flags)
                .collect(Collectors.toMap(f -> f.name, f -> f.desc));
    }

    private static void assertPublicMethods(ClassNode node, String... signatures) {
        for (String signature : signatures) {
            assertTrue(node.methods.stream().anyMatch(m -> (m.access & Opcodes.ACC_PUBLIC) != 0
                    && signature.equals(m.name + m.desc)), node.name + "." + signature);
        }
    }

    private static void verifyDataAssets(ZipFile zip) throws IOException {
        // Default coolant tag contains ice variants
        String coolantTagJson = readEntryString(zip, "data/oritech/tags/item/reactor_coolant_items.json");
        assertNotNull(coolantTagJson);
        JsonArray coolants = JsonParser.parseString(coolantTagJson).getAsJsonObject().getAsJsonArray("values");
        Set<String> coolantValues = coolants.asList().stream().map(JsonElement::getAsString).collect(Collectors.toSet());
        assertTrue(coolantValues.containsAll(Set.of("minecraft:ice", "minecraft:packed_ice", "minecraft:blue_ice")));

        // Steel tag exists (used by Oritech's own recipes & recommended for reactor_printer recipe)
        String steelTagJson = readEntryString(zip, "data/c/tags/item/ingots/steel.json");
        assertNotNull(steelTagJson);
        assertTrue(steelTagJson.contains("oritech:steel_ingot"));

        // All 4 default reactor fuel recipes exist with expected durations
        Map<String, Integer> expectedFuels = Map.of(
                "data/oritech/recipe/reactorgen/pellet.json", 4000,
                "data/oritech/recipe/reactorgen/smallpellet.json", 400,
                "data/oritech/recipe/reactorgen/plutoniumpellet.json", 40_000,
                "data/oritech/recipe/reactorgen/smallplutoniumpellet.json", 4000
        );
        for (var entry : expectedFuels.entrySet()) {
            String recipeJson = readEntryString(zip, entry.getKey());
            assertNotNull(recipeJson, "Missing fuel recipe: " + entry.getKey());
            JsonObject obj = JsonParser.parseString(recipeJson).getAsJsonObject();
            assertEquals("oritech:reactor", obj.get("type").getAsString());
            assertEquals(1, obj.getAsJsonArray("ingredients").size());
            assertEquals(entry.getValue(), obj.get("time").getAsInt());
            assertFalse(obj.has("fluidInput"));
        }

        var collisions = zip.stream().map(ZipEntry::getName)
                .filter(n -> n.startsWith("data/oritech/recipe/particle/") && n.endsWith(".json")).toList();
        assertEquals(11, collisions.size());
        for (String path : collisions) {
            var recipe = JsonParser.parseString(readEntryString(zip, path)).getAsJsonObject();
            assertEquals("oritech:particle_collision", recipe.get("type").getAsString());
            assertEquals(2, recipe.getAsJsonArray("ingredients").size());
            assertTrue(recipe.get("time").getAsInt() > 0);
            assertFalse(recipe.has("fluidInput"));
            var output = recipe.getAsJsonArray("results").get(0).getAsJsonObject();
            assertFalse(output.get("id").getAsString().isBlank());
            assertTrue(output.get("count").getAsInt() > 0);
        }
    }

    private static ClassNode parseClass(ZipFile zip, String path) throws IOException {
        byte[] bytes = readEntryBytes(zip, path);
        assertNotNull(bytes, "Missing class in JAR: " + path);
        var model = new ClassNode();
        new ClassReader(bytes).accept(model, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return model;
    }

    private static byte[] readEntryBytes(ZipFile zip, String path) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static String readEntryString(ZipFile zip, String path) throws IOException {
        byte[] bytes = readEntryBytes(zip, path);
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String readModVersion(ZipFile zip) throws IOException {
        String toml = readEntryString(zip, "META-INF/neoforge.mods.toml");
        assertNotNull(toml);
        Matcher m = Pattern.compile("(?m)^\\s*version\\s*=\\s*\"([^\"]+)\"").matcher(toml);
        assertTrue(m.find(), "Version not found in neoforge.mods.toml");
        return m.group(1);
    }

    private static Map<String, String> parseReactorSection(String toml) {
        var result = new HashMap<String, String>();
        boolean inReactor = false;
        for (String rawLine : toml.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                inReactor = line.equals("[reactor]");
                continue;
            }
            if (!inReactor) continue;
            int eq = line.indexOf('=');
            if (eq > 0) {
                result.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return result;
    }

    private static ReactorParts.Part part(String id, ReactorParts.Kind kind, int rods, int pulses) {
        return new ReactorParts.Part(id, id, null, kind, rods, pulses);
    }

    private static ReactorLayout singleRodLayout(int width, int length, int height) {
        var layout = new ReactorLayout();
        layout.resize(width, length, Math.max(width, length));
        layout.setHeight(height, height);
        layout.set(0, 0, part("oritech:reactor_rod", ReactorParts.Kind.ROD, 1, 1));
        return layout;
    }
}
