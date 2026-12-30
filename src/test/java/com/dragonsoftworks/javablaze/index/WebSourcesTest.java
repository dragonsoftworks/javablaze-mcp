package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.verbs.Grammar;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The web walk, its skip list, freshness over web files and the frontend-off path. */
class WebSourcesTest {

    @TempDir Path root;
    @TempDir Path plain;

    private void write(String rel, String text) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private void project() throws IOException {
        write("web/package.json", "{}");
        write("web/src/App.tsx", "export const A = () => <div/>;");
        write("web/src/api.ts", "export const x = 1;");
        write("web/src/api.spec.ts", "x");
        write("web/src/types.d.ts", "x");
        write("web/src/lib.min.js", "x");
        write("web/src/__tests__/b.ts", "x");
        write("web/node_modules/dep/index.js", "x");
        write("web/dist/main.js", "x");
        write("web/.angular/cache.js", "x");
        write("svc/pom.xml", "<project/>");
        write("svc/package.json", "{}");
        write("svc/frontend/package.json", "{}");
        write("svc/frontend/app.js", "let a = 1;");
        write("svc/src/main/java/Order.java", "class Order { void place() {} }");
        write("loose/util.ts", "export {};");
    }

    @Test
    void walkListsWebRootsAndTheTypeScriptOutsideThemWithItsTemplates() throws Exception {
        project();
        write("loose/util.html", "<p></p>");
        write("loose/tool.js", "x");
        write("docs/page.html", "<p></p>");
        assertEquals(
                List.of(
                        "loose/util.html",
                        "loose/util.ts",
                        "svc/frontend/app.js",
                        "web/src/App.tsx",
                        "web/src/api.ts",
                        "web/src/types.d.ts"),
                Sources.list(root).web());
    }

    @Test
    void outputFolderNamesUnderWebSrcStaySources() throws Exception {
        write("web/package.json", "{}");
        write("web/src/build/thing.ts", "export const a = 1;");
        write("web/src/target/widget.ts", "export const b = 1;");
        write("web/dist/main.js", "x");
        write("web/build/out.js", "x");
        assertEquals(
                List.of("web/src/build/thing.ts", "web/src/target/widget.ts"),
                Sources.list(root).web());
    }

    @Test
    void anIgnoredGeneratedFolderIsKeptAndAnIgnoredDistIsNot() throws Exception {
        write("web/package.json", "{}");
        write("web/.gitignore", "src/generated-sources/\ndist/\n");
        write("web/src/app.ts", "export const a = 1;");
        write("web/src/generated-sources/apis/OrderApi.ts", "export class OrderApi {}");
        write("web/dist/main.js", "x");
        new ProcessBuilder("git", "init", "-q").directory(root.toFile()).start().waitFor();
        assertEquals(
                List.of("web/src/app.ts", "web/src/generated-sources/apis/OrderApi.ts"),
                Sources.list(root).web());
    }

    @Test
    void aBuildFileWithoutJavaSourcesIsNoBarToTheFrontend() throws Exception {
        write("ui/pom.xml", "<project/>");
        write("ui/package.json", "{}");
        write("ui/src/app.ts", "export const a = 1;");
        write("svc/pom.xml", "<project/>");
        write("svc/package.json", "{}");
        write("svc/src/main/java/Order.java", "class Order { void place() {} }");
        write("svc/src/ui.ts", "export const b = 1;");
        assertEquals(List.of("svc/src/ui.ts", "ui/src/app.ts"), Sources.list(root).web());
    }

    @Test
    void aWebEditAndANewWebFileMakeTheIndexStale() throws Exception {
        project();
        SourceIndex index = SourceIndex.build(root, 2);
        assertEquals(5, index.webFiles().size());
        assertFalse(index.web("web/src/App.tsx", "(program) @n").isEmpty());
        assertTrue(index.web("web/src/api.spec.ts", "(program) @n").isEmpty());
        assertFalse(index.changed());
        write("web/src/api.ts", "export const x = 22222;");
        assertTrue(index.changed());
        index = SourceIndex.build(root, 2);
        write("web/src/new.ts", "export {};");
        assertTrue(index.changed());
    }

    @Test
    void aThrowingLoaderLeavesJavaFactsIntact() throws Exception {
        project();
        SourceIndex index =
                SourceIndex.build(
                        root,
                        2,
                        Endpoint.ALL,
                        new Syntax(lang -> {
                            throw new UnsatisfiedLinkError("no native");
                        }));
        assertEquals(5, index.webFiles().size());
        assertTrue(index.web("web/src/App.tsx", "(program) @n").isEmpty());
        assertEquals(1, index.files().size());
        assertFalse(index.changed());
    }

    @Test
    void noNativeAnswersLikeARepoWithNoWebFiles() throws Exception {
        write("svc/src/main/java/Order.java", "class Order { void place() {} }");
        Syntax off =
                new Syntax(lang -> {
                    throw new UnsatisfiedLinkError("no native");
                });
        Files.createDirectories(plain.resolve("svc/src/main/java"));
        Files.copy(
                root.resolve("svc/src/main/java/Order.java"),
                plain.resolve("svc/src/main/java/Order.java"));
        project();
        for (String q : List.of("overview", "entry_points")) {
            assertEquals(
                    new Grammar(SourceIndex.build(plain, 1))
                            .answer(q)
                            .replace(plain.toString(), "R"),
                    new Grammar(SourceIndex.build(root, 1, Endpoint.ALL, off))
                            .answer(q)
                            .replace(root.toString(), "R"),
                    q);
        }
    }
}
