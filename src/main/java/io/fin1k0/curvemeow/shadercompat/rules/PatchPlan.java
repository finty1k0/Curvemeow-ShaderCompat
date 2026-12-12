package io.fin1k0.curvemeow.shadercompat.rules;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Resolve a transaction before Oculus consumes any of its files. */
public record PatchPlan(Map<Path, String> sources, List<String> applied) {
    public static final PatchPlan EMPTY = new PatchPlan(Map.of(), List.of());

    private record Change(Path path, Snippet.Span span) {}

    public static PatchPlan build(
            RuleBook book, Path directory, String pack, String gpu, Consumer<String> log)
            throws IOException {
        Path root = directory.toAbsolutePath().normalize();
        var originals = new HashMap<Path, String>();
        Map<Path, List<Snippet.Span>> accepted = new HashMap<>();
        List<String> applied = new ArrayList<>();
        rules:
        for (var rule : book.rules()) {
            if (!glob(rule.pack(), pack)
                    || !gpu.toLowerCase(Locale.ROOT).contains(rule.gpu().toLowerCase(Locale.ROOT)))
                continue;
            var changes = new ArrayList<Change>();
            for (var edit : rule.edits()) {
                Path path = root.resolve(edit.file()).normalize();
                if (!path.startsWith(root) || !Files.isRegularFile(path)) continue rules;
                String source = originals.get(path);
                if (source == null) {
                    if (!path.toRealPath().startsWith(root.toRealPath())
                            || Files.size(path) > 4194304) continue rules;
                    source =
                            Files.readString(
                                    path,
                                    edit.file().endsWith(".properties")
                                            ? StandardCharsets.ISO_8859_1
                                            : StandardCharsets.UTF_8);
                    originals.put(path, source);
                }
                if (!source.contains(edit.contains())) continue rules;
                var hits = edit.snippet().matches(source, edit.expect());
                if (hits.size() != edit.expect()) {
                    log.accept(
                            "Skipped "
                                    + rule.id()
                                    + " at "
                                    + edit.file()
                                    + ": expected "
                                    + edit.expect()
                                    + ", found "
                                    + (hits.size() > edit.expect()
                                            ? "more than expected"
                                            : hits.size()));
                    continue rules;
                }
                for (var hit : hits) {
                    if (accepted.getOrDefault(path, List.of()).stream()
                                    .anyMatch(s -> overlap(s, hit))
                            || changes.stream()
                                    .anyMatch(c -> c.path.equals(path) && overlap(c.span, hit))) {
                        log.accept("Skipped conflicting patch " + rule.id() + " at " + edit.file());
                        continue rules;
                    }
                    changes.add(new Change(path, hit));
                }
            }
            for (var c : changes)
                accepted.computeIfAbsent(c.path, k -> new ArrayList<>()).add(c.span);
            applied.add(rule.id());
        }
        Map<Path, String> output = new HashMap<>();
        accepted.forEach(
                (path, spans) -> {
                    spans.sort(Comparator.comparingInt(Snippet.Span::start));
                    String original = originals.get(path);
                    StringBuilder text = new StringBuilder();
                    int from = 0;
                    for (var span : spans) {
                        text.append(original, from, span.start()).append(span.text());
                        from = span.end();
                    }
                    output.put(path, text.append(original, from, original.length()).toString());
                });
        return new PatchPlan(Map.copyOf(output), List.copyOf(applied));
    }

    public String lookup(Path path) {
        return sources.get(path.toAbsolutePath().normalize());
    }

    private static boolean overlap(Snippet.Span a, Snippet.Span b) {
        return a.start() < b.end() && b.start() < a.end();
    }

    // Only '*' and '?' have special meaning. No regular expressions from configuration.
    private static boolean glob(String pattern, String text) {
        int i = 0, j = 0, star = -1, retry = 0;
        while (j < text.length()) {
            if (i < pattern.length() && pattern.charAt(i) == '*') {
                star = i++;
                retry = j;
            } else if (i < pattern.length()
                    && (pattern.charAt(i) == '?' || pattern.charAt(i) == text.charAt(j))) {
                i++;
                j++;
            } else if (star >= 0) {
                i = star + 1;
                j = ++retry;
            } else return false;
        }
        while (i < pattern.length() && pattern.charAt(i) == '*') i++;
        return i == pattern.length();
    }
}
