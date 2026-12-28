package io.finty.curvemeow.shadercompat.rules;

import java.nio.file.*;
import java.util.*;

public class RuleChecks {
    static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    static void reject(String text) {
        try {
            RuleBook.parse(Map.of("test", text));
            throw new AssertionError("Should have failed: " + text);
        } catch (IllegalArgumentException ok) {
        }
    }

    static final String RULE =
            """
            [[patch]]
            id="rename"
            priority=20
            pack="demo*"
            [[patch.edit]]
            file="pass.fsh"
            find="float $id = $id + 1.0;"
            replace="float $id = 2.0;"
            [[patch.edit]]
            file="shaders.properties"
            mode="literal"
            find="old.ext"
            replace="new.ext"

            [[patch]]
            id="conflict"
            [[patch.edit]]
            file="pass.fsh"
            find="x + 1.0"
            replace="3.0"
            [[patch.edit]]
            file="pass.fsh"
            find="keep"
            replace="lost"
            """;

    public static void main(String[] args) throws Exception {
        io.finty.curvemeow.shadercompat.terrain.TerrainChecks.run();
        io.finty.curvemeow.shadercompat.lod.LodChecks.run();
        io.finty.curvemeow.shadercompat.lod.PersistenceChecks.run();
        io.finty.curvemeow.shadercompat.client.SessionChecks.run();
        Path work =
                Files.createTempDirectory(
                        Files.createDirectories(Path.of("build", "regression")), "rules-");
        Path config = work.resolve("config");
        RuleBook defaults = RuleBook.load(config);
        check(
                defaults.source().equals("builtin")
                        && defaults.rules().size() == 5
                        && !Files.exists(config));
        Path folder = Files.createDirectories(config.resolve("curvemeow_shader_compat"));
        check(RuleBook.load(config).source().equals("builtin"));
        Path single = config.resolve("curvemeow_shader_compat.toml");
        Files.writeString(single, "");
        check(RuleBook.load(config).rules().isEmpty());
        Files.writeString(single, RULE);
        Files.writeString(folder.resolve("off.toml"), "[[patch]]\nid='off'\nenabled=false");
        RuleBook book = RuleBook.load(config);
        check(book.rules().size() == 2 && book.source().contains("off.toml"));
        Path root = Files.createDirectories(work.resolve("shaders"));
        Path file = root.resolve("pass.fsh"), props = root.resolve("shaders.properties");
        String prefix = "// float a = a + 1.0;\r\nkeep\n";
        String original = prefix + "float x /* gap */ =\nx+1.0;\nfloat y=z+1.0;";
        Files.writeString(file, original);
        Files.writeString(props, "name=old.ext");
        var plan = PatchPlan.build(book, root, "demo.zip", "", System.out::println);
        check(plan.applied().equals(List.of("rename")));
        check(plan.lookup(file).equals(prefix + "float x = 2.0;\nfloat y=z+1.0;"));
        check(plan.lookup(props).equals("name=new.ext"));
        check(Files.readString(file).equals(original));
        check(
                PatchPlan.build(book, root, "other.zip", "", s -> {})
                        .applied()
                        .equals(List.of("conflict")));
        Files.writeString(props, "old.ext old.ext");
        check(
                PatchPlan.build(book, root, "demo", "", s -> {})
                        .applied()
                        .equals(List.of("conflict")));
        reject(RULE.replace("pass.fsh", "../pass.fsh"));
        reject(RULE.replace("priority", "priorty"));
        reject(RULE.replace("$id = 2.0", "$wrong = 2.0"));
        reject(RULE + RULE);
        reject(RULE.replace("literal", "unknown"));
        if (args.length > 0) {
            try (var files = Files.list(Path.of(args[0]))) {
                for (Path zip : files.filter(p -> p.toString().endsWith(".zip")).toList()) {
                    try (var fs = FileSystems.newFileSystem(zip)) {
                        try (var paths = Files.walk(fs.getPath("/"), 4)) {
                            Path shaders =
                                    paths.filter(p -> p.endsWith("shaders") && Files.isDirectory(p))
                                            .findFirst()
                                            .orElseThrow();
                            var run =
                                    PatchPlan.build(
                                            defaults,
                                            shaders,
                                            "renamed.zip",
                                            "Intel Arc",
                                            System.out::println);
                            System.out.println(
                                    zip.getFileName()
                                            + " => "
                                            + run.applied()
                                            + " "
                                            + run.sources().size()
                                            + " files");
                        }
                    }
                }
            }
        }
        System.out.println("Rule checks passed");
    }
}
