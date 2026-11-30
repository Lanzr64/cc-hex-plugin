package dev.lz.cchexplugin.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class CompilerWorkspace {
    private static final Logger LOGGER = LogUtils.getLogger();

    private CompilerWorkspace() {}

    static Path directory(Minecraft minecraft) {
        try {
            Path selected = Path.of(Files.readString(selectionFile(minecraft)));
            if (selected.isAbsolute()) return selected.normalize();
            LOGGER.warn("Ignoring a relative HexCastCompiler workspace path");
        } catch (NoSuchFileException ignored) {
            // No workspace override has been saved for this instance.
        } catch (IOException | InvalidPathException e) {
            LOGGER.warn("Could not load the HexCastCompiler workspace path", e);
        }
        return defaultDirectory(minecraft);
    }

    static Path defaultDirectory(Minecraft minecraft) {
        return minecraft.gameDirectory.toPath().resolve("hexcastcompiler").toAbsolutePath().normalize();
    }

    static void selectDirectory(Minecraft minecraft, Path directory) throws IOException {
        Path config = selectionFile(minecraft);
        writeText(config, directory.toString(), Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS));
    }

    private static Path selectionFile(Minecraft minecraft) {
        return minecraft.gameDirectory.toPath().resolve("config/cc-hex-plugin-workspace.txt");
    }

    static void writeText(Path target, String text, boolean replace) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), "." + target.getFileName() + "-", ".tmp");
        try {
            Files.writeString(temporary, text);
            if (replace) {
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
