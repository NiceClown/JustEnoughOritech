package com.justenoughoritech.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.justenoughoritech.JustEnoughOritech;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Local client UI preferences persisted in {@code config/just_enough_oritech/client_prefs.json}. */
public final class ClientPreferences {
    public static final ClientPreferences INSTANCE = new ClientPreferences(defaultPath());

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private boolean loaded;
    private AcceleratorRedstoneScreen.ViewMode redstoneViewMode = AcceleratorRedstoneScreen.ViewMode.DETAILED;
    private AcceleratorRedstoneScreen.CalibrationMethod redstoneFilterMethod = AcceleratorRedstoneScreen.CalibrationMethod.SIMPLE_DUST;
    private AcceleratorSimulatorWidget.UiMode acceleratorUiMode = AcceleratorSimulatorWidget.UiMode.SIMPLE;
    private boolean autoDesignRedstone = true;

    ClientPreferences(Path file) {
        this.file = file;
    }

    private static Path defaultPath() {
        try {
            return FMLPaths.CONFIGDIR.get().resolve("just_enough_oritech").resolve("client_prefs.json");
        } catch (Throwable ignored) {
            return Path.of("config", "just_enough_oritech", "client_prefs.json");
        }
    }

    public synchronized AcceleratorRedstoneScreen.ViewMode redstoneViewMode() {
        ensureLoaded();
        return redstoneViewMode;
    }

    public synchronized void setRedstoneViewMode(AcceleratorRedstoneScreen.ViewMode mode) {
        ensureLoaded();
        if (mode == null || mode == redstoneViewMode) return;
        redstoneViewMode = mode;
        save();
    }

    public synchronized AcceleratorRedstoneScreen.CalibrationMethod redstoneFilterMethod() {
        ensureLoaded();
        return redstoneFilterMethod;
    }

    public synchronized void setRedstoneFilterMethod(AcceleratorRedstoneScreen.CalibrationMethod method) {
        ensureLoaded();
        if (method == null || method == redstoneFilterMethod) return;
        redstoneFilterMethod = method;
        save();
    }

    public synchronized AcceleratorSimulatorWidget.UiMode acceleratorUiMode() {
        ensureLoaded();
        return acceleratorUiMode;
    }

    public synchronized void setAcceleratorUiMode(AcceleratorSimulatorWidget.UiMode mode) {
        ensureLoaded();
        if (mode == null || mode == acceleratorUiMode) return;
        acceleratorUiMode = mode;
        save();
    }

    public synchronized boolean autoDesignRedstone() {
        ensureLoaded();
        return autoDesignRedstone;
    }

    public synchronized void setAutoDesignRedstone(boolean enabled) {
        ensureLoaded();
        if (autoDesignRedstone == enabled) return;
        autoDesignRedstone = enabled;
        save();
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            var parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) return;
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has("redstoneViewMode") && obj.get("redstoneViewMode").isJsonPrimitive()) {
                redstoneViewMode = parseEnum(obj.get("redstoneViewMode").getAsString(),
                        AcceleratorRedstoneScreen.ViewMode.class, redstoneViewMode);
            }
            if (obj.has("redstoneFilterMethod") && obj.get("redstoneFilterMethod").isJsonPrimitive()) {
                redstoneFilterMethod = parseEnum(obj.get("redstoneFilterMethod").getAsString(),
                        AcceleratorRedstoneScreen.CalibrationMethod.class, redstoneFilterMethod);
            }
            boolean hasUiModeKey = obj.has("acceleratorUiMode") && obj.get("acceleratorUiMode").isJsonPrimitive();
            if (hasUiModeKey) {
                acceleratorUiMode = parseEnum(obj.get("acceleratorUiMode").getAsString(),
                        AcceleratorSimulatorWidget.UiMode.class, acceleratorUiMode);
            }
            if (hasUiModeKey && obj.has("autoDesignRedstone") && obj.get("autoDesignRedstone").isJsonPrimitive()) {
                autoDesignRedstone = obj.get("autoDesignRedstone").getAsBoolean();
            }
        } catch (Exception e) {
            JustEnoughOritech.LOGGER.debug("Ignoring unreadable client_prefs.json: {}", e.getMessage());
        }
    }

    private void save() {
        if (file == null) return;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("acceleratorUiMode", acceleratorUiMode.name());
            obj.addProperty("redstoneViewMode", redstoneViewMode.name());
            obj.addProperty("redstoneFilterMethod", redstoneFilterMethod.name());
            obj.addProperty("autoDesignRedstone", autoDesignRedstone);
            Files.writeString(file, GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (IOException e) {
            JustEnoughOritech.LOGGER.debug("Failed saving client_prefs.json: {}", e.getMessage());
        }
    }

    private static <E extends Enum<E>> E parseEnum(String name, Class<E> type, E fallback) {
        if (name == null) return fallback;
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
