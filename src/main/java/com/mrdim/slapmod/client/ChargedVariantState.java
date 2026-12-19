package com.mrdim.slapmod.client;

import com.mrdim.slapmod.common.ChargedVariant;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Client-side selected charged-slap variant. The choice is remembered across the selector
 * window and persisted to {@code config/slapmod-client.properties} across game restarts.
 */
public final class ChargedVariantState {
    private static final String FILE_NAME = "slapmod-client.properties";
    private static final String KEY = "chargedVariant";
    private static boolean loaded;
    private static ChargedVariant selected = ChargedVariant.EXCALIBUR_MORGAN;

    public static ChargedVariant getSelected() {
        ensureLoaded();
        return selected;
    }

    public static void setSelected(ChargedVariant variant) {
        ensureLoaded();
        if (variant == null) {
            variant = ChargedVariant.EXCALIBUR_MORGAN;
        }
        if (selected != variant) {
            selected = variant;
            save();
        }
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = configPath();
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            props.load(in);
            String name = props.getProperty(KEY, "");
            for (ChargedVariant variant : ChargedVariant.values()) {
                if (variant.name().equalsIgnoreCase(name)) {
                    selected = variant;
                    break;
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private static void save() {
        Path path = configPath();
        if (path == null) {
            return;
        }
        Properties props = new Properties();
        try {
            if (Files.isRegularFile(path)) {
                try (InputStream in = Files.newInputStream(path)) {
                    props.load(in);
                } catch (IOException ignored) {
                }
            }
            props.setProperty(KEY, selected.name());
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (OutputStream out = Files.newOutputStream(path)) {
                props.store(out, "Butt Slap client settings");
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private static Path configPath() {
        try {
            return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private ChargedVariantState() {}
}
