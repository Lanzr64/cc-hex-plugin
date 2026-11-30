package dev.lz.cchexplugin.client;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.zip.ZipInputStream;

final class DesktopEditor {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String BUNDLE = "/cc-hex-plugin/desktop-editor-win-x64.zip";
    private static final Path EXECUTABLE = Path.of("HexCast Editor-webview2-win-x64", "HexCast Editor.exe");
    private static final Path APP = Path.of("HexCast Editor-webview2-win-x64", "dist", "index.html");
    private static Path preparedCache;
    private static Path preparedInstall;

    private DesktopEditor() {}

    static boolean isAvailable() {
        String architecture = System.getProperty("os.arch", "");
        return Util.getPlatform() == Util.OS.WINDOWS
            && (architecture.equalsIgnoreCase("amd64") || architecture.equalsIgnoreCase("x86_64"))
            && DesktopEditor.class.getResource(BUNDLE) != null;
    }

    static CompletableFuture<Void> open(Minecraft minecraft) {
        Path workspace = CompilerWorkspace.directory(minecraft);
        Path cachePath = minecraft.gameDirectory.toPath().resolve(".cc-hex-editor");
        return CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(workspace);
                Path cache = Files.createDirectories(cachePath).toRealPath();
                Path executable = prepare(cache);
                Path profile = Files.createDirectories(cache.resolve("profile"));
                new ProcessBuilder(executable.toString(), "--user-data-dir=" + profile, "--workspace=" + workspace)
                    .directory(executable.getParent().toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    private static synchronized Path prepare(Path cache) throws IOException {
        if (cache.equals(preparedCache) && installed(preparedInstall)) {
            return preparedInstall.resolve(EXECUTABLE);
        }

        Path install = cache.resolve("version-" + bundleHash());
        try (var lockFile = FileChannel.open(cache.resolve("install.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); var lock = lockFile.lock()) {
            if (!installed(install)) installBundle(cache, install);
        }
        preparedCache = cache;
        preparedInstall = install;
        return install.resolve(EXECUTABLE);
    }

    private static boolean installed(Path directory) {
        return directory != null && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
            && Files.isRegularFile(directory.resolve(EXECUTABLE), LinkOption.NOFOLLOW_LINKS)
            && Files.isRegularFile(directory.resolve(APP), LinkOption.NOFOLLOW_LINKS);
    }

    private static void installBundle(Path cache, Path install) throws IOException {
        Path staging = Files.createTempDirectory(cache, "extract-");
        try {
            unpack(staging);
            if (!installed(staging)) throw new IOException("Incomplete HexCast Editor bundle");
            if (Files.exists(install, LinkOption.NOFOLLOW_LINKS)) {
                Files.move(install, cache.resolve("incomplete-" + UUID.randomUUID()));
            }
            try {
                Files.move(staging, install, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(staging, install);
            }
        } finally {
            removeStaging(staging, cache);
        }
    }

    private static void unpack(Path staging) throws IOException {
        try (var archive = new ZipInputStream(openBundle())) {
            for (var entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
                Path destination = staging.resolve(entry.getName()).normalize();
                if (!destination.startsWith(staging) || destination.equals(staging)) {
                    throw new IOException("Invalid path in the HexCast Editor bundle");
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(destination);
                } else {
                    Files.createDirectories(destination.getParent());
                    Files.copy(archive, destination);
                }
                archive.closeEntry();
            }
        }
    }

    private static void removeStaging(Path staging, Path cache) {
        if (!cache.equals(staging.getParent()) || !Files.isDirectory(staging, LinkOption.NOFOLLOW_LINKS)) return;
        try (var entries = Files.walk(staging)) {
            for (Path entry : entries.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(entry);
        } catch (IOException e) {
            LOGGER.warn("Could not clean up the temporary HexCast Editor folder", e);
        }
    }

    private static String bundleHash() throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (var stream = new DigestInputStream(openBundle(), digest)) {
            stream.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static InputStream openBundle() throws IOException {
        InputStream stream = DesktopEditor.class.getResourceAsStream(BUNDLE);
        if (stream == null) throw new IOException("Missing HexCast Editor bundle");
        return stream;
    }
}
