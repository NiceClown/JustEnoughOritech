package com.justenoughoritech.network;

import com.justenoughoritech.accel.AcceleratorConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Reads Oritech runtime config, server recipes and tags without linking to Oritech's Java API. */
public final class ServerConfigReader {
    static final List<String> REQUIRED_BLOCKS = List.of(
            "nuclear_reactor_controller", "reactor_wall", "reactor_fuel_port",
            "reactor_coolant_absorber_port", "reactor_energy_port", "reactor_rod",
            "reactor_heat_pipe", "reactor_heat_absorber", "reactor_heat_vent", "reactor_neutron_reflector"
    );

    static final List<String> REQUIRED_ACCELERATOR_BLOCKS = List.of(
            "particle_accelerator", "accelerator_ring", "accelerator_motor",
            "accelerator_sensor", "tachyon_absorber"
    );

    record ConfigValues(int maxSize, int rfPerPulse, int absorberRate, int ventBaseRate,
                        int ventRelativeRate, int maxHeat, int maxUnstableTicks,
                        int outputPerPort, boolean safeMode, int safeModeCooldown) {}

    record AcceleratorSnapshot(boolean compatible, boolean verified, String issue,
                               AcceleratorConfig config, List<ReactorConfigPayload.CollisionRecipe> recipes) {}

    private ServerConfigReader() {}

    public static ReactorConfigPayload read(MinecraftServer server) {
        String version = clampVersion(oritechVersion());
        if (server == null) {
            return unavailablePayload(version, "gui.just_enough_oritech.missing_data");
        }
        Class<?> configClass;
        try {
            configClass = Class.forName("rearth.oritech.config.OritechConfig");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return unavailablePayload(version, "gui.just_enough_oritech.missing_data");
        }

        // Read Accelerator snapshot independently so a reactor-only breakage doesn't hide accelerator data (and vice versa).
        AcceleratorSnapshot accel = readAcceleratorSnapshot(server, configClass);

        try {
            ConfigValues values = readConfig(configClass);
            var fuels = discoverFuels(server.getRecipeManager());
            var coolants = discoverCoolants();
            PhysicsCompatibility.Status reactorStatus = PhysicsCompatibility.checkReactor();
            return buildPayload(version, values, fuels, coolants, hasRequiredBlocks(), reactorStatus, accel);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return new ReactorConfigPayload(
                    version, false, false, 0, 0, 0, 0, 0, 0, 0, 0, false, 0,
                    List.of(), List.of(), "gui.just_enough_oritech.missing_data",
                    accel.compatible(), accel.verified(), accel.issue(), accel.config(), accel.recipes()
            );
        }
    }

    private static ReactorConfigPayload unavailablePayload(String version, String issue) {
        return new ReactorConfigPayload(
                version, false, false, 0, 0, 0, 0, 0, 0, 0, 0, false, 0,
                List.of(), List.of(), issue,
                false, false, issue, AcceleratorConfig.DEFAULT, List.of()
        );
    }

    private static AcceleratorSnapshot readAcceleratorSnapshot(MinecraftServer server, Class<?> configClass) {
        try {
            boolean bendTripleMin = probeBendTripleMin();
            AcceleratorConfig accelConfig = readAcceleratorConfig(configClass, bendTripleMin);
            var recipes = discoverCollisionRecipes(server.getRecipeManager());
            PhysicsCompatibility.Status status = PhysicsCompatibility.checkAccelerator();
            return buildAcceleratorSnapshot(accelConfig, recipes, hasRequiredAcceleratorBlocks(), status);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return new AcceleratorSnapshot(false, false, "gui.just_enough_oritech.missing_data",
                    AcceleratorConfig.DEFAULT, List.of());
        }
    }

    /**
     * Oritech's {@code maxSize} bounds the outer multiblock ({@code expandWall} loops {@code 1 <= i < MAX_SIZE},
     * yielding at most {@code MAX_SIZE} outer blocks per axis), so the interior core fits at most {@code maxSize - 2}.
     */
    static int maxInteriorSize(int rawMaxSize) {
        return rawMaxSize >= 3 ? rawMaxSize - 2 : 0;
    }

    static ConfigValues readConfig(Class<?> config) throws ReflectiveOperationException {
        int maxSize = maxInteriorSize(integer(config, "maxSize"));
        int rfPerPulse = integer(config, "rfPerPulse");
        int absorberRate = integer(config, "absorberRate");
        int ventBaseRate = integer(config, "ventBaseRate");
        int ventRelativeRate = integer(config, "ventRelativeRate");
        int maxHeat = integer(config, "maxHeat");
        int maxUnstableTicks = integer(config, "maxUnstableTicks");
        int output = integer(config, "reactorMaxEnergyOutput");
        boolean safeMode = bool(config, "safeMode");
        int safeModeCooldown = integer(config, "safeModeCooldown");
        return new ConfigValues(maxSize, rfPerPulse, absorberRate, ventBaseRate, ventRelativeRate,
                maxHeat, maxUnstableTicks, output, safeMode, safeModeCooldown);
    }

    static AcceleratorConfig readAcceleratorConfig(Class<?> config, boolean bendTripleMin)
            throws ReflectiveOperationException {
        int maxGateDist = integer(config, "maxGateDist");
        double bendFactor = doubleValue(config, "bendFactor");
        int accelerationRfCost = integer(config, "accelerationRFCost");
        long motorRfCapacity = longValue(config, "acceleratorMotorRFCapacity");
        int netherPortalSpeed = integer(config, "netherPortalRequiredSpeed");
        int endPortalSpeed = integer(config, "endPortalRequiredSpeed");
        int blackHoleSpeed = integer(config, "blackHoleRequiredSpeed");
        int collectorEnergyStorage = integer(config, "collectorEnergyStorage");
        double tachyonCollisionEnergyFactor = doubleValue(config, "tachyonCollisionEnergyFactor");
        int blackHoleTachyonEnergy = integer(config, "blackHoleTachyonEnergy");
        return new AcceleratorConfig(
                maxGateDist, bendFactor, accelerationRfCost, motorRfCapacity,
                netherPortalSpeed, endPortalSpeed, blackHoleSpeed,
                collectorEnergyStorage, tachyonCollisionEnergyFactor, blackHoleTachyonEnergy,
                bendTripleMin
        );
    }

    /** Probes Oritech's {@code AcceleratorParticleLogic.getParticleBendDist(1f, 2f)} to detect exp17+ vs exp12–16. */
    static boolean probeBendTripleMin() {
        try {
            Class<?> logic = Class.forName(PhysicsCompatibility.ACCELERATOR_LOGIC_CLASS);
            Method method = logic.getMethod("getParticleBendDist", float.class, float.class);
            Object result = method.invoke(null, 1.0f, 2.0f);
            if (result instanceof Number num) {
                // exp12-16 returns 1 + 2 = 3.0; exp17+ returns 3*min(1,2) + max(1,2) = 5.0
                return num.floatValue() > 3.5f;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return true;
    }

    /** Hard validation for reactor compatibility (soft hash mismatch is handled separately via {@code reactorPhysicsVerified}). */
    static String validateHard(ConfigValues values, List<ReactorConfigPayload.FuelOption> fuels,
                               List<String> coolants, boolean hasBlocks, PhysicsCompatibility.Status physicsStatus) {
        if (values.maxSize() <= 0 || values.rfPerPulse() <= 0 || values.absorberRate() <= 0
                || values.ventBaseRate() < 0 || values.ventRelativeRate() <= 0
                || values.maxHeat() <= 0 || values.maxUnstableTicks() < 0
                || values.outputPerPort() <= 0 || values.safeModeCooldown() < 0)
            return "gui.just_enough_oritech.config_invalid";
        if (fuels.isEmpty()) return "gui.just_enough_oritech.no_fuel";
        if (coolants.isEmpty()) return "gui.just_enough_oritech.no_coolant";
        if (!hasBlocks) return "gui.just_enough_oritech.missing_blocks";
        if (physicsStatus == PhysicsCompatibility.Status.MISSING_API) return "gui.just_enough_oritech.missing_data";
        return null;
    }

    /** Backward-compatible validation helper kept for unit tests. */
    static String validate(ConfigValues values, List<ReactorConfigPayload.FuelOption> fuels,
                           List<String> coolants, boolean hasBlocks, boolean physicsMatches) {
        String hard = validateHard(values, fuels, coolants, hasBlocks,
                physicsMatches ? PhysicsCompatibility.Status.VERIFIED : PhysicsCompatibility.Status.UNVERIFIED_HASH);
        if (hard != null) return hard;
        return physicsMatches ? null : "gui.just_enough_oritech.physics_unverified";
    }

    static AcceleratorSnapshot buildAcceleratorSnapshot(
            AcceleratorConfig config,
            List<ReactorConfigPayload.CollisionRecipe> recipes,
            boolean hasBlocks,
            PhysicsCompatibility.Status physicsStatus
    ) {
        List<ReactorConfigPayload.CollisionRecipe> capped = capResources(recipes);
        if (config == null || !config.isValid()) {
            return new AcceleratorSnapshot(false, false, "gui.just_enough_oritech.config_invalid",
                    AcceleratorConfig.DEFAULT, capped);
        }
        if (!hasBlocks) {
            return new AcceleratorSnapshot(false, false, "gui.just_enough_oritech.missing_blocks", config, capped);
        }
        if (capped.isEmpty()) {
            return new AcceleratorSnapshot(false, false, "gui.just_enough_oritech.accel.no_recipes", config, capped);
        }
        if (physicsStatus == PhysicsCompatibility.Status.MISSING_API) {
            return new AcceleratorSnapshot(false, false, "gui.just_enough_oritech.missing_data", config, capped);
        }
        boolean verified = physicsStatus == PhysicsCompatibility.Status.VERIFIED;
        String issue = verified ? "" : "gui.just_enough_oritech.physics_unverified";
        return new AcceleratorSnapshot(true, verified, issue, config, capped);
    }

    static ReactorConfigPayload buildPayload(String version, ConfigValues values,
                                             List<ReactorConfigPayload.FuelOption> fuels,
                                             List<String> coolants,
                                             boolean hasBlocks, boolean physicsMatches) {
        PhysicsCompatibility.Status status = physicsMatches
                ? PhysicsCompatibility.Status.VERIFIED
                : PhysicsCompatibility.Status.UNVERIFIED_HASH;
        return buildPayload(version, values, fuels, coolants, hasBlocks, status,
                new AcceleratorSnapshot(false, false, "", AcceleratorConfig.DEFAULT, List.of()));
    }

    static ReactorConfigPayload buildPayload(String version, ConfigValues values,
                                             List<ReactorConfigPayload.FuelOption> fuels,
                                             List<String> coolants,
                                             boolean hasBlocks,
                                             PhysicsCompatibility.Status reactorStatus,
                                             AcceleratorSnapshot accel) {
        String safeVersion = clampVersion(version);
        List<ReactorConfigPayload.FuelOption> cappedFuels = capResources(fuels);
        List<String> cappedCoolants = capResources(coolants);
        String hardIssue = validateHard(values, cappedFuels, cappedCoolants, hasBlocks, reactorStatus);
        boolean compatible = hardIssue == null;
        boolean reactorVerified = compatible && reactorStatus == PhysicsCompatibility.Status.VERIFIED;
        String issue = !compatible ? hardIssue : (reactorVerified ? "" : "gui.just_enough_oritech.physics_unverified");
        return new ReactorConfigPayload(
                safeVersion, compatible, reactorVerified,
                values.maxSize(), values.rfPerPulse(), values.absorberRate(),
                values.ventBaseRate(), values.ventRelativeRate(), values.maxHeat(),
                values.maxUnstableTicks(), values.outputPerPort(), values.safeMode(),
                values.safeModeCooldown(), cappedFuels, cappedCoolants, issue,
                accel.compatible(), accel.verified(), accel.issue(), accel.config(), accel.recipes()
        );
    }

    static List<ReactorConfigPayload.FuelOption> extractFuels(Collection<?> recipes, Object reactorType,
                                                              Function<Object, List<String>> ingredientItemIds)
            throws ReflectiveOperationException {
        var fuels = new TreeMap<String, Integer>();
        for (Object recipe : recipes) {
            if (recipe == null) continue;
            if (!Objects.equals(invokePublic(recipe, "getType"), reactorType)) continue;
            Object rawInputs = invokePublic(recipe, "itemInputs");
            Object rawFluid = invokePublic(recipe, "fluidInput");
            Object rawDuration = invokePublic(recipe, "time");
            if (!(rawDuration instanceof Number number))
                throw new IllegalArgumentException("Expected numeric reactor recipe duration");
            int duration = number.intValue();
            if (!(rawInputs instanceof List<?> inputs) || inputs.size() != 1 || duration <= 0) continue;
            if (rawFluid instanceof Optional<?> optional) {
                if (optional.isPresent()) continue;
            } else if (rawFluid != null) {
                continue;
            }
            List<String> ids = ingredientItemIds.apply(inputs.getFirst());
            if (ids == null) continue;
            for (String id : ids) {
                if (id == null || id.isBlank() || id.equals("minecraft:air")) continue;
                fuels.putIfAbsent(id, duration);
            }
        }
        var result = new ArrayList<ReactorConfigPayload.FuelOption>(fuels.size());
        fuels.forEach((id, duration) -> result.add(new ReactorConfigPayload.FuelOption(id, duration)));
        return List.copyOf(result);
    }

    record OutputSpec(String itemId, int count) {}

    static List<ReactorConfigPayload.CollisionRecipe> extractCollisionRecipes(
            Collection<Map.Entry<String, Object>> keyedRecipes,
            Object collisionType,
            Function<Object, List<String>> ingredientItemIds,
            Function<Object, OutputSpec> resultExtractor
    ) throws ReflectiveOperationException {
        var out = new ArrayList<ReactorConfigPayload.CollisionRecipe>();
        for (var entry : keyedRecipes) {
            if (entry == null || entry.getValue() == null) continue;
            Object recipe = entry.getValue();
            if (!Objects.equals(invokePublic(recipe, "getType"), collisionType)) continue;
            Object rawInputs = invokePublic(recipe, "itemInputs");
            Object rawResults = invokePublic(recipe, "itemResults");
            Object rawEnergy = invokePublic(recipe, "time");
            if (!(rawEnergy instanceof Number num)) continue;
            int energy = num.intValue();
            if (energy <= 0) continue;
            if (!(rawInputs instanceof List<?> inputs) || inputs.size() != 2) continue;
            if (hasNonEmptyFluidInput(recipe)) continue;
            if (!(rawResults instanceof List<?> results) || results.isEmpty()) continue;

            List<String> inputA;
            List<String> inputB;
            OutputSpec spec;
            try {
                inputA = cleanIds(ingredientItemIds.apply(inputs.get(0)));
                inputB = cleanIds(ingredientItemIds.apply(inputs.get(1)));
                spec = resultExtractor.apply(results.getFirst());
            } catch (RuntimeException ignored) {
                continue;
            }
            if (inputA.isEmpty() || inputB.isEmpty() || spec == null
                    || spec.itemId() == null || spec.itemId().isBlank() || spec.itemId().equals("minecraft:air")) {
                continue;
            }
            String rid = entry.getKey() == null ? "" : entry.getKey();
            out.add(new ReactorConfigPayload.CollisionRecipe(rid, inputA, inputB, spec.itemId(), spec.count(), energy));
        }
        out.sort(Comparator.comparingInt(ReactorConfigPayload.CollisionRecipe::energyJoules)
                .thenComparing(ReactorConfigPayload.CollisionRecipe::outputId)
                .thenComparing(ReactorConfigPayload.CollisionRecipe::recipeId));
        return List.copyOf(out);
    }

    private static boolean hasNonEmptyFluidInput(Object recipe) throws ReflectiveOperationException {
        Method method = findAccessibleMethod(recipe.getClass(), recipe, "fluidInput");
        if (method == null) return false;
        Object rawFluid = method.invoke(recipe);
        if (rawFluid instanceof Optional<?> optional) return optional.isPresent();
        return rawFluid != null;
    }

    private static List<String> cleanIds(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        var set = new TreeSet<String>();
        for (String id : raw) {
            if (id == null || id.isBlank() || id.equals("minecraft:air")) continue;
            set.add(id);
            if (set.size() >= ReactorConfigPayload.MAX_INGREDIENT_OPTIONS) break;
        }
        return List.copyOf(set);
    }

    static Optional<RecipeType<?>> readReactorRecipeType(Class<?> recipeContentClass)
            throws ReflectiveOperationException {
        return readRecipeTypeField(recipeContentClass, "REACTOR");
    }

    static Optional<RecipeType<?>> readCollisionRecipeType(Class<?> recipeContentClass)
            throws ReflectiveOperationException {
        return readRecipeTypeField(recipeContentClass, "PARTICLE_COLLISION");
    }

    private static Optional<RecipeType<?>> readRecipeTypeField(Class<?> recipeContentClass, String fieldName)
            throws ReflectiveOperationException {
        Object supplier = recipeContentClass.getField(fieldName).get(null);
        if (!(supplier instanceof Supplier<?> s))
            throw new IllegalStateException("Expected Supplier for RecipeContent." + fieldName);
        Object rawType = s.get();
        return rawType instanceof RecipeType<?> type ? Optional.of(type) : Optional.empty();
    }

    private static List<ReactorConfigPayload.FuelOption> discoverFuels(RecipeManager manager)
            throws ReflectiveOperationException {
        Class<?> content = Class.forName("rearth.oritech.init.recipes.RecipeContent");
        Optional<RecipeType<?>> reactorType = readReactorRecipeType(content);
        if (reactorType.isEmpty()) return List.of();
        RecipeType<?> expectedType = reactorType.get();
        var matchingHolders = new ArrayList<RecipeHolder<?>>();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            if (Objects.equals(holder.value().getType(), expectedType)) matchingHolders.add(holder);
        }
        matchingHolders.sort(Comparator.comparing(holder -> holder.id().toString()));
        var recipes = new ArrayList<Object>(matchingHolders.size());
        for (RecipeHolder<?> holder : matchingHolders) recipes.add(holder.value());
        return extractFuels(recipes, expectedType, ServerConfigReader::ingredientToItemIds);
    }

    private static List<ReactorConfigPayload.CollisionRecipe> discoverCollisionRecipes(RecipeManager manager)
            throws ReflectiveOperationException {
        Class<?> content = Class.forName("rearth.oritech.init.recipes.RecipeContent");
        Optional<RecipeType<?>> collisionType = readCollisionRecipeType(content);
        if (collisionType.isEmpty()) return List.of();
        RecipeType<?> expectedType = collisionType.get();
        var matching = new ArrayList<Map.Entry<String, Object>>();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            if (Objects.equals(holder.value().getType(), expectedType)) {
                matching.add(Map.entry(holder.id().identifier().toString(), holder.value()));
            }
        }
        matching.sort(Comparator.comparing(Map.Entry::getKey));
        return extractCollisionRecipes(matching, expectedType,
                ServerConfigReader::ingredientToItemIds,
                ServerConfigReader::extractOutputSpec);
    }

    private static List<String> ingredientToItemIds(Object rawIngredient) {
        if (!(rawIngredient instanceof Ingredient ingredient)) return List.of();
        try {
            var ids = new ArrayList<String>();
            for (Holder<Item> item : ingredient.items().toList()) {
                if (item == null || item.value() == Items.AIR) continue;
                Identifier key = BuiltInRegistries.ITEM.getKey(item.value());
                if (key != null && !key.equals(BuiltInRegistries.ITEM.getDefaultKey())) ids.add(key.toString());
            }
            return ids;
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private static OutputSpec extractOutputSpec(Object rawResult) {
        if (rawResult instanceof ItemStackTemplate template) {
            Item item = template.item().value();
            if (item == Items.AIR) return null;
            Identifier key = BuiltInRegistries.ITEM.getKey(item);
            if (key == null || key.equals(BuiltInRegistries.ITEM.getDefaultKey())) return null;
            return new OutputSpec(key.toString(), Math.max(1, template.count()));
        }
        if (rawResult instanceof ItemStack stack && !stack.isEmpty()) {
            Identifier key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (key == null || key.equals(BuiltInRegistries.ITEM.getDefaultKey())) return null;
            return new OutputSpec(key.toString(), Math.max(1, stack.getCount()));
        }
        return null;
    }

    static <T> List<String> discoverCoolants(Class<?> tagContentClass, Iterable<T> items,
                                             Predicate<T> isAir, BiPredicate<T, TagKey<?>> matchesTag,
                                             Function<T, String> keyLookup) throws ReflectiveOperationException {
        Object rawTag = tagContentClass.getField("REACTOR_COOLANT").get(null);
        if (!(rawTag instanceof TagKey<?> tag)) return List.of();
        var coolants = new TreeSet<String>();
        for (T item : items) {
            if (item == null || isAir.test(item)) continue;
            if (matchesTag.test(item, tag)) {
                String key = keyLookup.apply(item);
                if (key != null && !key.isBlank()) coolants.add(key);
            }
        }
        return List.copyOf(coolants);
    }

    @SuppressWarnings("unchecked")
    private static List<String> discoverCoolants() throws ReflectiveOperationException {
        Class<?> content = Class.forName("rearth.oritech.init.TagContent");
        return discoverCoolants(
                content,
                BuiltInRegistries.ITEM,
                item -> item == Items.AIR,
                (item, tag) -> new ItemStack(item).is((TagKey<Item>) tag),
                item -> {
                    Identifier key = BuiltInRegistries.ITEM.getKey(item);
                    return key == null ? null : key.toString();
                }
        );
    }

    static boolean hasRequiredBlocks(Predicate<Identifier> containsBlock) {
        for (String id : REQUIRED_BLOCKS) {
            if (!containsBlock.test(Identifier.fromNamespaceAndPath("oritech", id))) return false;
        }
        return true;
    }

    static boolean hasRequiredAcceleratorBlocks(Predicate<Identifier> containsBlock) {
        for (String id : REQUIRED_ACCELERATOR_BLOCKS) {
            if (!containsBlock.test(Identifier.fromNamespaceAndPath("oritech", id))) return false;
        }
        return true;
    }

    private static boolean hasRequiredBlocks() {
        return hasRequiredBlocks(BuiltInRegistries.BLOCK::containsKey);
    }

    private static boolean hasRequiredAcceleratorBlocks() {
        return hasRequiredAcceleratorBlocks(BuiltInRegistries.BLOCK::containsKey);
    }

    private static String oritechVersion() {
        try {
            ModList modList = ModList.get();
            if (modList == null) return "unknown";
            return modList.getModContainerById("oritech")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("unknown");
        } catch (RuntimeException | LinkageError ignored) {
            return "unknown";
        }
    }

    static String clampVersion(String version) {
        if (version == null || version.isBlank()) return "unknown";
        return version.length() <= ReactorConfigPayload.MAX_VERSION_LENGTH
                ? version : version.substring(0, ReactorConfigPayload.MAX_VERSION_LENGTH);
    }

    private static <T> List<T> capResources(List<T> items) {
        if (items == null || items.isEmpty()) return List.of();
        return items.size() <= ReactorConfigPayload.MAX_RESOURCES
                ? List.copyOf(items) : List.copyOf(items.subList(0, ReactorConfigPayload.MAX_RESOURCES));
    }

    private static Object invokePublic(Object target, String methodName) throws ReflectiveOperationException {
        Class<?> cls = target.getClass();
        Method method = findAccessibleMethod(cls, target, methodName);
        if (method == null) method = cls.getMethod(methodName);
        return method.invoke(target);
    }

    private static Method findAccessibleMethod(Class<?> type, Object target, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            Method candidate = accessibleMethod(current, target, name);
            if (candidate != null) return candidate;
            for (Class<?> iface : current.getInterfaces()) {
                Method fromInterface = findAccessibleInterfaceMethod(iface, target, name);
                if (fromInterface != null) return fromInterface;
            }
        }
        return null;
    }

    private static Method findAccessibleInterfaceMethod(Class<?> iface, Object target, String name) {
        Method candidate = accessibleMethod(iface, target, name);
        if (candidate != null) return candidate;
        for (Class<?> parent : iface.getInterfaces()) {
            Method found = findAccessibleInterfaceMethod(parent, target, name);
            if (found != null) return found;
        }
        return null;
    }

    private static Method accessibleMethod(Class<?> type, Object target, String name) {
        if (!Modifier.isPublic(type.getModifiers())) return null;
        try {
            Method method = type.getMethod(name);
            if (!Modifier.isStatic(method.getModifiers()) && method.canAccess(target)) return method;
        } catch (NoSuchMethodException ignored) {}
        return null;
    }

    private static Object value(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getField(name);
        Object holder = field.get(null);
        if (holder == null) throw new IllegalStateException("Null config holder: " + name);
        if (holder instanceof Supplier<?> supplier) return supplier.get();
        return invokePublic(holder, "get");
    }

    private static int integer(Class<?> type, String name) throws ReflectiveOperationException {
        Object raw = value(type, name);
        if (raw instanceof Integer i) return i;
        if (raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            long v = ((Number) raw).longValue();
            if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE)
                throw new IllegalArgumentException("Out-of-range integer config value for " + name + ": " + v);
            return (int) v;
        }
        throw new IllegalArgumentException("Expected integer config value for " + name + ", got "
                + (raw == null ? "null" : raw.getClass().getName()));
    }

    private static long longValue(Class<?> type, String name) throws ReflectiveOperationException {
        Object raw = value(type, name);
        if (raw instanceof Long || raw instanceof Integer || raw instanceof Short || raw instanceof Byte) {
            return ((Number) raw).longValue();
        }
        throw new IllegalArgumentException("Expected long config value for " + name + ", got "
                + (raw == null ? "null" : raw.getClass().getName()));
    }

    private static double doubleValue(Class<?> type, String name) throws ReflectiveOperationException {
        Object raw = value(type, name);
        if (raw instanceof Double || raw instanceof Float || raw instanceof Integer || raw instanceof Long) {
            return ((Number) raw).doubleValue();
        }
        throw new IllegalArgumentException("Expected numeric config value for " + name + ", got "
                + (raw == null ? "null" : raw.getClass().getName()));
    }

    private static boolean bool(Class<?> type, String name) throws ReflectiveOperationException {
        Object raw = value(type, name);
        if (raw instanceof Boolean b) return b;
        throw new IllegalArgumentException("Expected boolean config value for " + name + ", got "
                + (raw == null ? "null" : raw.getClass().getName()));
    }
}
