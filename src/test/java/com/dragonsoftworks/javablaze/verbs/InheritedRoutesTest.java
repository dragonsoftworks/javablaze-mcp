package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Routes an abstract controller hands to the controllers that extend it. */
class InheritedRoutesTest {

    private static final String WEB =
            "package p; import org.springframework.web.bind.annotation.*; ";

    @Test
    void anOverloadDoesNotOverrideTheInheritedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                WEB
                        + "public abstract class Base { @GetMapping(\"/find\") public abstract"
                        + " String find(); }");
        Fixtures.write(
                root,
                "p/Sub.java",
                WEB
                        + "@RestController @RequestMapping(\"/sub\") class Sub extends Base {\n"
                        + "  public String find(int id) { return null; }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = g.answer("entry_points routes");
        assertTrue(out.contains("GET /sub/find"), out);
    }

    @Test
    void interfaceMappingsServeItsConcreteImplementers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/UserApi.java",
                WEB
                        + "@RequestMapping(\"/api/users\") interface UserApi {\n"
                        + "  @GetMapping(\"/{id}\") String get(long id);\n"
                        + "  @GetMapping(\"/all\") String all();\n"
                        + "  @GetMapping(\"/own\") String own();\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/UserController.java",
                "package p; import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController public class UserController implements UserApi {\n"
                        + "  public String get(long id) { return \"\"; }\n"
                        + "  public String all() { return \"\"; }\n"
                        + "  @GetMapping(\"/special\") public String own() { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/SpecialController.java",
                WEB
                        + "@RestController @RequestMapping(\"/special\") class SpecialController"
                        + " implements UserApi {\n"
                        + "  public String get(long id) { return \"\"; }\n"
                        + "  public String all() { return \"\"; }\n"
                        + "  public String own() { return \"\"; }\n"
                        + "}\n");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(
                out.contains("p/UserController.java:3  GET /api/users/{id} -> UserController.get"),
                out);
        assertTrue(
                out.contains("p/UserController.java:4  GET /api/users/all -> UserController.all"),
                out);
        assertTrue(out.contains("GET /api/users/special -> UserController.own"), out);
        assertFalse(out.contains("GET /api/users/own -> UserController.own"), out);
        assertTrue(out.contains("GET /special/{id} -> SpecialController.get"), out);
        assertFalse(out.contains("/special/api/users"), out);
        assertFalse(out.contains("UserApi."), out);
    }

    @Test
    void interfaceMappingsReachSuperAndSubInterfaceImplementers(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/UserApi.java",
                WEB
                        + "@RequestMapping(\"/api/users\") interface UserApi {\n"
                        + "  @GetMapping(\"/{id}\") String get(long id);\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/BaseController.java",
                "package p;\n"
                        + "abstract class BaseController implements UserApi {\n"
                        + "  public String get(long id) { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/ListedController.java",
                WEB
                        + "@RestController @RequestMapping(\"/listed\") class ListedController"
                        + " extends BaseController {}\n");
        Fixtures.write(root, "p/AdminApi.java", "package p; interface AdminApi extends UserApi {}");
        Fixtures.write(
                root,
                "p/AdminController.java",
                WEB
                        + "@RestController @RequestMapping(\"/admin\") class AdminController"
                        + " implements AdminApi {\n"
                        + "  public String get(long id) { return \"\"; }\n"
                        + "}\n");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(out.contains("GET /listed/{id} -> BaseController.get"), out);
        assertTrue(out.contains("GET /admin/{id} -> AdminController.get"), out);
    }

    @Test
    void aPathlessInterfaceServesUnderThePathOfItsController(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/ItemApi.java",
                WEB + "interface ItemApi {\n  @GetMapping(\"/{id}\") String get(long id);\n}\n");
        Fixtures.write(
                root,
                "p/ItemController.java",
                WEB
                        + "@RestController @RequestMapping(\"/items\") class ItemController"
                        + " implements ItemApi {\n"
                        + "  public String get(long id) { return \"\"; }\n"
                        + "}\n");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(out.contains("GET /items/{id} -> ItemController.get"), out);
        assertFalse(out.contains("ItemApi."), out);
    }

    @Test
    void twoInterfacesOfOneNameKeepTheirRoutes(@TempDir Path root) throws Exception {
        for (String p : new String[] {"a", "b"}) {
            Fixtures.write(
                    root,
                    p + "/UserApi.java",
                    "package "
                            + p
                            + "; import org.springframework.web.bind.annotation.*;\n"
                            + "@RequestMapping(\"/"
                            + p
                            + "\") interface UserApi {\n"
                            + "  @GetMapping(\"/x\") String get();\n"
                            + "}\n");
        }
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(out.contains("GET /a/x") && out.contains("GET /b/x"), out);
    }

    @Test
    void anUnimplementedInterfaceKeepsItsPrefixedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/UnusedApi.java",
                WEB
                        + "@RequestMapping(\"/unused\") interface UnusedApi {\n"
                        + "  @GetMapping(\"/{id}\") String get(long id);\n"
                        + "}\n");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(out.contains("p/UnusedApi.java:2  GET /unused/{id} -> UnusedApi.get"), out);
    }

    @Test
    void anOverrideInheritsItsBaseRouteUnderItsOwnPrefix(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/PlainBase.java",
                WEB
                        + "@RequestMapping(\"/plain\")\n"
                        + "public abstract class PlainBase {\n"
                        + "  @GetMapping public String plain() { return \"\"; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/PlainController.java",
                WEB
                        + "@RestController @RequestMapping(\"/api/plain\")\n"
                        + "class PlainController extends PlainBase {\n"
                        + "  @Override public String plain() { return \"\"; }\n"
                        + "}");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(
                out.contains("p/PlainController.java:3  GET /api/plain -> PlainController.plain"),
                out);
        assertFalse(out.contains("GET /plain ->"), out);
    }

    @Test
    void aGenericBaseRouteIsInheritedByTheConcreteOverride(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/BaseController.java",
                WEB
                        + "abstract class BaseController<T, ID> {\n"
                        + "  @GetMapping(\"/{id}\") public abstract T get(ID id);\n"
                        + "}");
        Fixtures.write(
                root,
                "p/CustomerController.java",
                WEB
                        + "@RestController @RequestMapping(\"/api/customers\")\n"
                        + "class CustomerController extends BaseController<Customer, Long> {\n"
                        + "  @Override public Customer get(Long id) { return null; }\n"
                        + "}");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("entry_points routes"));
        assertTrue(
                out.contains(
                        "p/CustomerController.java:3  GET /api/customers/{id} ->"
                                + " CustomerController.get"),
                out);
        assertFalse(out.contains("BaseController.get"), out);
    }

    @Test
    void eachConcreteControllerServesTheRoutesItDoesNotOverride(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                WEB
                        + "public abstract class Base { @GetMapping public String all() { return"
                        + " x(); } @PutMapping(\"/items/{id}\") public void put() {} String x() {"
                        + " return null; } }");
        Fixtures.write(
                root,
                "p/Logos.java",
                WEB
                        + "@RestController @RequestMapping(\"/api/logos\") class Logos extends Base"
                        + " {}");
        Fixtures.write(
                root,
                "p/Teams.java",
                WEB
                        + "@RestController @RequestMapping(\"/api/teams\") class Teams extends Base"
                        + " { @Override @GetMapping(\"/every\") public String all() { return null;"
                        + " } }");
        Fixtures.write(
                root,
                "p/Lone.java",
                WEB
                        + "@RequestMapping(\"/lone\") abstract class Lone { @GetMapping void one()"
                        + " {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("entry_points routes"));
        assertTrue(out.contains("routes (5)"), out);
        assertTrue(out.contains("p/Base.java:1  GET /api/logos -> Base.all"), out);
        assertTrue(out.contains("PUT /api/logos/items/{id} -> Base.put"), out);
        assertTrue(out.contains("PUT /api/teams/items/{id} -> Base.put"), out);
        assertTrue(out.contains("GET /api/teams/every -> Teams.all"), out);
        assertTrue(out.contains("GET /lone -> Lone.one"), out);
        assertFalse(out.contains("GET / ->"), out);
        assertTrue(FlatRows.of(g.answer("calls GET /api/logos")).contains("Base.x()"));
    }
}
