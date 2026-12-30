package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class FunctionalTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "run/halo/app/core/extension/endpoint/CustomEndpoint.java",
                "package run.halo.app.core.extension.endpoint;\n"
                        + "public interface CustomEndpoint {\n"
                        + "  default GroupVersion groupVersion() {\n"
                        + "    return"
                        + " GroupVersion.parseAPIVersion(\"api.console.halo.run/v1alpha1\");\n"
                        + "  }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/UserService.java",
                "package p; @Service public class UserService { void update() {} }");
        Fixtures.write(
                root,
                "p/UserEndpoint.java",
                "package p;\n"
                    + "@Component\n"
                    + "public class UserEndpoint implements CustomEndpoint {\n"
                    + "  UserService users;\n"
                    + "  RouterFunction<ServerResponse> endpoint() {\n"
                    + "    return SpringdocRouteBuilder.route()\n"
                    + "        .PUT(\"/users/-/password\", this::change, b -> b.x())\n"
                    + "        .POST(\"/users/{name}/reset\", request -> { users.update(); return"
                    + " null; })\n"
                    + "        .build();\n"
                    + "  }\n"
                    + "  Mono<ServerResponse> change(ServerRequest r) { users.update(); return"
                    + " null; }\n"
                    + "}");
        Fixtures.write(
                root,
                "p/Reset.java",
                "package p;\n@Component\npublic class Reset {\n"
                        + "  RouterFunction<ServerResponse> r() {\n"
                        + "    return RouterFunctions.nest(path(\"/password-reset\"),\n"
                        + "        RouterFunctions.route().POST(\"/{token}\", this::go).build());\n"
                        + "  }\n"
                        + "  Mono<ServerResponse> go(ServerRequest r) { return null; }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void entryPointsListFunctionalRoutesWithMountPrefix(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points");
        assertTrue(
                out.contains("PUT /apis/api.console.halo.run/v1alpha1/users/-/password -> "), out);
        assertTrue(out.contains("UserEndpoint.change"), out);
        assertTrue(
                out.contains("POST /apis/api.console.halo.run/v1alpha1/users/{name}/reset"), out);
        assertTrue(out.contains("lambda in"), out);
        assertTrue(out.contains("POST /password-reset/{token} -> Reset.go"), out);
    }

    @Test
    void ownGroupVersionMountsAndAnUnreadableOneDoesNotFallBackToTheDefault(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "run/halo/app/core/extension/endpoint/CustomEndpoint.java",
                "package run.halo.app.core.extension.endpoint;\n"
                        + "public interface CustomEndpoint {\n"
                        + "  default GroupVersion groupVersion() {\n"
                        + "    return"
                        + " GroupVersion.parseAPIVersion(\"api.console.halo.run/v1alpha1\");\n"
                        + "  }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Own.java",
                "package p;\n"
                    + "@Component\n"
                    + "public class Own implements CustomEndpoint {\n"
                    + "  GroupVersion groupVersion() { return new GroupVersion(\"api.halo.run\","
                    + " \"v2\"); }\n"
                    + "  RouterFunction<ServerResponse> endpoint() {\n"
                    + "    return SpringdocRouteBuilder.route().POST(\"/own\", this::go).build();\n"
                    + "  }\n"
                    + "  Mono<ServerResponse> go(ServerRequest r) { return null; }\n"
                    + "}");
        Fixtures.write(
                root,
                "p/Computed.java",
                "package p;\n"
                        + "@Component\n"
                        + "public class Computed implements CustomEndpoint {\n"
                        + "  GroupVersion groupVersion() { return Utils.of(new Thing()); }\n"
                        + "  RouterFunction<ServerResponse> endpoint() {\n"
                        + "    return SpringdocRouteBuilder.route().POST(\"/computed\","
                        + " this::go).build();\n"
                        + "  }\n"
                        + "  Mono<ServerResponse> go(ServerRequest r) { return null; }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("POST /apis/api.halo.run/v2/own"), out);
        assertTrue(!out.contains("api.console.halo.run/v1alpha1/computed"), out);
    }

    @Test
    void usedByReachesRoutesThroughHandlerAndLambda(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by UserService.update depth 2");
        assertTrue(out.contains("PUT /apis/api.console.halo.run/v1alpha1/users/-/password"), out);
        assertTrue(
                out.contains("POST /apis/api.console.halo.run/v1alpha1/users/{name}/reset"), out);
        assertTrue(out.contains("depth 2"), out);
    }

    private static Grammar builderNest(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "p/Orders.java",
                "package p;\n"
                        + "@Component\n"
                        + "public class Orders {\n"
                        + "  static final String BASE = \"/orders\";\n"
                        + "  RouterFunction<ServerResponse> r(String dyn) {\n"
                        + "    return route()\n"
                        + "        .nest(\"/customers/{name}\", b -> b.GET(\"/x\", this::x))\n"
                        + "        .nest(path(\"/inv\"), () ->"
                        + " route().POST(this::create).GET(\"/{id}\", this::x).build())\n"
                        + "        .nest(path(dyn), () -> route().GET(\"/y\", this::x).build())\n"
                        + "        .build();\n"
                        + "  }\n"
                        + "  Mono<ServerResponse> x(ServerRequest r) { return null; }\n"
                        + "  Mono<ServerResponse> create(ServerRequest r) { return null; }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void builderNestComposesPrefixes(@TempDir Path root) throws Exception {
        String out = builderNest(root).answer("entry_points");
        assertTrue(out.contains("GET /customers/{name}/x -> Orders.x"), out);
        assertTrue(out.contains("POST /inv -> Orders.create"), out);
        assertTrue(out.contains("GET /inv/{id} -> Orders.x"), out);
        assertTrue(out.contains("GET -> Orders.x"), out);
        assertTrue(!out.contains("GET /y"), out);
    }

    private static Grammar externalReceiver(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "p/OrderHandler.java",
                "package p;\n"
                    + "public class OrderHandler {\n"
                    + "  Helper helper;\n"
                    + "  public Mono<ServerResponse> list(ServerRequest r) { helper.load(); return"
                    + " null; }\n"
                    + "}");
        Fixtures.write(root, "p/Helper.java", "package p; public class Helper { void load() {} }");
        Fixtures.write(
                root,
                "p/Routes.java",
                "package p;\n"
                        + "public class Routes {\n"
                        + "  OrderHandler handler;\n"
                        + "  RouterFunction<ServerResponse> r() {\n"
                        + "    return route().GET(\"/x\", handler::list).build();\n"
                        + "  }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/UnknownRoutes.java",
                "package p;\n"
                        + "public class UnknownRoutes {\n"
                        + "  Mystery handler;\n"
                        + "  RouterFunction<ServerResponse> r() {\n"
                        + "    return route().GET(\"/u\", handler::list).build();\n"
                        + "  }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aFunctionalRouteReachesItsExternalHandlerThroughTheReceiver(@TempDir Path root)
            throws Exception {
        Grammar g = externalReceiver(root);
        String calls = g.answer("calls GET /x");
        assertTrue(calls.contains("target  OrderHandler.list"), calls);
        assertTrue(calls.contains("Helper.load()"), calls);
        String used = g.answer("used_by GET /x");
        assertTrue(used.contains("target  OrderHandler.list"), used);
        assertTrue(used.contains("Routes.java"), used);
        String helper = g.answer("used_by Helper.load depth 2");
        assertTrue(helper.contains("GET /x"), helper);
    }

    @Test
    void anUnknownExternalReceiverLinksNoHandler(@TempDir Path root) throws Exception {
        Grammar g = externalReceiver(root);
        String calls = g.answer("calls GET /u");
        assertTrue(!calls.contains("OrderHandler.list"), calls);
        assertTrue(!calls.contains("Helper.load"), calls);
        assertTrue(!g.answer("used_by GET /u").contains("p/Routes.java"), calls);
    }

    private static Grammar handlerRoutes(Path root, String body) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "p/UserHandler.java",
                "package p; public class UserHandler {\n"
                        + "  public Mono<ServerResponse> one(ServerRequest r) { return null; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Routes.java",
                "package p;\n"
                        + "class Routes {\n"
                        + "  RouterFunction<ServerResponse> r(UserHandler h) {\n"
                        + body
                        + "  }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void builderPathOpensAScopeThatNests(@TempDir Path root) throws Exception {
        String out =
                handlerRoutes(
                                root,
                                "    return route()\n"
                                        + "        .path(\"/a\", b -> b.GET(\"/{id}\","
                                        + " h::one).POST(h::one)\n"
                                        + "            .path(\"/b\", c -> c.PUT(\"/c\","
                                        + " h::one))).build();\n")
                        .answer("entry_points");
        assertTrue(out.contains("GET /a/{id} -> "), out);
        assertTrue(out.contains("POST /a -> "), out);
        assertTrue(out.contains("PUT /a/b/c -> "), out);
    }

    @Test
    void aPredicateGivesVerbPathOrNeither(@TempDir Path root) throws Exception {
        String out =
                handlerRoutes(
                                root,
                                "    route(GET(\"/g\").and(accept(JSON)), h::one);\n"
                                        + "    route(path(\"/x\").and(method(HttpMethod.POST)),"
                                        + " h::one);\n"
                                        + "    route().GET(\"/d\", accept(JSON), h::one)\n"
                                        + "        .nest(accept(JSON), c -> c.GET(\"/y\","
                                        + " h::one))\n"
                                        + "        .PUT(contentType(JSON), h::one)\n"
                                        + "        .nest(path(\"/n\").and(accept(JSON)),"
                                        + " c -> c.GET(\"/z\", h::one)).build();\n"
                                        + "    return null;\n")
                        .answer("entry_points");
        assertTrue(out.contains("GET /g -> "), out);
        assertTrue(out.contains("POST /x -> "), out);
        assertTrue(out.contains("GET /d -> "), out);
        assertTrue(out.contains("GET /y -> "), out);
        assertTrue(out.contains("PUT / -> "), out);
        assertTrue(out.contains("GET /n/z -> "), out);
    }

    @Test
    void aRouteNamesTheMethodItsReferenceResolvesTo(@TempDir Path root) throws Exception {
        Grammar g =
                handlerRoutes(
                        root,
                        "    route(GET(\"/users\"), h::one);\n"
                                + "    route(GET(\"/lost\"), mystery::list);\n"
                                + "    return null;\n");
        String out = g.answer("entry_points");
        assertTrue(out.contains("GET /users -> UserHandler.one"), out);
        assertTrue(out.contains("GET /lost -> mystery::list"), out);
        String found = g.answer("search UserHandler.one");
        assertTrue(found.contains("GET /users -> UserHandler.one"), found);
    }
}
