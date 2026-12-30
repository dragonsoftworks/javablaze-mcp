package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/** One session over a copy of the fullstack fixture: every edit shows in the next ask. */
class SessionEditsTest {

    @TempDir Path dir;

    private Path copy() throws Exception {
        Path from = Path.of(getClass().getResource("/fixtures/fullstack").toURI());
        try (Stream<Path> files = Files.walk(from)) {
            for (Path p : (Iterable<Path>) files::iterator) {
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

        assertFalse(s.ask(root, "used_by GET /invoices").text().contains("App.tsx:1"));
        replace(
                app,
                "await fetch('/api/orders', { method: 'POST' });",
                "await fetch('/api/orders/x', { method: 'PUT' });");
        assertTrue(s.ask(root, "used_by PUT /api/orders/x").text().contains("App.tsx"));

        Files.delete(service);
        assertFalse(s.ask(root, "search OrderService").text().contains("OrderService.java"));
    }
}
