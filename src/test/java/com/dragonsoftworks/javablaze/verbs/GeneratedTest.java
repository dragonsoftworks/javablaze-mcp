package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class GeneratedTest {

    private static final String API =
            "package p;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "public interface OrderApi {\n"
                    + "  String PATH_LIST = \"/orders\";\n"
                    + "  @RequestMapping(method = RequestMethod.GET, value = OrderApi.PATH_LIST)\n"
                    + "  String list();\n"
                    + "}\n";

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static void controller(Path root) throws Exception {
        write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi {\n"
                        + "  public String list() { return \"\"; }\n"
                        + "}\n");
    }

    private static String ask(Path root, String q) throws Exception {
        return new Grammar(SourceIndex.build(root, 2)).answer(q);
    }

    @Test
    void generatedInterfaceGivesRoutesAtOverrideAndNoRows(@TempDir Path root) throws Exception {
        write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertTrue(routes.contains("OrderController.java:5"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
        assertFalse(ask(root, "search OrderApi").contains("OrderApi.java"), "search");
        assertTrue(ask(root, "overview").contains("1 files"), "overview");
    }

    @Test
    void sameInterfaceUnderSrcMainIsOrdinarySource(@TempDir Path root) throws Exception {
        write(root, "src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("OrderApi.java:5"), routes);
        assertFalse(routes.contains("OrderController.java"), routes);
    }

    @Test
    void otherBuildFoldersStaySkipped(@TempDir Path root) throws Exception {
        write(root, "build/classes/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertFalse(routes.contains("/orders"), routes);
    }

    @Test
    void ignoredBuildGeneratedIsReadAndWatched(@TempDir Path root) throws Exception {
        write(root, ".gitignore", "build/\n");
        write(root, "build.gradle", "\n");
        write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        controller(root);
        git(root, "init", "-q");
        git(root, "add", ".");
        git(root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "x");
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
        write(
                root,
                "build/generated/src/main/java/p/OrderApi.java",
                API.replace("/orders", "/orders2")
                        .replace("PATH_LIST = \"/orders\"", "PATH_LIST = \"/orders2\""));
        SourceIndex index = SourceIndex.build(root, 2);
        assertTrue(new Grammar(index).answer("entry_points").contains("/orders2"));
    }

    private static void git(Path root, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        new ProcessBuilder(cmd).directory(root.toFile()).inheritIO().start().waitFor();
    }
}
