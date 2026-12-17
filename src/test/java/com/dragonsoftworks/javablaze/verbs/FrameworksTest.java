package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class FrameworksTest {

    @Test
    void routesJoinClassPrefixConstantsAndRequestMethod(@TempDir Path root) throws Exception {
        write(
                root,
                "w/OrderController.java",
                "package w;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/orders\")\n"
                        + "class OrderController {\n"
                        + "  static final String BY_ID = \"/{id}\";\n"
                        + "  @GetMapping(BY_ID) Order get() { return null; }\n"
                        + "  @RequestMapping(value = \"/x\", method = RequestMethod.POST) void post() {}\n"
                        + "  @Value(\"${order.limit:5}\") private long limit;\n"
                        + "}\n");
        SourceIndex index = SourceIndex.build(root, 2);
        String out = new Grammar(index).answer("entry_points");
        assertTrue(out.contains("GET /orders/{id} -> OrderController.get"), out);
        assertTrue(out.contains("POST /orders/x -> OrderController.post"), out);
        assertFalse(out.contains("[by name"), out);
        assertFalse(new Grammar(index).answer("entry_points /x").contains("GET"));
    }

    @Test
    void prefixDroppedWhenLaterAnnotationHoldsParenLikeCodegraph(@TempDir Path root)
            throws Exception {
        write(
                root,
                "w/A.java",
                "package w;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/a\")\n"
                        + "@PreAuthorize(\"hasAuthority('X')\")\n"
                        + "class A { @GetMapping(\"/b\") void b() {} }\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("GET /b -> A.b"), out);
    }

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }
}
