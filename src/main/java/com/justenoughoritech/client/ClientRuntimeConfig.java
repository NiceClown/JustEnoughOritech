package com.justenoughoritech.client;

import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.network.ReactorConfigPayload;
import com.justenoughoritech.sim.ReactorConfig;

import java.util.List;

public final class ClientRuntimeConfig {
    public enum Compatibility { WAITING, VERIFIED, UNVERIFIED, INCOMPATIBLE }

    private static volatile ReactorConfigPayload snapshot;
    private static volatile Boolean runtimeCompatible;
    private static volatile String runtimeIssue;
    private static volatile Boolean acceleratorRuntimeCompatible;
    private static volatile String acceleratorRuntimeIssue;
    static volatile Runnable onStateInvalidated;

    private ClientRuntimeConfig() {}

    public static void accept(ReactorConfigPayload payload) {
        if (payload == null) return;
        snapshot = payload;
        runtimeCompatible = null;
        runtimeIssue = null;
        acceleratorRuntimeCompatible = null;
        acceleratorRuntimeIssue = null;
        Workbench.INSTANCE.invalidateServerState();
        Runnable hook = onStateInvalidated;
        if (hook != null) hook.run();
    }

    /** Forget the previous server session, e.g. when the client disconnects. */
    public static void reset() {
        snapshot = null;
        runtimeCompatible = null;
        runtimeIssue = null;
        acceleratorRuntimeCompatible = null;
        acceleratorRuntimeIssue = null;
        Workbench.INSTANCE.invalidateServerState();
        Runnable hook = onStateInvalidated;
        if (hook != null) hook.run();
    }

    public static void setRuntimeCheck(boolean compatible, String issue) {
        runtimeCompatible = compatible;
        runtimeIssue = issue;
    }

    public static void setAcceleratorRuntimeCheck(boolean compatible, String issue) {
        acceleratorRuntimeCompatible = compatible;
        acceleratorRuntimeIssue = issue;
    }

    public static String runtimeIssue() {
        if (runtimeIssue != null) return runtimeIssue;
        return snapshot == null || snapshot.compatibilityIssue().isBlank() ? null : snapshot.compatibilityIssue();
    }

    public static String acceleratorRuntimeIssue() {
        if (acceleratorRuntimeIssue != null) return acceleratorRuntimeIssue;
        return snapshot == null || snapshot.acceleratorIssue().isBlank() ? null : snapshot.acceleratorIssue();
    }

    public static ReactorConfigPayload snapshot() { return snapshot; }

    public static Compatibility compatibility() {
        if (snapshot == null) return Compatibility.WAITING;
        if (!snapshot.compatible() || Boolean.FALSE.equals(runtimeCompatible)) return Compatibility.INCOMPATIBLE;
        if (!snapshot.reactorPhysicsVerified()) return Compatibility.UNVERIFIED;
        return Compatibility.VERIFIED;
    }

    public static Compatibility acceleratorCompatibility() {
        if (snapshot == null) return Compatibility.WAITING;
        if (!snapshot.acceleratorCompatible() || Boolean.FALSE.equals(acceleratorRuntimeCompatible)) {
            return Compatibility.INCOMPATIBLE;
        }
        if (!snapshot.acceleratorPhysicsVerified()) return Compatibility.UNVERIFIED;
        return Compatibility.VERIFIED;
    }

    public static boolean isReactorUsable() {
        var c = compatibility();
        return c == Compatibility.VERIFIED || c == Compatibility.UNVERIFIED;
    }

    public static boolean isAcceleratorUsable() {
        var c = acceleratorCompatibility();
        return c == Compatibility.VERIFIED || c == Compatibility.UNVERIFIED;
    }

    public static ReactorConfig config() {
        if (snapshot == null || !snapshot.compatible()) return ReactorConfig.DEFAULT;
        return new ReactorConfig(snapshot.maxSize(), snapshot.rfPerPulse(), snapshot.absorberRate(), snapshot.ventBaseRate(),
                snapshot.ventRelativeRate(), snapshot.maxHeat(), snapshot.maxUnstableTicks(),
                snapshot.outputPerPort(), snapshot.safeMode(), snapshot.safeModeCooldown());
    }

    public static AcceleratorConfig acceleratorConfig() {
        if (snapshot == null || !snapshot.acceleratorCompatible()) return AcceleratorConfig.DEFAULT;
        return snapshot.acceleratorConfig();
    }

    public static List<ReactorConfigPayload.CollisionRecipe> collisionRecipes() {
        if (snapshot == null || !snapshot.acceleratorCompatible()) return List.of();
        return snapshot.collisionRecipes();
    }

    public static String latestCompatible() { return "2.0.0-exp17"; }
}
