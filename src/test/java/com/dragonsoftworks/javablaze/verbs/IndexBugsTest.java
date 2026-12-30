package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class IndexBugsTest {

    private static final String HEAD =
            "package p;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "@RestController\n"
                    + "public class C {\n";

    private static String ask(Path root, String q) throws Exception {
        return new Grammar(SourceIndex.build(root, 2)).answer(q);
    }

    @Test
    void parenthesisedLiteralFoldsToItsText(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/C.java",
                HEAD + "  @GetMapping(value = (\"x\"))\n  String x() { return \"\"; }\n}\n");
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("GET /x "), routes);
        assertFalse(routes.contains("\""), routes);
    }

    @Test
    void unresolvableQualifiedVerbGivesNoRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/C.java",
                HEAD
                        + "  @RequestMapping(method = Foo.Y, value = \"/a\")\n"
                        + "  String a() { return \"\"; }\n"
                        + "  @GetMapping(\"/b\")\n  String b() { return \"\"; }\n}\n");
        SourceIndex index = SourceIndex.build(root, 2);
        String routes = new Grammar(index).answer("entry_points");
        assertFalse(routes.contains("/a"), routes);
        assertTrue(routes.contains("GET /b "), routes);
    }

    @Test
    void ignoredMavenGeneratedSourcesAreRead(@TempDir Path root) throws Exception {
        Fixtures.write(root, ".gitignore", "target/\n");
        Fixtures.write(root, "pom.xml", "<project/>\n");
        Fixtures.write(
                root,
                "target/generated-sources/openapi/p/OrderApi.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "public interface OrderApi {\n"
                        + "  @GetMapping(\"/orders\")\n  String list();\n}\n");
        Fixtures.write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi {\n"
                        + "  public String list() { return \"\"; }\n}\n");
        new ProcessBuilder("git", "init", "-q").directory(root.toFile()).start().waitFor();
        new ProcessBuilder("git", "add", ".").directory(root.toFile()).start().waitFor();
        new ProcessBuilder(
                        "git",
                        "-c",
                        "user.name=t",
                        "-c",
                        "user.email=t@t",
                        "commit",
                        "-q",
                        "-m",
                        "x")
                .directory(root.toFile())
                .start()
                .waitFor();
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
    }
}
