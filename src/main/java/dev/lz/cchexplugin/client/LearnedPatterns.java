package dev.lz.cchexplugin.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

final class LearnedPatterns {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;

    LearnedPatterns(Path directory) {
        this.file = directory.resolve("learned-patterns.json");
    }

    Map<String, String> inWorld(String worldKey) throws IOException {
        if (worldKey == null) return Map.of();
        return signatures(read().data(), worldKey);
    }

    private Map<String, String> signatures(JsonObject data, String worldKey) throws IOException {
        var world = data.get(worldKey);
        if (world == null) return Map.of();
        if (!world.isJsonObject()) throw new IOException("Invalid world entry in " + file);

        Map<String, String> signatures = new HashMap<>();
        for (var entry : world.getAsJsonObject().entrySet()) {
            var value = entry.getValue();
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || !PatternCatalog.isSignature(value.getAsString())) {
                throw new IOException("Invalid pattern signature in " + file);
            }
            signatures.put(entry.getKey(), value.getAsString());
        }
        return signatures;
    }

    boolean remember(String worldKey, PatternCatalog.Scroll scroll) throws IOException {
        var before = read();
        String id = scroll.id().toString();
        if (scroll.signature().equals(signatures(before.data(), worldKey).get(id))) return false;

        JsonObject next = before.data();
        if (!next.has(worldKey)) next.add(worldKey, new JsonObject());
        next.getAsJsonObject(worldKey).addProperty(id, scroll.signature());
        if (!Objects.equals(readExisting(), before.source())) {
            throw new IOException("Learned patterns changed while recording " + id);
        }
        CompilerWorkspace.writeText(file, GSON.toJson(next) + "\n", before.source() != null);
        return true;
    }

    private Snapshot read() throws IOException {
        String source = readExisting();
        if (source == null) return new Snapshot(null, new JsonObject());
        try {
            var parsed = JsonParser.parseString(source);
            if (!parsed.isJsonObject()) throw new IOException("Expected a JSON object in " + file);
            return new Snapshot(source, parsed.getAsJsonObject());
        } catch (JsonParseException e) {
            throw new IOException("Invalid JSON in " + file, e);
        }
    }

    private String readExisting() throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException("Learned patterns file is a symbolic link");
        try {
            return Files.readString(file);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    private record Snapshot(String source, JsonObject data) {}
}
