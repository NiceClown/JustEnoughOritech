package com.justenoughoritech.accel;

/** Runtime server configuration for Oritech's Particle Accelerator (synced from {@code OritechConfig}). */
public record AcceleratorConfig(
        int maxGateDist,
        double bendFactor,
        int accelerationRfCost,
        long motorRfCapacity,
        int netherPortalSpeed,
        int endPortalSpeed,
        int blackHoleSpeed,
        int collectorEnergyStorage,
        double tachyonCollisionEnergyFactor,
        int blackHoleTachyonEnergy,
        boolean bendTripleMin
) {
    public static final int MAX_DESIGN_TARGET = 100_000;

    public static final AcceleratorConfig DEFAULT = new AcceleratorConfig(
            10, 2.5, 10, 5_000_000L,
            5_000, 10_000, 15_000,
            1_000_000, 1.0, 50_000,
            false
    );

    public boolean isValid() {
        return maxGateDist >= 2
                && Double.isFinite(bendFactor) && bendFactor > 0.0
                && accelerationRfCost >= 0
                && motorRfCapacity >= 0L
                && netherPortalSpeed >= 0
                && endPortalSpeed >= 0
                && blackHoleSpeed >= 0
                && collectorEnergyStorage >= 0
                && Double.isFinite(tachyonCollisionEnergyFactor) && tachyonCollisionEnergyFactor >= 0.0
                && blackHoleTachyonEnergy >= 0;
    }

    /** Exact replica of Oritech {@code AcceleratorParticleLogic.getMaxGateDist(float)}. */
    public float maxGateDistanceFor(float speed) {
        float hi = Math.max(1.0f, (float) maxGateDist);
        return Math.clamp((float) Math.sqrt(Math.max(0f, speed)) / 2.0f, Math.min(2.0f, hi), hi);
    }

    /** Minimum integer threshold satisfying Oritech's strict {@code > configured} check without overflow. */
    public static int requiredStrictThreshold(int configured) {
        if (configured < 0) return 1;
        if (configured >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return Math.max(1, configured + 1);
    }

    /** Minimum collision energy (J) to spawn a Nether Portal ({@code collisionEnergy > netherPortalRequiredSpeed}). */
    public int requiredNetherPortalEnergy() {
        return Math.max(2, requiredStrictThreshold(netherPortalSpeed));
    }

    /** Minimum collision energy (J) to spawn an End Portal ({@code collisionEnergy > endPortalRequiredSpeed}). */
    public int requiredEndPortalEnergy() {
        return Math.max(2, requiredStrictThreshold(endPortalSpeed));
    }

    /** Minimum exit beam speed (m/s) to create a Black Hole ({@code particleSpeed > blackHoleRequiredSpeed}). */
    public int requiredBlackHoleSpeed() {
        return requiredStrictThreshold(blackHoleSpeed);
    }

    /** Whether the given special goal is reachable within {@link #MAX_DESIGN_TARGET} (omits Integer.MAX_VALUE disabled goals). */
    public boolean isSpecialGoalEnabled(AcceleratorDesigner.GoalMode mode) {
        if (mode == null) return true;
        return switch (mode) {
            case COLLISION_RECIPE, CUSTOM_SPEED -> true;
            case NETHER_PORTAL -> netherPortalSpeed >= 0 && netherPortalSpeed < MAX_DESIGN_TARGET;
            case END_PORTAL -> endPortalSpeed >= 0 && endPortalSpeed < MAX_DESIGN_TARGET;
            case BLACK_HOLE -> blackHoleSpeed >= 0 && blackHoleSpeed < MAX_DESIGN_TARGET;
        };
    }

    /** Exact replica of Oritech {@code AcceleratorParticleLogic.getRequiredBendDist(float)}. */
    public float requiredBendDistanceFor(float speed) {
        return (float) (Math.sqrt(Math.max(0f, speed)) / bendFactor);
    }

    /** Exact replica of Oritech {@code AcceleratorParticleLogic.getParticleBendDist(float, float)}. */
    public float particleBendDistance(float a, float b) {
        if (bendTripleMin) {
            return 3.0f * Math.min(a, b) + Math.max(a, b);
        }
        return a + b;
    }

    /** Exact replica of Oritech {@code AcceleratorSensorBlockEntity.getComparatorOutput()}. */
    public static int sensorComparatorOutput(double speed) {
        if (speed <= 0.0) return 0;
        if (speed <= 10.0) return 1;
        if (speed <= 50.0) return 2;
        if (speed <= 75.0) return 3;
        if (speed <= 100.0) return 4;
        if (speed <= 150.0) return 5;
        if (speed <= 250.0) return 6;
        if (speed <= 500.0) return 7;
        if (speed <= 750.0) return 8;
        if (speed <= 1_000.0) return 9;
        if (speed <= 2_500.0) return 10;
        if (speed <= 5_000.0) return 11;
        if (speed <= 7_500.0) return 12;
        if (speed <= 10_000.0) return 13;
        if (speed <= 15_000.0) return 14;
        return 15;
    }

    /** Exact lower speed bound (inclusive, m/s) guaranteed when Oritech's sensor outputs {@code level}. */
    public static int minSpeedForComparator(int level) {
        return switch (Math.clamp(level, 0, 15)) {
            case 0 -> 0;
            case 1 -> 1;
            case 2 -> 11;
            case 3 -> 51;
            case 4 -> 76;
            case 5 -> 101;
            case 6 -> 151;
            case 7 -> 251;
            case 8 -> 501;
            case 9 -> 751;
            case 10 -> 1_001;
            case 11 -> 2_501;
            case 12 -> 5_001;
            case 13 -> 7_501;
            case 14 -> 10_001;
            default -> 15_001;
        };
    }

    /** Exact upper speed bound (inclusive, m/s) for sensor comparator {@code level} ({@code Integer.MAX_VALUE} for 15). */
    public static int maxSpeedForComparator(int level) {
        return switch (Math.clamp(level, 0, 15)) {
            case 0 -> 0;
            case 1 -> 10;
            case 2 -> 50;
            case 3 -> 75;
            case 4 -> 100;
            case 5 -> 150;
            case 6 -> 250;
            case 7 -> 500;
            case 8 -> 750;
            case 9 -> 1_000;
            case 10 -> 2_500;
            case 11 -> 5_000;
            case 12 -> 7_500;
            case 13 -> 10_000;
            case 14 -> 15_000;
            default -> Integer.MAX_VALUE;
        };
    }

    /**
     * Minimum comparator level (1..15) that <em>guarantees</em> particle speed {@code >= targetSpeed}.
     * Note: Oritech outputs level 14 for {@code 10001..15000 m/s}, so guaranteeing {@code >= 15000} requires level 15!
     */
    public static int guaranteedTriggerComparator(int targetSpeed) {
        if (targetSpeed <= 1) return 1;
        for (int level = 1; level <= 15; level++) {
            if (minSpeedForComparator(level) >= targetSpeed) return level;
        }
        return 15;
    }

    /** Exact replica of Oritech {@code AcceleratorControllerBlockEntity.createCollisionParticles} ray count. */
    public static int tachyonRayCount(long collisionEnergy) {
        if (collisionEnergy <= 0L) return 0;
        return (int) (Math.sqrt(collisionEnergy) / 2.0 + 1.0);
    }

    /** Exact replica of Oritech {@code AcceleratorControllerBlockEntity.createCollisionParticles} max ray range. */
    public static int tachyonMaxRange(long collisionEnergy) {
        return tachyonRayCount(collisionEnergy) / 3;
    }

    /** Exact replica of Oritech {@code AcceleratorControllerBlockEntity.createCollisionParticles} total RF. */
    public long totalTachyonCollisionRf(long collisionEnergy) {
        if (collisionEnergy <= 0L) return 0L;
        double half = collisionEnergy / 2.0f;
        // Oritech narrows the total to an int before dividing it among the rays.
        return (int) (Math.pow(half, 2.0) * (4.0 * tachyonCollisionEnergyFactor) * accelerationRfCost);
    }
}
