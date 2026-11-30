package dev.lz.cchexplugin.client;

import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

final class PatternTree {
    private static final Comparator<Folder> FOLDER_ORDER = Comparator.comparing(Folder::name,
        String.CASE_INSENSITIVE_ORDER).thenComparing(Folder::id);

    private final List<Folder> roots;

    PatternTree(List<PatternCatalog.Entry> catalog) {
        Map<String, Map<PatternCategories.Category, List<PatternCatalog.Entry>>> mods = new HashMap<>();
        for (var entry : catalog) {
            var groups = mods.computeIfAbsent(entry.id().getNamespace(), ignored -> new HashMap<>());
            for (var category : entry.categories()) {
                groups.computeIfAbsent(category, ignored -> new ArrayList<>()).add(entry);
            }
        }
        roots = mods.entrySet().stream().map(mod -> {
            String namespace = mod.getKey();
            String name = ModList.get().getModContainerById(namespace)
                .map(container -> container.getModInfo().getDisplayName()).orElse(namespace);
            List<Folder> categories = mod.getValue().entrySet().stream()
                .map(group -> new Folder(namespace + "/" + group.getKey().id(), group.getKey().name().getString(),
                    List.of(), group.getValue()))
                .sorted(FOLDER_ORDER).toList();
            return new Folder(namespace, name, categories, List.of());
        }).sorted(FOLDER_ORDER).toList();
    }

    List<Row> visibleRows(String query, Predicate<Folder> expanded) {
        var rows = new ArrayList<Row>();
        for (var root : roots) append(root, 0, query, false, expanded, rows);
        return rows;
    }

    private static void append(Folder folder, int depth, String query, boolean parentMatches,
                               Predicate<Folder> expanded, List<Row> rows) {
        boolean matches = parentMatches || contains(folder.name(), query) || contains(folder.id(), query);
        var children = new ArrayList<Row>();
        for (var subfolder : folder.children()) {
            append(subfolder, depth + 1, query, matches, expanded, children);
        }
        for (var entry : folder.patterns()) {
            if (matches || matchesPattern(entry, query)) {
                children.add(new Row(null, entry, depth + 1));
            }
        }
        if (matches || !children.isEmpty()) {
            rows.add(new Row(folder, null, depth));
            if (expanded.test(folder)) rows.addAll(children);
        }
    }

    static boolean matchesPattern(PatternCatalog.Entry entry, String query) {
        return contains(name(entry), query) || contains(entry.id().toString(), query)
            || (entry.signature() != null && contains(entry.signature(), query));
    }

    static String name(PatternCatalog.Entry entry) {
        String name = entry.name().getString();
        return name.equals(entry.id().toString()) ? entry.id().getPath() : name;
    }

    static boolean contains(String text, String query) {
        return text.toLowerCase(Locale.ROOT).contains(query);
    }

    record Folder(String id, String name, List<Folder> children, List<PatternCatalog.Entry> patterns) {}

    record Row(Folder folder, PatternCatalog.Entry pattern, int depth) {}
}
