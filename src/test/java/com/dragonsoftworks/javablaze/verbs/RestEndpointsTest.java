package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class RestEndpointsTest {

    private static String entries(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
        return new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
    }

    @Test
    void jaxrsClassPathVerbAndMethodPathJoin(@TempDir Path root) throws Exception {
        String out =
                entries(
                        root,
                        "p/OrderResource.java",
                        "package p;\n"
                                + "import jakarta.ws.rs.GET;\n"
                                + "import javax.ws.rs.POST;\n"
                                + "import jakarta.ws.rs.Path;\n"
                                + "@Path(\"/orders\")\n"
                                + "public class OrderResource {\n"
                                + "  @GET @Path(\"/{id}\") public Order get() { return null; }\n"
                                + "  @POST public void create() {}\n"
                                + "  @Path(\"/sub\") public Object locator() { return null; }\n"
                                + "}\n");
        assertTrue(out.contains("GET /orders/{id} -> OrderResource.get"), out);
        assertTrue(out.contains("POST /orders -> OrderResource.create"), out);
        assertFalse(out.contains("locator"), out);
    }

    @Test
    void jaxrsInterfaceAndAbstractClassRoutesUseTheImplementation(@TempDir Path root)
            throws Exception {
        Path p = root.resolve("src/main/java/p");
        Files.createDirectories(p);
        Files.writeString(
                p.resolve("OrdersApi.java"),
                "package p;\n"
                        + "import jakarta.ws.rs.GET;\n"
                        + "import jakarta.ws.rs.Path;\n"
                        + "@Path(\"/orders\")\n"
                        + "public interface OrdersApi {\n"
                        + "  @GET @Path(\"/{id}\") String get(String id);\n"
                        + "}\n");
        Files.writeString(
                p.resolve("OrderResource.java"),
                "package p;\n"
                        + "public class OrderResource implements OrdersApi {\n"
                        + "  public String get(String id) { return id; }\n"
                        + "}\n");
        Files.writeString(
                p.resolve("BaseReport.java"),
                "package p;\n"
                        + "import jakarta.ws.rs.GET;\n"
                        + "import jakarta.ws.rs.Path;\n"
                        + "@Path(\"/reports\")\n"
                        + "public abstract class BaseReport {\n"
                        + "  @GET @Path(\"/daily\") public abstract String daily();\n"
                        + "}\n");
        Files.writeString(
                p.resolve("ReportResource.java"),
                "package p;\n"
                        + "public class ReportResource extends BaseReport {\n"
                        + "  public String daily() { return \"\"; }\n"
                        + "}\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("GET /orders/{id} -> OrderResource.get"), out);
        assertTrue(out.contains("GET /reports/daily -> ReportResource.daily"), out);
        assertFalse(out.contains("OrdersApi.get"), out);
        assertFalse(out.contains("BaseReport.daily"), out);
    }

    @Test
    void jaxrsNameWithoutItsImportIsNoRoute(@TempDir Path root) throws Exception {
        String out =
                entries(
                        root,
                        "p/OrderResource.java",
                        "package p;\n"
                                + "import other.GET;\n"
                                + "public class OrderResource { @GET public void get() {} }\n");
        assertFalse(out.contains("OrderResource"), out);
    }

    @Test
    void restClientInterfaceIsNotAnEndpoint(@TempDir Path root) throws Exception {
        String out =
                entries(
                        root,
                        "p/CustomerClient.java",
                        "package p;\n"
                            + "import jakarta.ws.rs.GET;\n"
                            + "import jakarta.ws.rs.Path;\n"
                            + "import"
                            + " org.eclipse.microprofile.rest.client.inject.RegisterRestClient;\n"
                            + "@RegisterRestClient @Path(\"/customers\")\n"
                            + "public interface CustomerClient { @GET Customer find(); }\n");
        assertFalse(out.contains("CustomerClient"), out);
    }

    @Test
    void aCustomRequestMappingMetaAnnotationPrefixesClassRoutes(@TempDir Path root)
            throws Exception {
        Path p = root.resolve("src/main/java/p");
        Files.createDirectories(p);
        Files.writeString(
                p.resolve("ApiController.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "import org.springframework.web.bind.annotation.RestController;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/api/v1\")\n"
                        + "@interface ApiController {}\n");
        Files.writeString(
                p.resolve("OrderApiController.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "@ApiController\n"
                        + "@RequestMapping({\"/orders\", \"/purchases\"})\n"
                        + "class OrderApiController {\n"
                        + "  @GetMapping(\"/{id}\")\n"
                        + "  String getOne() { return \"\"; }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String entries = g.answer("entry_points");
        assertTrue(entries.contains("GET /orders/{id} -> OrderApiController.getOne"), entries);
        assertTrue(entries.contains("GET /purchases/{id} -> OrderApiController.getOne"), entries);
        assertFalse(entries.contains("/api/v1"), entries);
        String used = g.answer("used_by GET /orders/{id}");
        assertTrue(used.contains("OrderApiController.getOne"), used);
    }

    @Test
    void anOwnMappingWinsOverTheOneAMetaAnnotationCarries(@TempDir Path root) throws Exception {
        Path p = root.resolve("src/main/java/p");
        Files.createDirectories(p);
        Files.writeString(
                p.resolve("ApiController.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "@RequestMapping(\"/api\")\n"
                        + "@interface ApiController {}\n");
        Files.writeString(
                p.resolve("Listing.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "@RequestMapping(path = \"/carried\")\n"
                        + "@interface Listing {}\n");
        Files.writeString(
                p.resolve("Plain.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "@ApiController\n"
                        + "class Plain {\n"
                        + "  @Listing\n"
                        + "  String carried() { return \"\"; }\n"
                        + "  @Listing\n"
                        + "  @GetMapping(\"/own\")\n"
                        + "  String own() { return \"\"; }\n"
                        + "}\n");
        Files.writeString(
                p.resolve("Bare.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "@ApiController\n"
                        + "@RequestMapping\n"
                        + "class Bare {\n"
                        + "  @GetMapping(\"/bare\")\n"
                        + "  String bare() { return \"\"; }\n"
                        + "}\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("ANY /api/carried -> Plain.carried"), out);
        assertTrue(out.contains("GET /api/own -> Plain.own"), out);
        assertFalse(out.contains("/api/carried -> Plain.own"), out);
        assertTrue(out.contains("GET /bare -> Bare.bare"), out);
        assertFalse(out.contains("/api/bare"), out);
    }

    @Test
    void aCustomMappingMetaAnnotationCarriesItsVerbAndAliasedPath(@TempDir Path root)
            throws Exception {
        Path p = root.resolve("src/main/java/p");
        Files.createDirectories(p);
        Files.writeString(
                p.resolve("JsonGet.java"),
                "package p;\n"
                        + "import java.lang.annotation.ElementType;\n"
                        + "import java.lang.annotation.Retention;\n"
                        + "import java.lang.annotation.RetentionPolicy;\n"
                        + "import java.lang.annotation.Target;\n"
                        + "import org.springframework.core.annotation.AliasFor;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "@Target(ElementType.METHOD)\n"
                        + "@Retention(RetentionPolicy.RUNTIME)\n"
                        + "@GetMapping\n"
                        + "public @interface JsonGet {\n"
                        + "  @AliasFor(annotation = GetMapping.class, attribute = \"path\")\n"
                        + "  String[] value() default {};\n"
                        + "}\n");
        Files.writeString(
                p.resolve("RequestGet.java"),
                "package p;\n"
                        + "import org.springframework.core.annotation.AliasFor;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "import org.springframework.web.bind.annotation.RequestMethod;\n"
                        + "@RequestMapping(method = RequestMethod.GET)\n"
                        + "public @interface RequestGet {\n"
                        + "  @AliasFor(annotation = RequestMapping.class, attribute = \"value\")\n"
                        + "  String[] path() default {};\n"
                        + "}\n");
        Files.writeString(
                p.resolve("OrderApiController.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "import org.springframework.web.bind.annotation.RestController;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/api/v1\")\n"
                        + "class OrderApiController {\n"
                        + "  @JsonGet(\"/orders\")\n"
                        + "  String list() { return \"\"; }\n"
                        + "  @RequestGet(path = \"/orders/{id}\")\n"
                        + "  String one() { return \"\"; }\n"
                        + "}\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("GET /api/v1/orders -> OrderApiController.list"), out);
        assertTrue(out.contains("GET /api/v1/orders/{id} -> OrderApiController.one"), out);
    }

    @Test
    void anAliasForARequestMappingPathGivesTheClassPrefix(@TempDir Path root) throws Exception {
        Path p = root.resolve("src/main/java/p");
        Files.createDirectories(p);
        Files.writeString(
                p.resolve("ApiController.java"),
                "package p;\n"
                        + "import org.springframework.core.annotation.AliasFor;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "@RequestMapping\n"
                        + "@interface ApiController {\n"
                        + "  @AliasFor(annotation = RequestMapping.class, attribute = \"path\")\n"
                        + "  String value() default \"\";\n"
                        + "}\n");
        Files.writeString(
                p.resolve("NamedGet.java"),
                "package p;\n"
                        + "import org.springframework.core.annotation.AliasFor;\n"
                        + "import org.springframework.stereotype.Component;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "@GetMapping\n"
                        + "@interface NamedGet {\n"
                        + "  @AliasFor(annotation = Component.class)\n"
                        + "  String value() default \"\";\n"
                        + "}\n");
        Files.writeString(
                p.resolve("Orders.java"),
                "package p;\n"
                        + "@ApiController(\"/orders\")\n"
                        + "class Orders {\n"
                        + "  @NamedGet(\"bean\")\n"
                        + "  String list() { return \"\"; }\n"
                        + "}\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("GET /orders -> Orders.list"), out);
        assertFalse(out.contains("bean"), out);
    }

    @Test
    void aMappingTwoAnnotationsDeepStillCounts(@TempDir Path root) throws Exception {
        Path p = root.resolve("src/main/java/p");
        Files.createDirectories(p);
        Files.writeString(
                p.resolve("ApiController.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.RequestMapping;\n"
                        + "@RequestMapping(\"/api\")\n"
                        + "@interface ApiController {}\n");
        Files.writeString(
                p.resolve("AdminController.java"),
                "package p;\n" + "@ApiController\n" + "@interface AdminController {}\n");
        Files.writeString(
                p.resolve("Ping.java"),
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.GetMapping;\n"
                        + "@GetMapping(\"/ping\")\n"
                        + "@interface Ping {}\n");
        Files.writeString(
                p.resolve("Health.java"), "package p;\n" + "@Ping\n" + "@interface Health {}\n");
        Files.writeString(
                p.resolve("Users.java"),
                "package p;\n"
                        + "@AdminController\n"
                        + "class Users {\n"
                        + "  @Health\n"
                        + "  String health() { return \"\"; }\n"
                        + "}\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("GET /api/ping -> Users.health"), out);
    }

    @Test
    void feignClientInterfaceIsNotAnEndpoint(@TempDir Path root) throws Exception {
        String out =
                entries(
                        root,
                        "p/CustomerClient.java",
                        "package p;\n"
                                + "import org.springframework.cloud.openfeign.FeignClient;\n"
                                + "import org.springframework.web.bind.annotation.GetMapping;\n"
                                + "@FeignClient(name = \"customers\")\n"
                                + "public interface CustomerClient { @GetMapping(\"/c\") Customer"
                                + " find(); }\n");
        assertFalse(out.contains("CustomerClient"), out);
    }
}
