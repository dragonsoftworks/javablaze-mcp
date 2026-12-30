package com.dragonsoftworks.javablaze.rules;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.verbs.Grammar;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Every rule table end to end: a positive, a negative and a wrong-import case per rule. */
class EndpointRulesTest {

    private static final String SPRING_PKG = "org.springframework.web.bind.annotation.";
    private static final Map<String, String> SPRING_VERBS =
            Map.of(
                    "Get", "GET",
                    "Post", "POST",
                    "Put", "PUT",
                    "Patch", "PATCH",
                    "Delete", "DELETE");
    private static final List<String> JAXRS_VERBS =
            List.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    @TempDir static Path root;

    private static String routes;

    private static void source(String rel, String text) throws IOException {
        Path p = root.resolve("src/main/java").resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @BeforeAll
    static void project() throws Exception {
        springMappings();
        springScopedFixtures();
        springLookalikes();
        jaxRsMappings();
        jaxRsLookalikes();
        routes =
                new Grammar(SourceIndex.build(root, 2))
                                .answer("entry_points")
                                .lines()
                                .filter(l -> l.contains(" -> "))
                                .map(l -> l.strip().split("  ")[1])
                                .collect(Collectors.toCollection(TreeSet::new))
                                .stream()
                                .collect(Collectors.joining("\n"));
    }

    private static void springMappings() throws IOException {
        for (Map.Entry<String, String> v : SPRING_VERBS.entrySet()) {
            String n = v.getKey();
            source(
                    "sp/Sp" + n + ".java",
                    "package sp;\nimport "
                            + SPRING_PKG
                            + n
                            + "Mapping;\nimport "
                            + SPRING_PKG
                            + "RestController;\n@RestController\npublic class Sp"
                            + n
                            + " {\n  @"
                            + n
                            + "Mapping(\"/sp/"
                            + n.toLowerCase(Locale.ROOT)
                            + "\") String m() { return \"\"; }\n}\n");
        }
        source(
                "sp/SpRequest.java",
                "package sp;\nimport "
                        + SPRING_PKG
                        + "*;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/base\")\n"
                        + "public class SpRequest {\n"
                        + "  @RequestMapping(value = \"/one\", method = RequestMethod.PUT) String"
                        + " one() { return \"\"; }\n"
                        + "  @RequestMapping(\"/any\") String any() { return \"\"; }\n"
                        + "  @RequestMapping(path = {\"/a\", \"/b\"}, method ="
                        + " {RequestMethod.DELETE}) String many() { return \"\"; }\n"
                        + "  @RequestMapping(value = \"/verbs\", method = {RequestMethod.PUT,"
                        + " RequestMethod.POST}) String verbs() { return \"\"; }\n"
                        + "  @Deprecated String notARoute() { return \"\"; }\n"
                        + "  String unannotated() { return \"\"; }\n"
                        + "}\n");
        source(
                "sp/SpQualified.java",
                "package sp;\n"
                        + "@org.springframework.web.bind.annotation.RestController\n"
                        + "public class SpQualified {\n"
                        + "  @org.springframework.web.bind.annotation.PostMapping(\"/qualified\")"
                        + " String m() { return \"\"; }\n"
                        + "}\n");
    }

    private static void springScopedFixtures() throws IOException {
        source(
                "sp/SpConstants.java",
                "package sp;\nimport "
                        + SPRING_PKG
                        + "*;\n"
                        + "class SpConstA {\n"
                        + "  static final String P = \"/pa\";\n"
                        + "  @GetMapping(P) String a() { return \"\"; }\n"
                        + "}\n"
                        + "class SpConstB {\n"
                        + "  static final String P = \"/pb\";\n"
                        + "  @GetMapping(P) String b() { return \"\"; }\n"
                        + "}\n");
        source(
                "sp/SpPrefixes.java",
                "package sp;\nimport "
                        + SPRING_PKG
                        + "*;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/alpha\")\n"
                        + "class SpAlpha {\n"
                        + "  @GetMapping(\"/a\") String a() { return \"\"; }\n"
                        + "}\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/beta\")\n"
                        + "class SpBeta {\n"
                        + "  @GetMapping(\"/b\") String b() { return \"\"; }\n"
                        + "}\n");
    }

    /** Annotations that are no routes: another import, none, or a client. */
    private static void springLookalikes() throws IOException {
        source(
                "sp/SpWrongImport.java",
                "package sp;\n"
                        + "import com.acme.web.GetMapping;\n"
                        + "import com.acme.web.RequestMapping;\n"
                        + "import org.springframework.web.bind.annotation.RestController;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/wrongbase\")\n"
                        + "public class SpWrongImport {\n"
                        + "  @GetMapping(\"/wrong-spring\") String m() { return \"\"; }\n"
                        + "  @RequestMapping(\"/wrong-request\") String r() { return \"\"; }\n"
                        + "}\n");
        source(
                "sp/SpNoImport.java",
                "package sp;\n"
                        + "import org.springframework.web.bind.annotation.RestController;\n"
                        + "@RestController\n"
                        + "public class SpNoImport {\n"
                        + "  @GetMapping(\"/no-import\") String m() { return \"\"; }\n"
                        + "}\n");
        source(
                "sp/SpFeign.java",
                "package sp;\nimport org.springframework.cloud.openfeign.FeignClient;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "@FeignClient(name = \"x\")\npublic interface SpFeign {\n"
                        + "  @GetMapping(\"/feign\") String m();\n}\n");
    }

    private static void jaxRsMappings() throws IOException {
        for (String verb : JAXRS_VERBS) {
            for (String pkg : List.of("jakarta", "javax")) {
                String cls = "Rs" + pkg + verb;
                source(
                        "rs/" + cls + ".java",
                        "package rs;\nimport "
                                + pkg
                                + ".ws.rs."
                                + verb
                                + ";\nimport "
                                + pkg
                                + ".ws.rs.Path;\n@Path(\"/rs\")\npublic class "
                                + cls
                                + " {\n  @"
                                + verb
                                + "\n  @Path(\"/"
                                + pkg
                                + verb.toLowerCase(Locale.ROOT)
                                + "\")\n  public String m() { return \"\"; }\n}\n");
            }
        }
    }

    private static void jaxRsLookalikes() throws IOException {
        source(
                "rs/RsBare.java",
                "package rs;\nimport jakarta.ws.rs.GET;\npublic class RsBare {\n"
                        + "  @GET public String m() { return \"\"; }\n}\n");
        source(
                "rs/RsWrongImport.java",
                "package rs;\n"
                        + "import com.acme.rs.GET;\n"
                        + "import com.acme.rs.Path;\n"
                        + "@Path(\"/acme\")\n"
                        + "public class RsWrongImport {\n"
                        + "  @GET public String m() { return \"\"; }\n"
                        + "}\n");
        source(
                "rs/RsClient.java",
                "package rs;\nimport jakarta.ws.rs.GET;\nimport jakarta.ws.rs.Path;\n"
                        + "import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;\n"
                        + "@RegisterRestClient\n@Path(\"/client\")\npublic interface RsClient {\n"
                        + "  @GET @Path(\"/c\") String m();\n}\n");
        source(
                "rs/RsOnDemand.java",
                "package rs;\n"
                        + "import jakarta.ws.rs.*;\n"
                        + "@Path(\"/demand\")\n"
                        + "public class RsOnDemand {\n"
                        + "  @GET public String m() { return \"\"; }\n"
                        + "}\n");
    }

    private static void has(String route) {
        assertTrue(
                routes.contains(route + "\n") || routes.endsWith(route), route + " in\n" + routes);
    }

    private static void lacks(String needle) {
        assertFalse(routes.contains(needle), needle + " in\n" + routes);
    }

    @Test
    void everySpringVerbMakesItsRoute() {
        SPRING_VERBS.forEach((n, verb) ->
                has(verb + " /sp/" + n.toLowerCase(Locale.ROOT) + " -> Sp" + n + ".m"));
    }

    @Test
    void requestMappingReadsVerbPathsAndPrefix() {
        has("PUT /base/one -> SpRequest.one");
        has("ANY /base/any -> SpRequest.any");
        has("DELETE /base/a -> SpRequest.many");
        has("DELETE /base/b -> SpRequest.many");
        has("PUT /base/verbs -> SpRequest.verbs");
        has("POST /base/verbs -> SpRequest.verbs");
        lacks("notARoute");
        lacks("unannotated");
    }

    @Test
    void aQualifiedAnnotationNeedsNoImport() {
        has("POST /qualified -> SpQualified.m");
    }

    @Test
    void constantsResolveInTheirOwnType() {
        has("GET /pa -> SpConstA.a");
        has("GET /pb -> SpConstB.b");
        lacks("GET /pa -> SpConstB.b");
        lacks("GET /pb -> SpConstA.a");
    }

    @Test
    void eachControllerUsesItsOwnPrefix() {
        has("GET /alpha/a -> SpAlpha.a");
        has("GET /beta/b -> SpBeta.b");
        lacks("/alpha/b");
        lacks("/beta/a");
    }

    @Test
    void aSpringAnnotationFromAnotherPackageOrNoImportIsNoRoute() {
        lacks("wrong-spring");
        lacks("wrong-request");
        lacks("wrongbase");
        lacks("no-import");
    }

    @Test
    void aFeignClientIsNotAnEndpoint() {
        lacks("/feign");
    }

    @Test
    void everyJaxrsVerbInBothPackagesMakesItsRoute() {
        for (String verb : JAXRS_VERBS) {
            for (String pkg : List.of("jakarta", "javax")) {
                has(
                        verb
                                + " /rs/"
                                + pkg
                                + verb.toLowerCase(Locale.ROOT)
                                + " -> Rs"
                                + pkg
                                + verb
                                + ".m");
            }
        }
        has("GET /demand -> RsOnDemand.m");
        has("GET / -> RsBare.m");
    }

    @Test
    void aJaxrsAnnotationFromAnotherPackageOrOnAClientIsNoRoute() {
        lacks("RsWrongImport");
        lacks("/acme");
        lacks("RsClient");
        lacks("/client");
    }
}
