package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** One session over a copy of the fullstack fixture: every edit shows in the next ask. */
class SessionEditsTest {

    @TempDir Path dir;

    private Path copy() throws Exception {
        Path from = Path.of(getClass().getResource("/fixtures/fullstack").toURI());
        try (Stream<Path> files = Files.walk(from)) {
            for (Path p : files.toList()) {
                String rel = from.relativize(p).toString().replaceAll("\\.java\\.txt$", ".java");
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dir.resolve(rel));
                } else {
                    Files.copy(p, dir.resolve(rel));
                }
            }
        }
        return dir.toRealPath();
    }

    private static void replace(Path file, String from, String to) throws IOException {
        Files.writeString(file, Files.readString(file).replace(from, to));
    }

    @Test
    void editsAddsAndDeletesShowInTheNextAsk() throws Exception {
        Path root = copy();
        Session s = new Session();
        Path service = root.resolve("src/main/java/shop/OrderService.java");
        Path controller = root.resolve("src/main/java/shop/OrderController.java");
        Path app = root.resolve("web/src/App.tsx");

        assertFalse(
                s.ask(root, "used_by OrderService.find(Long)")
                        .text()
                        .contains("OrderController.remove"));
        replace(
                controller,
                "public void remove(@PathVariable Long id) { }",
                "public void remove(@PathVariable Long id) { service.find(id); }");
        assertTrue(
                s.ask(root, "used_by OrderService.find(Long)")
                        .text()
                        .contains("OrderController.remove"));

        Files.writeString(
                root.resolve("src/main/java/shop/Extra.java"), "package shop; class Extra {}");
        assertTrue(s.ask(root, "search Extra").text().contains("Extra"));
        Files.delete(root.resolve("src/main/java/shop/Extra.java"));
        assertFalse(s.ask(root, "search Extra").text().contains("Extra.java"));

        replace(
                controller,
                "@PostMapping",
                "@PutMapping(\"/x\") public void x() {}\n  @PostMapping");
        assertTrue(s.ask(root, "entry_points routes").text().contains("PUT /api/orders/x"));

        assertFalse(FlatRows.of(s.ask(root, "used_by GET /invoices").text()).contains("App.tsx:1"));
        replace(
                app,
                "await fetch('/api/orders', { method: 'POST' });",
                "await fetch('/api/orders/x', { method: 'PUT' });");
        assertTrue(s.ask(root, "used_by PUT /api/orders/x").text().contains("App.tsx"));

        Files.delete(service);
        assertFalse(s.ask(root, "search OrderService").text().contains("OrderService.java"));
    }

    private static final List<String> QUESTIONS =
            List.of(
                    "entry_points",
                    "search *",
                    "search Order*.*",
                    "used_by OrderService",
                    "used_by OrderService.find",
                    "used_by GET /api/orders",
                    "used_by GET /api/v2/orders",
                    "used_by load",
                    "calls OrderController.*",
                    "source OrderService");

    private interface Edit {
        void apply(Path java, Path web) throws IOException;
    }

    /** Edits whose effect shows in files that were not edited, and the plain ones. */
    private static Map<String, Edit> edits() {
        Map<String, Edit> edits = new LinkedHashMap<>();
        edits.put(
                "a constant another file maps with",
                (java, web) -> {
                    Files.writeString(
                            java.resolve("Paths.java"),
                            "package shop; class Paths { static final String V = \"/api/v1\"; }");
                    replace(java.resolve("OrderController.java"), "\"/api/orders\"", "Paths.V");
                });
        edits.put(
                "that constant alone",
                (java, web) -> replace(java.resolve("Paths.java"), "/api/v1", "/api/v2/orders"));
        edits.put(
                "a second type of the same name",
                (java, web) -> {
                    Files.createDirectories(java.resolve("copy"));
                    Files.writeString(
                            java.resolve("copy/Paths.java"), "package shop.copy; class Paths {}");
                });
        edits.put(
                "the first of the two gone",
                (java, web) -> Files.delete(java.resolve("copy/Paths.java")));
        edits.put(
                "a moved file",
                (java, web) ->
                        Files.move(
                                java.resolve("OrderRepository.java"),
                                java.resolve("copy/OrderRepository.java")));
        edits.put(
                "a file cut in the middle",
                (java, web) -> {
                    String text = Files.readString(java.resolve("OrderService.java"));
                    Files.writeString(
                            java.resolve("OrderService.java"),
                            text.substring(0, text.length() / 2));
                });
        edits.put(
                "a new web file",
                (java, web) ->
                        Files.writeString(
                                web.resolve("src/load.ts"),
                                "export const load = () => fetch('/api/v2/orders');"));
        edits.put(
                "an import through a new alias",
                (java, web) -> {
                    Files.writeString(
                            web.resolve("src/use.ts"),
                            "import { load } from '@app/load'; export const use = () => load();");
                    Files.writeString(
                            web.resolve("tsconfig.json"),
                            "{\"compilerOptions\":{\"paths\":{\"@app/*\":[\"./src/*\"]}}}");
                });
        edits.put("that alias gone", (java, web) -> Files.delete(web.resolve("tsconfig.json")));
        return edits;
    }

    @Test
    void anUpdatedIndexAnswersLikeOneBuiltFromNothing() throws Exception {
        Path root = copy();
        Session held = new Session();
        held.ask(root, "entry_points");
        for (Map.Entry<String, Edit> edit : edits().entrySet()) {
            Map<String, String> before = answers(held, root);
            edit.getValue().apply(root.resolve("src/main/java/shop"), root.resolve("web"));
            Map<String, String> fresh = answers(new Session(), root);
            assertEquals(fresh, answers(held, root), edit.getKey());
            assertNotEquals(before, fresh, edit.getKey() + " shows in no answer");
        }
    }

    private static Map<String, String> answers(Session s, Path root) {
        Map<String, String> out = new LinkedHashMap<>();
        QUESTIONS.forEach(q -> out.put(q, s.ask(root, q).text()));
        return out;
    }

    private static void write(Path root, String rel, String text) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static final List<String> WEB_QUESTIONS =
            List.of(
                    "entry_points",
                    "entry_points ui routes",
                    "search *",
                    "used_by POST /api/orders",
                    "used_by GET /api/orders/{id}",
                    "used_by Orders",
                    "used_by useBarrel",
                    "used_by useWrapper",
                    "used_by useAlias",
                    "used_by load",
                    "calls Orders");

    private static Map<String, String> webAnswers(Session s, Path root) {
        Map<String, String> out = new LinkedHashMap<>();
        WEB_QUESTIONS.forEach(q -> out.put(q, s.ask(root, q).text()));
        return out;
    }

    private static Map<String, Edit> webEdits() {
        Map<String, Edit> edits = new LinkedHashMap<>();
        edits.put(
                "an edited web file",
                (java, web) ->
                        replace(
                                web.resolve("src/App.tsx"),
                                "await fetch('/api/orders', { method: 'POST' });",
                                "await fetch('/api/invoices', { method: 'POST' });"));
        edits.put(
                "a new web file",
                (java, web) ->
                        write(
                                web,
                                "src/added.ts",
                                "export const added = () => fetch('/api/orders', { method: 'POST'"
                                        + " });"));
        edits.put("a deleted web file", (java, web) -> Files.delete(web.resolve("src/added.ts")));
        edits.put(
                "a renamed web file",
                (java, web) ->
                        Files.move(
                                web.resolve("src/use-wrapper.ts"),
                                web.resolve("src/use-wrapper-renamed.ts")));
        edits.put(
                "a barrel another file imports through",
                (java, web) ->
                        replace(
                                web.resolve("src/barrel.ts"),
                                "export * from './wrapper-a';",
                                "export * from './wrapper-b';"));
        edits.put(
                "a wrapper another file calls",
                (java, web) ->
                        replace(
                                web.resolve("src/wrapper.ts"),
                                "method: 'POST'",
                                "method: 'PATCH'"));
        edits.put(
                "a tsconfig path another file resolves through",
                (java, web) ->
                        replace(web.resolve("tsconfig.json"), "./src/alias/*", "./src/other/*"));
        return edits;
    }

    @Test
    void webEditsAnswerLikeABuildFromNothing() throws Exception {
        Path root = copy();
        Path web = root.resolve("web");
        write(
                web,
                "src/wrapper-a.ts",
                "export const send = (path: string) => fetch(path, { method: 'POST' });");
        write(
                web,
                "src/wrapper-b.ts",
                "export const send = (path: string) => fetch(path, { method: 'PATCH' });");
        write(web, "src/barrel.ts", "export * from './wrapper-a';");
        write(
                web,
                "src/use-barrel.ts",
                "import { send } from './barrel'; export const useBarrel = () =>"
                        + " send('/api/orders');");
        write(
                web,
                "src/wrapper.ts",
                "export const wrap = (path: string) => fetch(path, { method: 'POST' });");
        write(
                web,
                "src/use-wrapper.ts",
                "import { wrap } from './wrapper'; export const useWrapper = () =>"
                        + " wrap('/api/orders');");
        write(
                web,
                "src/alias/endpoint.ts",
                "export const call = (path: string) => fetch(path, { method: 'POST' });");
        write(
                web,
                "src/other/endpoint.ts",
                "export const call = (path: string) => fetch(path, { method: 'PATCH' });");
        write(
                web,
                "src/use-alias.ts",
                "import { call } from '@app/endpoint'; export const useAlias = () =>"
                        + " call('/api/orders');");
        write(
                web,
                "tsconfig.json",
                "{\"compilerOptions\":{\"paths\":{\"@app/*\":[\"./src/alias/*\"]}}}");

        Session held = new Session();
        held.ask(root, "entry_points");
        for (Map.Entry<String, Edit> edit : webEdits().entrySet()) {
            Map<String, String> before = webAnswers(held, root);
            edit.getValue().apply(root.resolve("src/main/java/shop"), web);
            Map<String, String> fresh = webAnswers(new Session(), root);
            assertEquals(fresh, webAnswers(held, root), edit.getKey());
            assertNotEquals(before, fresh, edit.getKey() + " shows in no answer");
        }
    }

    @Test
    void aTypeChangedInOneFileShowsInTheFilesThatStand() throws Exception {
        Path root = copy();
        Path web = root.resolve("web");
        write(
                web,
                "src/parts.ts",
                "export class Bolt { size = 1; }\nexport class Nut { size = 2; }\n");
        write(
                web,
                "src/box.ts",
                "import { Bolt, Nut } from './parts';\nexport class Box { item!: Bolt; }\n");
        write(
                web,
                "src/use-box.ts",
                "import { Box } from './box';\n"
                        + "export function weigh(box: Box) { return box.item.size; }\n");
        Session held = new Session();
        assertTrue(held.ask(root, "used_by Bolt.size").text().contains("weigh"));
        assertFalse(held.ask(root, "used_by Nut.size").text().contains("weigh"));

        replace(web.resolve("src/box.ts"), "item!: Bolt", "item!: Nut");

        assertFalse(held.ask(root, "used_by Bolt.size").text().contains("weigh"));
        assertTrue(held.ask(root, "used_by Nut.size").text().contains("weigh"));
    }
}
