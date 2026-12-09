package dev.lz.cchexplugin.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

record UploadSearchSettings(boolean enabled, String query) {
    static final int MAX_QUERY_LENGTH = 256;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final UploadSearchSettings DEFAULT = new UploadSearchSettings(false, "");

    static UploadSearchSettings load(Path file) {
        try {
            var data = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            boolean enabled = data.has("enabled") && data.get("enabled").getAsBoolean();
            String query = enabled && data.has("query") ? data.get("query").getAsString() : "";
            return new UploadSearchSettings(enabled, query.substring(0, Math.min(query.length(), MAX_QUERY_LENGTH)));
        } catch (NoSuchFileException ignored) {
            return DEFAULT;
        } catch (IOException | JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            LogUtils.getLogger().warn("Could not load upload search settings from {}", file, e);
            return DEFAULT;
        }
    }

    void save(Path file) throws IOException {
        var data = new JsonObject();
        data.addProperty("enabled", enabled);
        data.addProperty("query", enabled ? query : "");
        CompilerWorkspace.writeText(file, GSON.toJson(data) + "\n", true);
    }
}
