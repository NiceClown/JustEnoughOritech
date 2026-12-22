package com.justenoughoritech.compat;

import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Optional real-jar fixture shared by schema and physics tests. */
public final class OritechTestJar {
    private static final String NAME = "oritech-neoforge-1.21.1-1.2.13.jar";

    private OritechTestJar() {}

    public static Path require() throws IOException {
        String override = System.getProperty("jeo.oritech.jar", System.getenv("JEO_ORITECH_JAR"));
        if (override != null && !override.isBlank()) {
            Path jar = Path.of(override);
            assertTrue(Files.isRegularFile(jar), "Missing Oritech fixture: " + jar);
            return jar;
        }

        String root = System.getProperty("jeo.prism.instances");
        if (root == null || root.isBlank()) {
            String appData = System.getenv("APPDATA");
            if (appData != null) root = Path.of(appData, "PrismLauncher", "instances").toString();
        }
        if (root != null && Files.isDirectory(Path.of(root))) {
            try (var instances = Files.list(Path.of(root))) {
                var jar = instances.map(dir -> dir.resolve("minecraft/mods").resolve(NAME))
                        .filter(Files::isRegularFile).findFirst();
                if (jar.isPresent()) return jar.get();
            }
        }
        return Assumptions.abort("Set JEO_ORITECH_JAR to run tests against " + NAME);
    }
}
