package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

class GeneratedTest {

    private static final String API =
            "package p;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "public interface OrderApi {\n"
                    + "  String PATH_LIST = \"/orders\";\n"
                    + "  @RequestMapping(method = RequestMethod.GET, value = OrderApi.PATH_LIST)\n"
                    + "  String list();\n"
                    + "}\n";

    private static void controller(Path root) throws Exception {
        Fixtures.write(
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
        Fixtures.write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertTrue(routes.contains("OrderController.java:5"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
        assertFalse(ask(root, "search OrderApi").contains("OrderApi.java"), "search");
    }

    @Test
    void interfaceUnderSrcMainAlsoServesAtItsController(@TempDir Path root) throws Exception {
        Fixtures.write(root, "src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("GET /orders -> OrderController.list"), routes);
        assertTrue(routes.contains("OrderController.java:5"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
    }

    @Test
    void onlyTheSameParameterOverrideGetsTheGeneratedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "build/generated/src/main/java/p/OrderApi.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "public interface OrderApi {\n"
                        + "  @GetMapping(\"/orders\")\n"
                        + "  String get(String id);\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi {\n"
                        + "  public String get(String id) { return id; }\n"
                        + "  public String get(Long id) { return null; }\n"
                        + "}\n");
        String routes = ask(root, "entry_points routes");
        int first = routes.indexOf("GET /orders -> OrderController.get");
        assertTrue(first >= 0, routes);
        assertTrue(first == routes.lastIndexOf("GET /orders -> OrderController.get"), routes);
    }

    @Test
    void aGenericParameterStillOverridesTheGeneratedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "build/generated/src/main/java/p/OrderApi.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "public interface OrderApi<T> {\n"
                        + "  @GetMapping(\"/orders\")\n"
                        + "  T get(T id);\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi<Order> {\n"
                        + "  public Order get(Order id) { return id; }\n"
                        + "}\n");
        Fixtures.write(root, "src/main/java/p/Order.java", "package p; public class Order {}");
        String routes = ask(root, "entry_points routes");
        assertTrue(routes.contains("GET /orders -> OrderController.get"), routes);
    }

    @Test
    void otherBuildFoldersStaySkipped(@TempDir Path root) throws Exception {
        Fixtures.write(root, "build/classes/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertFalse(routes.contains("/orders"), routes);
    }

    @Test
    void packagesNamedBuildOrTargetAreIndexed(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/pat/build/HttpOptions.java",
                "package pat.build; public class HttpOptions { public void apply() {} }");
        Fixtures.write(
                root,
                "src/main/java/ng/target/Widget.java",
                "package ng.target; public class Widget { public void frob() {} }");
        Fixtures.write(
                root,
                "pat/use/PatternApp.java",
                """
                package pat.use;
                import pat.build.HttpOptions;
                import ng.target.Widget;
                public class PatternApp {
                  void run(HttpOptions h, Widget w) { h.apply(); w.frob(); }
                }
                """);
        String search = ask(root, "search HttpOptions");
        assertTrue(search.contains("HttpOptions.java"), search);
        assertTrue(ask(root, "search Widget").contains("Widget.java"));
        String used = ask(root, "used_by HttpOptions.apply");
        assertTrue(used.contains("PatternApp"), used);
        assertTrue(used.contains("used_by (1)"), used);
        assertTrue(ask(root, "used_by Widget.frob").contains("PatternApp"));
    }

    @Test
    void packageClauseMakesBuildAndTargetFoldersPackages(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "pat/build/HttpOptions.java",
                "package pat.build; public class HttpOptions { public void apply() {} }");
        Fixtures.write(
                root,
                "ng/target/Widget.java",
                "package ng.target; public class Widget { public void frob() {} }");
        Fixtures.write(
                root,
                "pat/use/PatternApp.java",
                """
                package pat.use;
                import pat.build.HttpOptions;
                import ng.target.Widget;
                public class PatternApp {
                  void run(HttpOptions h, Widget w) { h.apply(); w.frob(); }
                }
                """);
        assertTrue(ask(root, "search HttpOptions").contains("HttpOptions.java"));
        assertTrue(ask(root, "search Widget").contains("Widget.java"));
        assertTrue(ask(root, "used_by HttpOptions.apply").contains("PatternApp"));
        assertTrue(ask(root, "used_by Widget.frob").contains("PatternApp"));
    }

    @Test
    void aHeaderBeforeThePackageClauseDoesNotHideItsFolder(@TempDir Path root) throws Exception {
        List<String> headers =
                List.of(
                        "/*\n * Copyright: package other;\n */\n",
                        "// Copyright package other;\n\n",
                        "/** Options. */ // one more\n/**/");
        for (int i = 0; i < headers.size(); i++) {
            Fixtures.write(
                    root,
                    "pat/build/H" + i + ".java",
                    headers.get(i) + "package pat.build;\npublic class H" + i + " {}");
            Fixtures.write(
                    root,
                    "build/tmp/G" + i + ".java",
                    headers.get(i) + "package tmp;\npublic class G" + i + " {}");
        }
        Fixtures.write(root, "build/tmp/None.java", "/* no package */ class None {}");
        Fixtures.write(
                root,
                "pat/build/package-info.java",
                "/** The build. */\n@Owned(by = \"us\", since = @Since(2))\npackage pat.build;\n");
        for (int i = 0; i < headers.size(); i++) {
            assertTrue(ask(root, "search H" + i).contains("H" + i + ".java"), headers.get(i));
            assertFalse(ask(root, "search G" + i).contains("G" + i + ".java"), headers.get(i));
        }
        assertFalse(ask(root, "search None").contains("None.java"));
    }

    @Test
    void ignoredBuildGeneratedIsReadAndWatched(@TempDir Path root) throws Exception {
        Fixtures.write(root, ".gitignore", "build/\n");
        Fixtures.write(root, "build.gradle", "\n");
        Fixtures.write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        controller(root);
        git(root, "init", "-q");
        git(root, "add", ".");
        git(root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "x");
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
        Fixtures.write(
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

    /** One spec generates a server interface and a client of the same name in another package. */
    @Test
    void aGeneratedClientOfTheSameNameHidesNoRoute(@TempDir Path root) throws Exception {
        for (String client : List.of("a-client", "z-client")) {
            Fixtures.write(
                    root,
                    "build/generated/"
                            + client
                            + "/src/main/java/c/"
                            + client.charAt(0)
                            + "/OrderApi.java",
                    "package c."
                            + client.charAt(0)
                            + ";\n"
                            + "public class OrderApi { public String list() { return \"\"; } }\n");
        }
        Fixtures.write(root, "build/generated/m-server/src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("GET /orders -> OrderController.list"), routes);
    }

    @Test
    void theImportTellsGeneratedInterfacesOfOneNameApart(@TempDir Path root) throws Exception {
        Fixtures.write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        Fixtures.write(
                root,
                "build/generated/src/main/java/q/OrderApi.java",
                API.replace("package p;", "package q;").replace("/orders", "/old-orders"));
        Fixtures.write(
                root,
                "src/main/java/web/OrderController.java",
                "package web;\n"
                        + "import p.OrderApi;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi {\n"
                        + "  public String list() { return \"\"; }\n"
                        + "}\n");
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("GET /orders -> OrderController.list"), routes);
        assertFalse(routes.contains("/old-orders"), routes);
    }
}
