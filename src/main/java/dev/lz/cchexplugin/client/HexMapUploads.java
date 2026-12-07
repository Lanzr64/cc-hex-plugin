package dev.lz.cchexplugin.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class HexMapUploads {
    private static final Set<Path> EDITED = ConcurrentHashMap.newKeySet();

    private HexMapUploads() {}

    static void recordEdit(Path map) {
        EDITED.add(map.toAbsolutePath().normalize());
        try {
            CompilerWorkspace.writeText(editRecord(map), "edited\n", true);
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not persist the hexMap edit record for {}", map, e);
        }
    }

    static boolean hasEdits(Path map) {
        return EDITED.contains(map.toAbsolutePath().normalize()) || Files.isRegularFile(editRecord(map));
    }

    private static Path editRecord(Path map) {
        return map.resolveSibling(".hexMap-client-edited");
    }

    static boolean enabled(Minecraft minecraft) {
        try {
            return Files.readString(setting(minecraft)).trim().equals("true");
        } catch (IOException e) {
            return false;
        }
    }

    static void setEnabled(Minecraft minecraft, boolean enabled) throws IOException {
        CompilerWorkspace.writeText(setting(minecraft), Boolean.toString(enabled), true);
    }

    private static Path setting(Minecraft minecraft) {
        return minecraft.gameDirectory.toPath().resolve("config/cc-hex-plugin-auto-upload.txt");
    }
}
