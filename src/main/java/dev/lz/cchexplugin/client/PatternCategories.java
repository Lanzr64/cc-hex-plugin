package dev.lz.cchexplugin.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class PatternCategories {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation ROOT_PATTERNS = new ResourceLocation("hexcasting", "patterns");
    private static final ResourceLocation GREAT_SPELLS_ID = new ResourceLocation("hexcasting", "patterns/great_spells");
    static final Category GREAT_SPELLS = new Category("great_spells",
        Component.translatableWithFallback("hexcasting.category.great_spells", "Great Spells"));
    static final Category UNCATEGORIZED = new Category("uncategorized",
        Component.translatable("gui.cc_hex_plugin.pattern.uncategorized"));

    private PatternCategories() {}

    static Map<ResourceLocation, Set<Category>> read(ResourceManager resources, String language) {
        Map<BookFile, Resource> files = new HashMap<>();
        resources.listResources("patchouli_books", id -> id.getPath().endsWith(".json"))
            .forEach((id, resource) -> {
                String[] path = id.getPath().split("/", 5);
                if (path.length != 5 || !(path[3].equals("categories") || path[3].equals("entries"))) return;
                if (!(path[2].equals(language) || path[2].equals("en_us"))) return;

                var file = new BookFile(path[1], path[3],
                    new ResourceLocation(id.getNamespace(), path[4].substring(0, path[4].length() - 5)));
                if (path[2].equals(language)) files.put(file, resource);
                else files.putIfAbsent(file, resource);
            });

        Map<BookFile, Component> names = new HashMap<>();
        Map<BookFile, JsonObject> entries = new HashMap<>();
        files.forEach((file, resource) -> {
            try (var reader = resource.openAsReader()) {
                var value = JsonParser.parseReader(reader);
                if (!value.isJsonObject()) return;
                JsonObject json = value.getAsJsonObject();
                if (file.type().equals("categories")) names.put(file, title(json, file.id()));
                else entries.put(file, json);
            } catch (IOException | JsonParseException e) {
                LOGGER.debug("Could not index Patchouli document {}", file, e);
            }
        });

        Map<ResourceLocation, Set<Category>> byAction = new HashMap<>();
        entries.forEach((file, json) -> {
            ResourceLocation categoryId = identifier(text(json, "category"), file.id().getNamespace());
            var pages = json.get("pages");
            if (categoryId == null || pages == null || !pages.isJsonArray()) return;

            Category category = categoryFor(file, json, categoryId, names);
            for (var page : pages.getAsJsonArray()) {
                if (!page.isJsonObject()) continue;
                ResourceLocation action = identifier(text(page.getAsJsonObject(), "op_id"), file.id().getNamespace());
                if (action != null) byAction.computeIfAbsent(action, key -> new HashSet<>()).add(category);
            }
        });
        return byAction;
    }

    private static Category categoryFor(BookFile entry, JsonObject json, ResourceLocation category,
                                        Map<BookFile, Component> names) {
        if (category.equals(GREAT_SPELLS_ID)) return GREAT_SPELLS;
        if (category.equals(ROOT_PATTERNS)) {
            return new Category(entry.book() + "/entry/" + entry.id(), title(json, entry.id()));
        }
        var id = new BookFile(entry.book(), "categories", category);
        Component name = names.get(id);
        return new Category(entry.book() + "/category/" + category,
            name == null ? Component.literal(category.getPath()) : name);
    }

    private static Component title(JsonObject json, ResourceLocation id) {
        String name = text(json, "name");
        return name == null || name.isBlank()
            ? Component.literal(id.getPath()) : Component.translatableWithFallback(name, name);
    }

    private static ResourceLocation identifier(String value, String namespace) {
        if (value == null || value.isBlank()) return null;
        return ResourceLocation.tryParse(value.indexOf(':') < 0 ? namespace + ":" + value : value);
    }

    private static String text(JsonObject object, String field) {
        var value = object.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
            ? value.getAsString() : null;
    }

    record Category(String id, Component name) {}

    private record BookFile(String book, String type, ResourceLocation id) {}
}
