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
