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
    public static final AcceleratorConfig DEFAULT = new AcceleratorConfig(
            10, 2.5, 10, 5_000_000L,
            5_000, 10_000, 15_000,
            1_000_000, 1.0, 50_000,
            true
    );

    public boolean isValid() {
        return maxGateDist >= 2
                && Double.isFinite(bendFactor) && bendFactor > 0.0
                && accelerationRfCost >= 0
                && motorRfCapacity > 0L
                && netherPortalSpeed > 0
                && endPortalSpeed > 0
                && blackHoleSpeed > 0
                && collectorEnergyStorage > 0
                && Double.isFinite(tachyonCollisionEnergyFactor) && tachyonCollisionEnergyFactor >= 0.0
                && blackHoleTachyonEnergy >= 0;
    }

    /** Exact replica of Oritech {@code AcceleratorParticleLogic.getMaxGateDist(float)}. */
    public float maxGateDistanceFor(float speed) {
        return Math.clamp((float) Math.sqrt(Math.max(0f, speed)) / 2.0f, 2.0f, (float) maxGateDist);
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

    /** Exact replica of Oritech {@code ParticleAcceleratorBlockEntity.createCollisionParticles} ray count. */
    public static int tachyonRayCount(long collisionEnergy) {
        if (collisionEnergy <= 0L) return 0;
        return (int) (Math.sqrt(collisionEnergy) / 2.0 + 1.0);
    }

    /** Exact replica of Oritech {@code ParticleAcceleratorBlockEntity.createCollisionParticles} max ray range. */
    public static int tachyonMaxRange(long collisionEnergy) {
        return tachyonRayCount(collisionEnergy) / 3;
    }

    /** Exact replica of Oritech {@code ParticleAcceleratorBlockEntity.createCollisionParticles} total RF. */
    public long totalTachyonCollisionRf(long collisionEnergy) {
        if (collisionEnergy <= 0L) return 0L;
        double half = collisionEnergy / 2.0f;
        return (long) (Math.pow(half, 2.0) * (4.0 * tachyonCollisionEnergyFactor) * accelerationRfCost);
    }
}
