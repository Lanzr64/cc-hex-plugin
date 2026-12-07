package dev.lz.cchexplugin.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

final class HexMapFile {
    private static final String DEFAULT_MAP = "/assets/cc_hex_plugin/defaults/hexMap";
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private static final String OPERATORS = "{}>*+-=</";
    private static final Set<String> LUA_KEYWORDS = Set.of("and", "break", "do", "else", "elseif", "end", "false",
        "for", "function", "goto", "if", "in", "local", "nil", "not", "or", "repeat", "return", "then", "true",
        "until", "while");

    private final Path file;

    HexMapFile(Path directory) {
        this.file = directory.resolve("hexMap");
    }

    static boolean validKeyword(String keyword) {
        return IDENTIFIER.matcher(keyword).matches()
            || (keyword.length() == 1 && OPERATORS.indexOf(keyword.charAt(0)) >= 0);
    }

    Snapshot read() throws IOException {
        String current = readExisting();
        String source = current;
        if (source == null) {
            try (var template = HexMapFile.class.getResourceAsStream(DEFAULT_MAP)) {
                if (template == null) throw new IOException("Missing bundled hexMap template");
                source = new String(template.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return parse(source, current != null);
    }

    Snapshot save(Snapshot before, Snapshot edited) throws IOException {
        if (!Objects.equals(readExisting(), before.existed() ? before.source() : null)) {
            throw new IOException("hexMap changed since it was read");
        }
        CompilerWorkspace.writeText(file, edited.source(), before.existed());
        if (!before.existed() || !before.source().equals(edited.source())) HexMapUploads.recordEdit(file);
        return new Snapshot(edited.source(), true, edited.firstField(), edited.fields());
    }

    private String readExisting() throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException("hexMap is a symbolic link");
        try {
            return Files.readString(file);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    private static Snapshot parse(String source, boolean existed) throws IOException {
        List<Token> tokens = tokenize(source);
        int open = -1;
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i).text();
            if (depth == 0 && token.equals("hexMap") && i + 1 < tokens.size()
                && tokens.get(i + 1).text().equals("=") && (i == 0 || !tokens.get(i - 1).text().equals("."))) {
                if (open >= 0 || i + 2 >= tokens.size() || !tokens.get(i + 2).text().equals("{")) {
                    throw unsupported();
                }
                open = i + 2;
            }
            switch (token) {
                case "{", "[", "(" -> depth++;
                case "}", "]", ")" -> depth--;
            }
            if (depth < 0) throw unsupported();
        }

        if (open < 0 || depth != 0) throw unsupported();
        Map<String, List<Field>> fields = new LinkedHashMap<>();
        int i = open + 1;
        while (!tokenAt(tokens, i).text().equals("}")) {
            Token key = tokenAt(tokens, i++);
            int fieldStart = key.start();
            String keyword = key.text();
            if (keyword.equals("[")) {
                key = tokenAt(tokens, i++);
                keyword = key.stringValue();
                if (keyword == null || keyword.contains("\\") || !tokenAt(tokens, i++).text().equals("]")) {
                    throw unsupported();
                }
            } else if (!IDENTIFIER.matcher(keyword).matches()) {
                throw unsupported();
            }
            if (!tokenAt(tokens, i++).text().equals("=")) throw unsupported();
            Token value = tokenAt(tokens, i++);
            if (value.stringValue() == null) throw unsupported();
            Token following = tokenAt(tokens, i);
            boolean hasSeparator = following.text().equals(",") || following.text().equals(";");
            if (hasSeparator) i++;
            else if (!following.text().equals("}")) throw unsupported();
            fields.computeIfAbsent(keyword, ignored -> new ArrayList<>())
                .add(new Field(fieldStart, key, value, hasSeparator ? following : null));
        }

        return new Snapshot(source, existed, tokenAt(tokens, open + 1).start(), fields);
    }

    private static Token tokenAt(List<Token> tokens, int index) throws IOException {
        if (index >= tokens.size()) throw unsupported();
        return tokens.get(index);
    }

    private static IOException unsupported() {
        return new IOException("Expected one literal hexMap table with string values");
    }

    private static List<Token> tokenize(String source) throws IOException {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        while (i < source.length()) {
            int start = i;
            char c = source.charAt(i++);
            if (Character.isWhitespace(c) || (start == 0 && c == '\ufeff')) continue;
            if (source.startsWith("--", start)) {
                int longEnd = longBracketEnd(source, start + 2);
                if (longEnd >= 0) {
                    i = longEnd;
                } else {
                    i = start + 2;
                    while (i < source.length() && source.charAt(i) != '\n' && source.charAt(i) != '\r') i++;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                i = quotedEnd(source, start, c);
            } else if (c == '[') {
                int longEnd = longBracketEnd(source, start);
                if (longEnd >= 0) i = longEnd;
            } else if (Character.isLetter(c) || c == '_') {
                while (i < source.length() && (Character.isLetterOrDigit(source.charAt(i))
                    || source.charAt(i) == '_')) i++;
            } else if ("=~<>".indexOf(c) >= 0 && i < source.length() && source.charAt(i) == '=') {
                i++;
            }
            tokens.add(new Token(source.substring(start, i), start, i));
        }
        return tokens;
    }

    private static int quotedEnd(String source, int start, char quote) throws IOException {
        for (int i = start + 1; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == quote) return i + 1;
            if (c == '\\') i++;
        }
        throw unsupported();
    }

    private static int longBracketEnd(String source, int start) throws IOException {
        if (start >= source.length() || source.charAt(start) != '[') return -1;
        int i = start + 1;
        while (i < source.length() && source.charAt(i) == '=') i++;
        if (i >= source.length() || source.charAt(i) != '[') return -1;
        String ending = "]" + "=".repeat(i - start - 1) + "]";
        int end = source.indexOf(ending, i + 1);
        if (end < 0) throw unsupported();
        return end + ending.length();
    }

    record Snapshot(String source, boolean existed, int firstField, Map<String, List<Field>> fields) {
        Map<String, String> mappings() {
            Map<String, String> mappings = new LinkedHashMap<>();
            fields.keySet().forEach(key -> mappings.put(key, existingMapping(key)));
            return mappings;
        }

        String existingMapping(String keyword) {
            var matches = fields.get(keyword);
            return matches == null ? null : matches.get(matches.size() - 1).value().stringValue();
        }

        Snapshot withMapping(String keyword, String signature) throws IOException {
            if (!validKeyword(keyword) || !PatternCatalog.isSignature(signature)) {
                throw new IllegalArgumentException("Invalid HexCastCompiler mapping");
            }
            var matches = fields.get(keyword);
            if (matches != null) {
                var value = matches.get(matches.size() - 1).value();
                if (signature.equals(value.stringValue())) return this;
                return parse(source.substring(0, value.start() + 1) + signature + source.substring(value.end() - 1),
                    existed);
            }

            return parse(insertMapping(keyword, signature), existed);
        }

        Snapshot renameMapping(String previous, String next) throws IOException {
            if (previous.equals(next)) return this;
            var matches = fields.get(previous);
            if (!validKeyword(next) || matches == null || fields.containsKey(next)) {
                throw new IllegalArgumentException("Invalid HexCastCompiler mapping rename");
            }
            var edited = new StringBuilder(source);
            // Rewrite duplicate keys together so an older entry cannot reappear under the old name.
            for (int i = matches.size() - 1; i >= 0; i--) {
                var key = matches.get(i).key();
                if (key.stringValue() != null) {
                    edited.replace(key.start() + 1, key.end() - 1, next);
                } else {
                    String replacement = IDENTIFIER.matcher(next).matches() && !LUA_KEYWORDS.contains(next)
                        ? next : "[\"" + next + "\"]";
                    edited.replace(key.start(), key.end(), replacement);
                }
            }
            return parse(edited.toString(), existed);
        }

        Snapshot withoutMapping(String keyword) throws IOException {
            var matches = fields.get(keyword);
            if (matches == null) return this;

            var edited = new StringBuilder(source);
            for (int i = matches.size() - 1; i >= 0; i--) {
                var field = matches.get(i);
                var separator = field.separator();
                if (separator != null) edited.delete(separator.start(), separator.end());
                edited.delete(field.start(), field.value().end());
            }
            return parse(edited.toString(), existed);
        }

        private String insertMapping(String keyword, String signature) {
            String field = "[\"" + keyword + "\"] = \"" + signature + "\",";
            int lineStart = Math.max(source.lastIndexOf('\n', firstField - 1),
                source.lastIndexOf('\r', firstField - 1)) + 1;
            String indentation = source.substring(lineStart, firstField);
            String newline = source.contains("\r\n") ? "\r\n" : source.contains("\n") ? "\n"
                : source.contains("\r") ? "\r" : "\n";
            String insert = indentation.isBlank()
                ? (fields.isEmpty() ? "    " : "") + field + newline + indentation
                : (fields.isEmpty() ? " " : "") + field + " ";
            return source.substring(0, firstField) + insert + source.substring(firstField);
        }
    }

    private record Field(int start, Token key, Token value, Token separator) {}

    private record Token(String text, int start, int end) {
        String stringValue() {
            char first = text.charAt(0);
            return first == '\'' || first == '"' ? text.substring(1, text.length() - 1) : null;
        }
    }
}
