package com.justenoughoritech.network;

import com.justenoughoritech.compat.OritechTestJar;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsCompatibilityTest {
    @Test
    void reactorAndAcceleratorTargetsHaveValidSha256Hashes() {
        assertEquals(13, PhysicsCompatibility.reactorTargets().size());
        assertEquals(19, PhysicsCompatibility.acceleratorTargets().size());
        for (var target : PhysicsCompatibility.reactorTargets()) {
            assertTrue(target.classEntry().endsWith(".class"));
            assertFalse(target.methodName().isBlank());
            assertEquals(1, target.acceptedHashes().size());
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

    private static ClassWriter newClass(String name) {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name.replace('.', '/'), null, "java/lang/Object", null);
        return writer;
    }

    private static byte[] probe(boolean extraGuiMethod, int operation) {
        var writer = newClass("rearth.oritech.synthetic.PhysicsProbe");
        if (extraGuiMethod) {
            var gui = writer.visitMethod(Opcodes.ACC_PUBLIC, "gui", "()Ljava/lang/String;", null, null);
            gui.visitCode();
            gui.visitLdcInsn("new constant pool entry");
            gui.visitInsn(Opcodes.ARETURN);
            gui.visitMaxs(1, 1);
            gui.visitEnd();
        }
        if (operation != 0) {
            var tick = writer.visitMethod(Opcodes.ACC_PUBLIC, "serverTick", "(I)I", null, null);
            tick.visitCode();
            tick.visitVarInsn(Opcodes.ILOAD, 1);
            if (extraGuiMethod) {
                var label = new Label();
                tick.visitLabel(label);
                tick.visitLineNumber(42, label);
            }
            tick.visitLdcInsn(12345);
            tick.visitInsn(operation);
            tick.visitInsn(Opcodes.IRETURN);
            tick.visitMaxs(2, 2);
            tick.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void syntheticMethodLevelHashingIgnoresNonPhysicsChangesAndDetectsPhysicsMutations() throws IOException {
        byte[] v1 = probe(false, Opcodes.IMUL);
        byte[] v2NonPhysicsChanged = probe(true, Opcodes.IMUL);
        byte[] v3PhysicsMutated = probe(false, Opcodes.IADD);
        byte[] v4MissingMethod = probe(false, 0);
        var model = PhysicsCompatibility.parseClass(new ByteArrayInputStream(v1));
        String expectedHash = PhysicsCompatibility.hashNormalizedMethods(model, "serverTick");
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
    void realOritech1213VerifiesBothMachines() throws IOException {
        var classes = readAllTargetClasses(OritechTestJar.require());
        var loader = new StubControllerClassLoader(classes);
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkReactor(loader));
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkAccelerator(loader));
        withTccl(loader, () -> {
            assertTrue(PhysicsCompatibility.matchesReactorPhysics());
            assertTrue(PhysicsCompatibility.matchesAcceleratorPhysics());
        });

        classes.remove(PhysicsCompatibility.CONTROLLER_ENTRY);
        assertEquals(PhysicsCompatibility.Status.MISSING_API, PhysicsCompatibility.checkReactor(loader));
        assertEquals(PhysicsCompatibility.Status.VERIFIED, PhysicsCompatibility.checkAccelerator(loader));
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
        private static final byte[] STUB_CONTROLLER = newClass(PhysicsCompatibility.CONTROLLER_CLASS).toByteArray();
        private static final byte[] STUB_ACCEL = newClass(PhysicsCompatibility.ACCELERATOR_LOGIC_CLASS).toByteArray();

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
