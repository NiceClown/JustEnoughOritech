package com.justenoughoritech.network;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Verifies reactor and accelerator physics using normalized SHA-256 fingerprints.
 * Only selected methods contribute, so unrelated edits, debug tables, frame data
 * and constant-pool reordering do not invalidate known physics.
 */
public final class PhysicsCompatibility {
    public enum Status { VERIFIED, UNVERIFIED_HASH, MISSING_API }

    public record MethodTarget(String classEntry, String methodName, Set<String> acceptedHashes) {
        public MethodTarget {
            acceptedHashes = acceptedHashes == null ? Set.of() : Set.copyOf(acceptedHashes);
        }
    }

    static final String CONTROLLER_CLASS = "rearth.oritech.block.entity.reactor.ReactorControllerBlockEntity";
    static final String ACCELERATOR_LOGIC_CLASS = "rearth.oritech.block.entity.accelerator.AcceleratorParticleLogic";
    static final String CONTROLLER_ENTRY = "rearth/oritech/block/entity/reactor/ReactorControllerBlockEntity.class";

    private static final String FUEL_PORT_ENTRY = "rearth/oritech/block/entity/reactor/ReactorFuelPortEntity.class";
    private static final String COOLANT_PORT_ENTRY = "rearth/oritech/block/entity/reactor/ReactorAbsorberPortEntity.class";
    private static final String ROD_BLOCK_ENTRY = "rearth/oritech/block/blocks/reactor/ReactorRodBlock.class";
    private static final String ABSORBER_BLOCK_ENTRY = "rearth/oritech/block/blocks/reactor/ReactorAbsorberBlock.class";
    private static final String VENT_BLOCK_ENTRY = "rearth/oritech/block/blocks/reactor/ReactorHeatVentBlock.class";

    private static final String ACCEL_LOGIC_ENTRY = "rearth/oritech/block/entity/accelerator/AcceleratorParticleLogic.class";
    private static final String ACCEL_ENTITY_ENTRY = "rearth/oritech/block/entity/accelerator/AcceleratorControllerBlockEntity.class";
    private static final String ACCEL_SENSOR_ENTRY = "rearth/oritech/block/entity/accelerator/AcceleratorSensorBlockEntity.class";
    private static final String TACHYON_ENTITY_ENTRY = "rearth/oritech/block/entity/accelerator/ParticleCollectorBlockEntity.class";
    private static final String ACCEL_RING_ENTRY = "rearth/oritech/block/blocks/accelerator/AcceleratorRingBlock.class";

    /** Normalized method hashes from Oritech NeoForge 1.21.1-1.2.13. */
    static final List<MethodTarget> REACTOR_TARGETS = List.of(
            target(CONTROLLER_ENTRY, "serverTick", "88d6c7586a11cd8548f0f7d649f99799ec0df020d61aa37b76f7aced3ce4a5ec"),
            target(CONTROLLER_ENTRY, "isDisabled", "071fc8b3924209f1df9f92caa6bfe83625a9338b630a0222d8514a67fd365925"),
            target(CONTROLLER_ENTRY, "disableReactor", "a737619d3c0d7305c4dfd99df9952eb2922d60d625d0b9d8b7038200999e41e2"),
            target(CONTROLLER_ENTRY, "outputEnergy", "4fc084cacf5db081938ad1ffaa6c93f29b812fe0fdf8e149c88e204f8b12cdd4"),
            target(CONTROLLER_ENTRY, "expandWall", "faa3113b08299f682680df7066e99704647ac39d71d0d9120b40c920fcac153a"),
            target(FUEL_PORT_ENTRY, "tryConsumeFuel", "24e2bf3e9c3dfd7677a50d624c2d10a6abcaf77579347d4d6b2705f7a2d3f675"),
            target(COOLANT_PORT_ENTRY, "getAvailableFuel", "36c01e029f211fec75ccb00bd4ec6ebe065097253adbfdcc530edb056028ec14"),
            target(COOLANT_PORT_ENTRY, "consumeFuel", "728d2c1186e8a64aa63a494b98e1858e2c51cda419f9499915ab70240e5408bc"),
            target(ROD_BLOCK_ENTRY, "getRodCount", "dfd56fc418be8d8c6c09b1699bb243effc394e4d5061983bd3f9ba46ccb9197b"),
            target(ROD_BLOCK_ENTRY, "getInternalPulseCount", "00145a43410ab8c91a66330fe83c05ebc4fa74a8f7b870f2fc040b5e285ace3a"),
            target(ROD_BLOCK_ENTRY, "requiredStackCeiling", "131de26db3ef149fcc80ed51e3fd4cf974ffa7f5bb638f34c51460cf201640a7"),
            target(ABSORBER_BLOCK_ENTRY, "requiredStackCeiling", "6a4860058b2fdb2f3f4962a4edcc42c15841d7601274dbb309ec0e1f449ff7c8"),
            target(VENT_BLOCK_ENTRY, "validForWalls", "23e490c3d5a6ddd3a85ee20f3bcf63aefef415b96e31347c12eeb3a5bdad808a")
    );

    static final List<MethodTarget> ACCELERATOR_TARGETS = List.of(
            target(ACCEL_LOGIC_ENTRY, "update", "090216f3aa23aa988e4a88897e8e6cc779185b052dcda7718faebe3464eb2b3b"),
            target(ACCEL_LOGIC_ENTRY, "calculateCollision", "8cef4dbd0eff0dff2c28b2d876c19dd9f99bf34c67f8ab8c9ec135475de03645"),
            target(ACCEL_LOGIC_ENTRY, "updateParticleCollision", "8c61771f4f04bbd985166f7cf121a85e91457eefddf4ecd18ad5199dd91defd1"),
            target(ACCEL_LOGIC_ENTRY, "getGateExitDirection", "12557289b52a377f129096cc22e2f39bd12e7a81d33afeb46d9d47c3f9f27fb6"),
            target(ACCEL_LOGIC_ENTRY, "getMaxGateDist", "1716b913f04df9c0ed0d78396e638caef25bdb59f502abe01d83d7a359e1d54a"),
            target(ACCEL_LOGIC_ENTRY, "getRequiredBendDist", "e05106ce59f99c376d10573e70b51b1810b8f929f7b12dfcf8a5ee5d60aaa1ac"),
            target(ACCEL_LOGIC_ENTRY, "getParticleBendDist", "3b05ce58f93c037f4e8c7403b749d3e471b901c8bff085ef7043c08e893b3be3"),
            target(ACCEL_LOGIC_ENTRY, "findNextGate", "cd98063d060ed5b2e23874efeb1ab34299f11a02e693df54a427b754fd099fef"),
            target(ACCEL_ENTITY_ENTRY, "tick", "11b3e039e03ad9ca924050e6f09563f78d3912d9bdba2f3f097715daf6fd276f"),
            target(ACCEL_ENTITY_ENTRY, "injectParticle", "6e4b876dcbbc1f2192e1710d69c7ed1a4ca1e5aa054ac26b758e8aa09ab4d5f7"),
            target(ACCEL_ENTITY_ENTRY, "onParticleCollided", "94af2fbd6c0b94b2d619f8ca9889bf5a54fbbe5f15cb560b303cd3406a5dc571"),
            target(ACCEL_ENTITY_ENTRY, "createCollisionParticles", "c2f2aa0d1cfe893cc557d33466d32bc1a41596eb8cdbdab65e2c3f4cb57c6d81"),
            target(ACCEL_ENTITY_ENTRY, "tryCraftResult", "a5d3cfc4dbb6b17763b662950236e864122ccfa1ab68acccc510bf64dd5cdba0"),
            target(ACCEL_ENTITY_ENTRY, "handleParticleBlockCollision", "706b1920730c86744906d06306d3dca1a192d49a83df08935ac54f9e6af0c7de"),
            target(ACCEL_ENTITY_ENTRY, "handleParticleMotorInteraction", "925ebf0011dd59b691184597926e42e02f45908ce844dd91afaaf9138e444c9d"),
            target(ACCEL_SENSOR_ENTRY, "measureParticle", "a64f604db9c1965002bda078ea3dc2f26dd6fa8bd9b96be9d108ab64fcd9bb28"),
            target(ACCEL_SENSOR_ENTRY, "getComparatorOutput", "a75b680649fb50e5b228b8b40e89f89a9021dbfe3a851d8bf1e2e864804123f9"),
            target(TACHYON_ENTITY_ENTRY, "onParticleCollided", "31c69a9ee9ca6423dbd97f8c7eca7a028a88d8c921a768387e5f3ef304449cd2"),
            target(ACCEL_RING_ENTRY, "neighborChanged", "f34662b838a81cc609983f80539f7ef75a416d58e39cc7ac8033f13723e21e34")
    );

    private PhysicsCompatibility() {}

    private static MethodTarget target(String classEntry, String methodName, String hash) {
        return new MethodTarget(classEntry, methodName, Set.of(hash));
    }

    static List<MethodTarget> reactorTargets() { return REACTOR_TARGETS; }
    static List<MethodTarget> acceleratorTargets() { return ACCELERATOR_TARGETS; }

    public static Status checkReactor() {
        try {
            ClassLoader loader = resolveLoader(CONTROLLER_CLASS,
                    Thread.currentThread().getContextClassLoader(),
                    PhysicsCompatibility.class.getClassLoader());
            return checkTargets(loader, REACTOR_TARGETS);
        } catch (Exception | LinkageError exception) {
            return Status.MISSING_API;
        }
    }

    public static Status checkAccelerator() {
        try {
            ClassLoader loader = resolveLoader(ACCELERATOR_LOGIC_CLASS,
                    Thread.currentThread().getContextClassLoader(),
                    PhysicsCompatibility.class.getClassLoader());
            return checkTargets(loader, ACCELERATOR_TARGETS);
        } catch (Exception | LinkageError exception) {
            return Status.MISSING_API;
        }
    }

    public static boolean matchesReactorPhysics() {
        return checkReactor() == Status.VERIFIED;
    }

    public static boolean matchesAcceleratorPhysics() {
        return checkAccelerator() == Status.VERIFIED;
    }

    static Status checkReactor(ClassLoader loader) {
        return checkTargets(loader, REACTOR_TARGETS);
    }

    static Status checkAccelerator(ClassLoader loader) {
        return checkTargets(loader, ACCELERATOR_TARGETS);
    }

    static Status checkTargets(ClassLoader loader, List<MethodTarget> targets) {
        if (loader == null || targets == null || targets.isEmpty()) return Status.MISSING_API;
        var hashes = computeTargetHashes(loader, targets);
        boolean hashMismatch = false;
        for (MethodTarget target : targets) {
            String actual = hashes.get(target.classEntry() + "#" + target.methodName());
            if (actual == null) return Status.MISSING_API;
            if (!target.acceptedHashes().contains(actual)) hashMismatch = true;
        }
        return hashMismatch ? Status.UNVERIFIED_HASH : Status.VERIFIED;
    }

    static ClassNode parseClass(InputStream stream) throws IOException {
        var node = new ClassNode();
        new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    /**
     * Re-emit just the selected overloads into a fresh constant pool in descriptor order.
     * ASM resolves symbolic references, jump offsets and bootstrap arguments. The resulting
     * bytes are only hash input, so omit annotations, stack maps and derived stack sizes.
     */
    static String hashNormalizedMethods(ClassNode model, String methodName) {
        var methods = model.methods.stream().filter(m -> methodName.equals(m.name))
                .sorted(Comparator.comparing(m -> m.desc)).toList();
        if (methods.isEmpty()) return null;

        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "Physics", null, "java/lang/Object", null);
        for (MethodNode method : methods) {
            var out = writer.visitMethod(method.access & Opcodes.ACC_STATIC, method.name, method.desc, null, null);
            out.visitCode();
            for (var handler : method.tryCatchBlocks) handler.accept(out);
            method.instructions.accept(out);
            out.visitMaxs(0, 0);
            out.visitEnd();
        }
        writer.visitEnd();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(writer.toByteArray()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static ClassLoader resolveControllerLoader(ClassLoader primary, ClassLoader fallback) throws ClassNotFoundException {
        return resolveLoader(CONTROLLER_CLASS, primary, fallback);
    }

    static ClassLoader resolveLoader(String probeClass, ClassLoader primary, ClassLoader fallback)
            throws ClassNotFoundException {
        if (primary != null) {
            try {
                return Class.forName(probeClass, false, primary).getClassLoader();
            } catch (ClassNotFoundException ignored) {
                // Fall back to the mod classloader when invoked from a thread without NeoForge's TCCL.
            }
        }
        return Class.forName(probeClass, false, fallback).getClassLoader();
    }

    /** Utility used by build/test tooling to inspect normalized method hashes for a given classloader. */
    static Map<String, String> computeTargetHashes(ClassLoader loader, List<MethodTarget> targets) {
        var out = new LinkedHashMap<String, String>();
        var parsedCache = new HashMap<String, ClassNode>();
        for (MethodTarget target : targets) {
            String key = target.classEntry() + "#" + target.methodName();
            try {
                ClassNode model = parsedCache.get(target.classEntry());
                if (model == null) {
                    try (InputStream stream = loader.getResourceAsStream(target.classEntry())) {
                        if (stream == null) {
                            out.put(key, null);
                            continue;
                        }
                        model = parseClass(stream);
                        parsedCache.put(target.classEntry(), model);
                    }
                }
                out.put(key, hashNormalizedMethods(model, target.methodName()));
            } catch (Exception | LinkageError e) {
                out.put(key, null);
            }
        }
        return out;
    }
}
