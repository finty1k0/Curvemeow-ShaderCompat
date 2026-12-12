package io.fin1k0.curvemeow.shadercompat.rules;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** One immutable snapshot per pack load. No writes to the game directory. */
public record RuleBook(String source, List<Rule> rules) {
    private static final String NAME = "curvemeow_shader_compat";

    public record Rule(String id, int priority, String pack, String gpu, List<Edit> edits) {}

    public record Edit(String file, String contains, int expect, Snippet snippet) {}

    public static RuleBook load(Path config) throws IOException {
        List<Path> files = new ArrayList<>();
        Path single = config.resolve(NAME + ".toml");
        if (!Files.notExists(single)) files.add(single);
        Path dir = config.resolve(NAME);
        if (!Files.notExists(dir)) {
            try (var stream = Files.list(dir)) {
                stream.filter(
                                p ->
                                        p.getFileName()
                                                .toString()
                                                .toLowerCase(Locale.ROOT)
                                                .endsWith(".toml"))
                        .sorted()
                        .forEach(files::add);
            }
        }
        var documents = new LinkedHashMap<String, String>();
        if (files.isEmpty()) {
            try (InputStream in =
                    RuleBook.class.getResourceAsStream("/" + NAME + "/defaults.toml")) {
                if (in == null) throw new IOException("Missing built-in rules");
                documents.put("builtin", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } else {
            for (Path file : files) {
                if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024)
                    throw new IOException("Invalid or oversized rule file: " + file);
                documents.put(config.relativize(file).toString(), Files.readString(file));
            }
        }
        return parse(documents);
    }

    public static RuleBook parse(Map<String, String> documents) {
        var rules = new ArrayList<Rule>();
        var ids = new HashSet<String>();
        documents.forEach(
                (name, text) -> {
                    try {
                        var doc =
                                new TomlParser()
                                        .parse(
                                                text.startsWith("\uFEFF")
                                                        ? text.substring(1)
                                                        : text);
                        keys(doc, "patch");
                        for (var patch : tables(doc, "patch", false)) {
                            keys(patch, "id", "enabled", "priority", "pack", "gpu", "edit");
                            String id = string(patch, "id", null);
                            if (!id.matches("[a-zA-Z0-9_.-]+") || !ids.add(id))
                                throw new IllegalArgumentException("Invalid or duplicate id " + id);
                            Object enabled = patch.valueMap().getOrDefault("enabled", true);
                            if (!(enabled instanceof Boolean))
                                throw new IllegalArgumentException("enabled must be boolean");
                            if (Boolean.FALSE.equals(enabled)) continue;
                            List<Edit> edits = new ArrayList<>();
                            for (var edit : tables(patch, "edit", true)) {
                                keys(edit, "file", "mode", "contains", "find", "replace", "expect");
                                String file = string(edit, "file", null);
                                if (file.contains("\\")
                                        || file.contains(":")
                                        || Arrays.stream(file.split("/", -1))
                                                .anyMatch(
                                                        s ->
                                                                s.isBlank()
                                                                        || s.equals(".")
                                                                        || s.equals("..")))
                                    throw new IllegalArgumentException(
                                            "Expected path relative to shaders/: " + file);
                                int count = integer(edit, "expect", 1);
                                if (count < 1 || count > 4096)
                                    throw new IllegalArgumentException("expect outside 1..4096");
                                edits.add(
                                        new Edit(
                                                file,
                                                string(edit, "contains", ""),
                                                count,
                                                new Snippet(
                                                        string(edit, "mode", "tokens"),
                                                        string(edit, "find", null),
                                                        string(edit, "replace", null))));
                            }
                            rules.add(
                                    new Rule(
                                            id,
                                            integer(patch, "priority", 0),
                                            string(patch, "pack", "*"),
                                            string(patch, "gpu", ""),
                                            List.copyOf(edits)));
                        }
                    } catch (RuntimeException ex) {
                        throw new IllegalArgumentException(name + ": " + ex.getMessage(), ex);
                    }
                });
        rules.sort(Comparator.comparingInt(Rule::priority).reversed());
        return new RuleBook(String.join(", ", documents.keySet()), List.copyOf(rules));
    }

    private static void keys(UnmodifiableConfig table, String... allowed) {
        for (String key : table.valueMap().keySet())
            if (!Arrays.asList(allowed).contains(key))
                throw new IllegalArgumentException("Unknown key " + key);
    }

    private static List<UnmodifiableConfig> tables(
            UnmodifiableConfig doc, String key, boolean required) {
        Object value = doc.getRaw(key);
        if (value == null && !required) return List.of();
        if (!(value instanceof List<?> list) || required && list.isEmpty())
            throw new IllegalArgumentException("Expected one or more [[" + key + "]]");
        var entries = new ArrayList<UnmodifiableConfig>();
        for (Object item : list) {
            if (!(item instanceof UnmodifiableConfig entry))
                throw new IllegalArgumentException("Invalid table " + key);
            entries.add(entry);
        }
        return entries;
    }

    private static int integer(UnmodifiableConfig doc, String key, int fallback) {
        Object value = doc.valueMap().getOrDefault(key, fallback);
        if (value instanceof Integer i) return i;
        throw new IllegalArgumentException("Expected integer " + key);
    }

    private static String string(UnmodifiableConfig doc, String key, String fallback) {
        Object value = doc.getRaw(key);
        if (value == null && fallback != null) return fallback;
        if (value instanceof String s) return s;
        throw new IllegalArgumentException("Missing or invalid string " + key);
    }
}
