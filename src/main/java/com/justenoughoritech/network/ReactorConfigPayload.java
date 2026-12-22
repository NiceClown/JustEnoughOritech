package com.justenoughoritech.network;

import com.justenoughoritech.JustEnoughOritech;
import com.justenoughoritech.accel.AcceleratorConfig;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

public record ReactorConfigPayload(
        String oritechVersion,
        boolean compatible,
        boolean reactorPhysicsVerified,
        int maxSize,
        int rfPerPulse,
        int absorberRate,
        int ventBaseRate,
        int ventRelativeRate,
        int maxHeat,
        int maxUnstableTicks,
        int outputPerPort,
        boolean safeMode,
        int safeModeCooldown,
        List<FuelOption> fuels,
        List<String> coolants,
        String compatibilityIssue,
        boolean acceleratorCompatible,
        boolean acceleratorPhysicsVerified,
        String acceleratorIssue,
        AcceleratorConfig acceleratorConfig,
        List<CollisionRecipe> collisionRecipes
) implements CustomPacketPayload {
    static final int MAX_RESOURCES = 4096;
    static final int MAX_INGREDIENT_OPTIONS = 256;
    static final int MAX_VERSION_LENGTH = 64;
    static final int MAX_STRING_LENGTH = 256;

    public record FuelOption(String itemId, int duration) {
        public FuelOption {
            itemId = itemId == null ? "" : itemId;
        }
    }

    public record CollisionRecipe(
            String recipeId,
            List<String> inputAIds,
            List<String> inputBIds,
            String outputId,
            int outputCount,
            int energyJoules
    ) {
        public CollisionRecipe {
            recipeId = recipeId == null ? "" : recipeId;
            inputAIds = inputAIds == null ? List.of() : List.copyOf(inputAIds);
            inputBIds = inputBIds == null ? List.of() : List.copyOf(inputBIds);
            outputId = outputId == null ? "" : outputId;
            outputCount = Math.max(1, outputCount);
            energyJoules = Math.max(1, energyJoules);
        }
    }

    /** Convenience 15-arg constructor preserving reactor-only test signatures. */
    public ReactorConfigPayload(
            String oritechVersion, boolean compatible,
            int maxSize, int rfPerPulse, int absorberRate,
            int ventBaseRate, int ventRelativeRate, int maxHeat,
            int maxUnstableTicks, int outputPerPort,
            boolean safeMode, int safeModeCooldown,
            List<FuelOption> fuels, List<String> coolants,
            String compatibilityIssue
    ) {
        this(oritechVersion, compatible, compatible, maxSize, rfPerPulse, absorberRate,
                ventBaseRate, ventRelativeRate, maxHeat, maxUnstableTicks, outputPerPort,
                safeMode, safeModeCooldown, fuels, coolants, compatibilityIssue,
                false, false, "", AcceleratorConfig.DEFAULT, List.of());
    }

    public ReactorConfigPayload {
        oritechVersion = oritechVersion == null ? "unknown" : oritechVersion;
        fuels = fuels == null ? List.of() : List.copyOf(fuels);
        coolants = coolants == null ? List.of() : List.copyOf(coolants);
        compatibilityIssue = compatibilityIssue == null ? "" : compatibilityIssue;
        acceleratorIssue = acceleratorIssue == null ? "" : acceleratorIssue;
        acceleratorConfig = acceleratorConfig == null ? AcceleratorConfig.DEFAULT : acceleratorConfig;
        collisionRecipes = collisionRecipes == null ? List.of() : List.copyOf(collisionRecipes);
    }

    public static final Type<ReactorConfigPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(JustEnoughOritech.MOD_ID, "reactor_config"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ReactorConfigPayload> STREAM_CODEC =
            StreamCodec.of(ReactorConfigPayload::write, ReactorConfigPayload::read);

    private static void write(RegistryFriendlyByteBuf buf, ReactorConfigPayload p) {
        int fuelCount = boundedCount(p.fuels().size());
        int coolantCount = boundedCount(p.coolants().size());
        int recipeCount = boundedCount(p.collisionRecipes().size());

        buf.writeUtf(p.oritechVersion(), MAX_VERSION_LENGTH);
        buf.writeBoolean(p.compatible());
        buf.writeBoolean(p.reactorPhysicsVerified());
        buf.writeVarInt(p.maxSize());
        buf.writeVarInt(p.rfPerPulse());
        buf.writeVarInt(p.absorberRate());
        buf.writeVarInt(p.ventBaseRate());
        buf.writeVarInt(p.ventRelativeRate());
        buf.writeVarInt(p.maxHeat());
        buf.writeVarInt(p.maxUnstableTicks());
        buf.writeVarInt(p.outputPerPort());
        buf.writeBoolean(p.safeMode());
        buf.writeVarInt(p.safeModeCooldown());

        buf.writeVarInt(fuelCount);
        for (var fuel : p.fuels()) {
            buf.writeUtf(fuel.itemId(), MAX_STRING_LENGTH);
            buf.writeVarInt(fuel.duration());
        }
        buf.writeVarInt(coolantCount);
        for (var coolant : p.coolants()) {
            buf.writeUtf(coolant, MAX_STRING_LENGTH);
        }
        buf.writeUtf(p.compatibilityIssue(), MAX_STRING_LENGTH);

        buf.writeBoolean(p.acceleratorCompatible());
        buf.writeBoolean(p.acceleratorPhysicsVerified());
        buf.writeUtf(p.acceleratorIssue(), MAX_STRING_LENGTH);

        var ac = p.acceleratorConfig();
        buf.writeVarInt(ac.maxGateDist());
        buf.writeDouble(ac.bendFactor());
        buf.writeVarInt(ac.accelerationRfCost());
        buf.writeVarLong(ac.motorRfCapacity());
        buf.writeVarInt(ac.netherPortalSpeed());
        buf.writeVarInt(ac.endPortalSpeed());
        buf.writeVarInt(ac.blackHoleSpeed());
        buf.writeVarInt(ac.collectorEnergyStorage());
        buf.writeDouble(ac.tachyonCollisionEnergyFactor());
        buf.writeVarInt(ac.blackHoleTachyonEnergy());
        buf.writeBoolean(ac.bendTripleMin());

        buf.writeVarInt(recipeCount);
        for (var recipe : p.collisionRecipes()) {
            buf.writeUtf(recipe.recipeId(), MAX_STRING_LENGTH);
            writeStringList(buf, recipe.inputAIds());
            writeStringList(buf, recipe.inputBIds());
            buf.writeUtf(recipe.outputId(), MAX_STRING_LENGTH);
            buf.writeVarInt(recipe.outputCount());
            buf.writeVarInt(recipe.energyJoules());
        }
    }

    private static ReactorConfigPayload read(RegistryFriendlyByteBuf buf) {
        String version = buf.readUtf(MAX_VERSION_LENGTH);
        boolean compatible = buf.readBoolean();
        boolean reactorVerified = buf.readBoolean();
        int maxSize = buf.readVarInt(), rfPerPulse = buf.readVarInt(), absorberRate = buf.readVarInt();
        int ventBaseRate = buf.readVarInt(), ventRelativeRate = buf.readVarInt(), maxHeat = buf.readVarInt();
        int maxUnstableTicks = buf.readVarInt(), output = buf.readVarInt();
        boolean safeMode = buf.readBoolean();
        int safeModeCooldown = buf.readVarInt();

        int fuelCount = boundedCount(buf.readVarInt());
        var fuels = new ArrayList<FuelOption>(fuelCount);
        for (int i = 0; i < fuelCount; i++) {
            fuels.add(new FuelOption(buf.readUtf(MAX_STRING_LENGTH), buf.readVarInt()));
        }
        int coolantCount = boundedCount(buf.readVarInt());
        var coolants = new ArrayList<String>(coolantCount);
        for (int i = 0; i < coolantCount; i++) {
            coolants.add(buf.readUtf(MAX_STRING_LENGTH));
        }
        String issue = buf.readUtf(MAX_STRING_LENGTH);

        boolean accelCompatible = buf.readBoolean();
        boolean accelVerified = buf.readBoolean();
        String accelIssue = buf.readUtf(MAX_STRING_LENGTH);

        var ac = new AcceleratorConfig(
                buf.readVarInt(),
                buf.readDouble(),
                buf.readVarInt(),
                buf.readVarLong(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readDouble(),
                buf.readVarInt(),
                buf.readBoolean()
        );

        int recipeCount = boundedCount(buf.readVarInt());
        var recipes = new ArrayList<CollisionRecipe>(recipeCount);
        for (int i = 0; i < recipeCount; i++) {
            String id = buf.readUtf(MAX_STRING_LENGTH);
            List<String> inputA = readStringList(buf);
            List<String> inputB = readStringList(buf);
            String outId = buf.readUtf(MAX_STRING_LENGTH);
            int outCount = buf.readVarInt();
            int energy = buf.readVarInt();
            recipes.add(new CollisionRecipe(id, inputA, inputB, outId, outCount, energy));
        }

        return new ReactorConfigPayload(
                version, compatible, reactorVerified,
                maxSize, rfPerPulse, absorberRate,
                ventBaseRate, ventRelativeRate, maxHeat, maxUnstableTicks, output, safeMode, safeModeCooldown,
                fuels, coolants, issue,
                accelCompatible, accelVerified, accelIssue, ac, recipes
        );
    }

    private static void writeStringList(RegistryFriendlyByteBuf buf, List<String> list) {
        int n = Math.min(list.size(), MAX_INGREDIENT_OPTIONS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            buf.writeUtf(list.get(i), MAX_STRING_LENGTH);
        }
    }

    private static List<String> readStringList(RegistryFriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_INGREDIENT_OPTIONS) {
            throw new IllegalArgumentException("Invalid collision ingredient option count: " + n);
        }
        var out = new ArrayList<String>(n);
        for (int i = 0; i < n; i++) {
            out.add(buf.readUtf(MAX_STRING_LENGTH));
        }
        return out;
    }

    private static int boundedCount(int count) {
        if (count < 0 || count > MAX_RESOURCES) {
            throw new IllegalArgumentException("Invalid reactor resource count: " + count);
        }
        return count;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(ReactorConfigPayload payload, IPayloadContext context) {
        handleClient(payload, context, FMLEnvironment.dist);
    }

    static void handleClient(ReactorConfigPayload payload, IPayloadContext context, Dist dist) {
        if (dist == Dist.CLIENT) {
            context.enqueueWork(() -> com.justenoughoritech.client.ClientRuntimeConfig.accept(payload));
        }
    }
}
