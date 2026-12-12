package com.justenoughoritech.network;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsCompatibilityTest {
    private static final Path PRISM_INSTANCES = resolvePrismInstancesDir();
    private static final Path EXP12_JAR = PRISM_INSTANCES.resolve(
            Path.of("All the Mods 11 - ATM11(1)", "minecraft", "mods", "oritech-2.0.0-exp12.jar"));
    private static final Path EXP14_JAR = PRISM_INSTANCES.resolve(
            Path.of("FTB Evolution 2", "minecraft", "mods", "oritech-2.0.0-exp14.jar"));
    private static final Path LEGACY_1_2_13_JAR = PRISM_INSTANCES.resolve(
            Path.of("atm10aero+mymode", "minecraft", "mods", "oritech-neoforge-1.21.1-1.2.13.jar"));
    private static final Path EXP17_JAR = resolveOptionalJar("jeo.oritech.exp17.jar");

    private static Path resolveOptionalJar(String prop) {
        String value = System.getProperty(prop);
        return (value == null || value.isBlank()) ? null : Path.of(value);
    }

    private static Path resolvePrismInstancesDir() {
        String override = System.getProperty("jeo.prism.instances");
        if (override != null && !override.isBlank()) return Path.of(override);
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) return Path.of(appData, "PrismLauncher", "instances");
        return Path.of(System.getProperty("user.home", "."), "AppData", "Roaming", "PrismLauncher", "instances");
    }

    @Test
    void reactorAndAcceleratorTargetsHaveValidSha256Hashes() {
        assertEquals(13, PhysicsCompatibility.reactorTargets().size());
        assertEquals(19, PhysicsCompatibility.acceleratorTargets().size());
        for (var target : PhysicsCompatibility.reactorTargets()) {
            assertTrue(target.classEntry().endsWith(".class"));
            assertFalse(target.methodName().isBlank());
            assertEquals(1, target.acceptedHashes().size(), "Reactor methods share a single normalized hash across exp12-exp17");
            for (String h : target.acceptedHashes()) {
                assertTrue(h.matches("[0-9a-f]{64}"), "Invalid SHA-256: " + target);
            }
        }
        for (var target : PhysicsCompatibility.acceleratorTargets()) {
            assertTrue(target.classEntry().endsWith(".class"));
            assertFalse(target.acceptedHashes().isEmpty());
            for (String h : target.acceptedHashes()) {
                assertTrue(h.matches("[0-9a-f]{64}"), "Invalid SHA-256: " + target);
            }
        }
    }

    @Test
    void nullEmptyAndBrokenClassLoadersReturnMissingApi() {
        assertEquals(PhysicsCompatibility.Status.MISSING_API, PhysicsCompatibility.checkReactor(null));
        assertEquals(PhysicsCompatibility.Status.MISSING_API, PhysicsCompatibility.checkReactor(new MapClassLoader(Map.of())));
        assertEquals(PhysicsCompatibility.Status.MISSING_API, PhysicsCompatibility.checkAccelerator(null));
        assertFalse(PhysicsCompatibility.matchesExp12(null));

        ClassLoader broken = new ClassLoader(null) {
            @Override public InputStream getResourceAsStream(String name) {
                return new InputStream() {
                    @Override public int read() throws IOException {
                        throw new IOException("Simulated corrupt jar entry for " + name);
                    }
                };
            }
        };
        assertEquals(PhysicsCompatibility.Status.MISSING_API, PhysicsCompatibility.checkReactor(broken));
    }

    @Test
    void syntheticMethodLevelHashingIgnoresNonPhysicsChangesAndDetectsPhysicsMutations() {
        ClassDesc desc = ClassDesc.of("rearth.oritech.synthetic.PhysicsProbe");
        byte[] v1 = ClassFile.of().build(desc, cb -> {
            cb.withMethodBody("serverTick", MethodTypeDesc.ofDescriptor("(I)I"), ClassFile.ACC_PUBLIC, code -> {
                code.iload(1).iconst_2().imul().ireturn();
            });
            cb.withMethodBody("init", MethodTypeDesc.ofDescriptor("()V"), ClassFile.ACC_PUBLIC, code -> {
                code.return_();
            });
        });

        // v2 modifies non-physics init() AND adds an unrelated GUI method (shifts constant pool!)
        byte[] v2NonPhysicsChanged = ClassFile.of().build(desc, cb -> {
            cb.withMethodBody("extraGuiMethod", MethodTypeDesc.ofDescriptor("()Ljava/lang/String;"), ClassFile.ACC_PUBLIC, code -> {
                code.ldc("new-constant-pool-entry").areturn();
            });
            cb.withMethodBody("init", MethodTypeDesc.ofDescriptor("()V"), ClassFile.ACC_PUBLIC, code -> {
                code.iconst_1().pop().return_();
            });
            cb.withMethodBody("serverTick", MethodTypeDesc.ofDescriptor("(I)I"), ClassFile.ACC_PUBLIC, code -> {
                code.iload(1).iconst_2().imul().ireturn();
            });
        });

        // v3 mutates serverTick physics (imul -> iadd)
        byte[] v3PhysicsMutated = ClassFile.of().build(desc, cb -> {
            cb.withMethodBody("serverTick", MethodTypeDesc.ofDescriptor("(I)I"), ClassFile.ACC_PUBLIC, code -> {
                code.iload(1).iconst_2().iadd().ireturn();
            });
            cb.withMethodBody("init", MethodTypeDesc.ofDescriptor("()V"), ClassFile.ACC_PUBLIC, code -> {
                code.return_();
            });
        });

        // v4 removes serverTick completely -> MISSING_API
        byte[] v4MissingMethod = ClassFile.of().build(desc, cb -> {
            cb.withMethodBody("init", MethodTypeDesc.ofDescriptor("()V"), ClassFile.ACC_PUBLIC, code -> {
                code.return_();
            });
        });

        ClassModel m1 = ClassFile.of().parse(v1);
        String expectedHash = PhysicsCompatibility.hashNormalizedMethods(m1, "serverTick");
        assertNotNull(expectedHash);

        String entry = "rearth/oritech/synthetic/PhysicsProbe.class";
        var targets = List.of(new PhysicsCompatibility.MethodTarget(entry, "serverTick", Set.of(expectedHash)));

        assertEquals(PhysicsCompatibility.Status.VERIFIED,
                PhysicsCompatibility.checkTargets(new MapClassLoader(Map.of(entry, v1)), targets));
        assertEquals(PhysicsCompatibility.Status.VERIFIED,
                PhysicsCompatibility.checkTargets(new MapClassLoader(Map.of(entry, v2NonPhysicsChanged)), targets),
                "Non-physics method edits and constant-pool shifts must remain VERIFIED");
        assertEquals(PhysicsCompatibility.Status.UNVERIFIED_HASH,
                PhysicsCompatibility.checkTargets(new MapClassLoader(Map.of(entry, v3PhysicsMutated)), targets),
                "Physics instruction change must return soft UNVERIFIED_HASH");
        assertEquals(PhysicsCompatibility.Status.MISSING_API,
                PhysicsCompatibility.checkTargets(new MapClassLoader(Map.of(entry, v4MissingMethod)), targets),
                "Missing physics method must return hard MISSING_API");
    }

    @Test
    void resolveControllerLoaderFallsBackWhenTcclMissesOrIsNull() throws Exception {
        ClassLoader empty = new MapClassLoader(Map.of());
        ClassLoader primaryHit = new StubControllerClassLoader(Map.of());
        ClassLoader fallbackHit = new StubControllerClassLoader(Map.of());

        assertSame(primaryHit, PhysicsCompatibility.resolveControllerLoader(primaryHit, empty));
        assertSame(fallbackHit, PhysicsCompatibility.resolveControllerLoader(empty, fallbackHit));
        assertSame(fallbackHit, PhysicsCompatibility.resolveControllerLoader(null, fallbackHit));
        assertThrows(ClassNotFoundException.class,
                () -> PhysicsCompatibility.resolveControllerLoader(empty, empty));
    }

    @Test
    void realExp12AndExp17JarsPassBothReactorAndAcceleratorMethodChecks() throws IOException {
        Assumptions.assumeTrue(EXP17_JAR != null && Files.isRegularFile(EXP17_JAR),
                "Real oritech-2.0.0-exp17.jar not supplied via -Djeo.oritech.exp17.jar");
        Map<String, byte[]> exp17Classes = readAllTargetClasses(EXP17_JAR);
        var exp17Loader = new StubControllerClassLoader(exp17Classes);
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkReactor(exp17Loader));
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkAccelerator(exp17Loader));
        withTccl(exp17Loader, () -> {
            assertTrue(PhysicsCompatibility.matchesExp12());
            assertTrue(PhysicsCompatibility.matchesAcceleratorPhysics());
        });

        if (Files.isRegularFile(EXP12_JAR)) {
            Map<String, byte[]> exp12Classes = readAllTargetClasses(EXP12_JAR);
            var exp12Loader = new StubControllerClassLoader(exp12Classes);
            assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkReactor(exp12Loader));
            assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkAccelerator(exp12Loader));
            // Confirm reactor hashes are 100% identical between exp12 and exp17!
            assertEquals(
                    PhysicsCompatibility.computeTargetHashes(exp12Loader, PhysicsCompatibility.reactorTargets()),
                    PhysicsCompatibility.computeTargetHashes(exp17Loader, PhysicsCompatibility.reactorTargets())
            );
        }
    }

    @Test
    void realExp14JarPassesMethodChecks() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(EXP14_JAR), "FTB Evo 2 oritech-2.0.0-exp14.jar not present");
        Map<String, byte[]> classes = readAllTargetClasses(EXP14_JAR);
        var loader = new StubControllerClassLoader(classes);
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkReactor(loader));
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkAccelerator(loader));
    }

    @Test
    void realLegacy1213JarReturnsMissingApi() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(LEGACY_1_2_13_JAR), "Legacy 1.2.13 jar not present");
        Map<String, byte[]> classes = readAllTargetClasses(LEGACY_1_2_13_JAR);
        assertEquals(PhysicsCompatibility.Status.MISSING_API, PhysicsCompatibility.checkReactor(new MapClassLoader(classes)));
    }

    private static Map<String, byte[]> readAllTargetClasses(Path jarPath) throws IOException {
        var result = new HashMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            for (var t : PhysicsCompatibility.reactorTargets()) readEntry(zip, t.classEntry(), result);
            for (var t : PhysicsCompatibility.acceleratorTargets()) readEntry(zip, t.classEntry(), result);
        }
        return result;
    }

    private static void readEntry(ZipFile zip, String entryName, Map<String, byte[]> out) throws IOException {
        if (out.containsKey(entryName)) return;
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) return;
        try (InputStream in = zip.getInputStream(entry)) {
            out.put(entryName, in.readAllBytes());
        }
    }

    private static void withTccl(ClassLoader loader, Runnable action) {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            action.run();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private static class MapClassLoader extends ClassLoader {
        private final Map<String, byte[]> resources;

        MapClassLoader(Map<String, byte[]> resources) {
            super(null);
            this.resources = resources;
        }

        @Override public InputStream getResourceAsStream(String name) {
            byte[] data = resources.get(name);
            return data == null ? null : new ByteArrayInputStream(data);
        }
    }

    private static final class StubControllerClassLoader extends MapClassLoader {
        private static final byte[] STUB_CONTROLLER = ClassFile.of().build(
                ClassDesc.of(PhysicsCompatibility.CONTROLLER_CLASS), cb -> {});
        private static final byte[] STUB_ACCEL = ClassFile.of().build(
                ClassDesc.of(PhysicsCompatibility.ACCELERATOR_LOGIC_CLASS), cb -> {});

        StubControllerClassLoader(Map<String, byte[]> resources) {
            super(resources);
        }

        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (PhysicsCompatibility.CONTROLLER_CLASS.equals(name)) {
                return defineClass(name, STUB_CONTROLLER, 0, STUB_CONTROLLER.length);
            }
            if (PhysicsCompatibility.ACCELERATOR_LOGIC_CLASS.equals(name)) {
                return defineClass(name, STUB_ACCEL, 0, STUB_ACCEL.length);
            }
            throw new ClassNotFoundException(name);
        }
    }
}
