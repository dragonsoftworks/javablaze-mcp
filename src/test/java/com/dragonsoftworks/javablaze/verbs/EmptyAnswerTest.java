package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class EmptyAnswerTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Client.java",
                "package p; @lombok.Data @lombok.Builder public class Client {\n"
                        + "  String terms; String unused; int lone; void idle() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  String a(Client c) { return c.getTerms(); }\n"
                        + "  Client b() { return Client.builder().terms(\"x\").build(); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void resolvedTargetWithoutRowsSaysZero(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String field = FlatRows.of(g.answer("used_by Client.lone"));
        assertTrue(field.contains("Client.java") && field.contains("used_by (0)"), field);
        assertTrue(FlatRows.of(g.answer("used_by Client.idle")).contains("used_by (0)"));
        assertTrue(FlatRows.of(g.answer("calls Client.idle")).contains("calls (0)"));
        assertTrue(FlatRows.of(g.answer("calls Client.lone")).contains("calls (0)"));
        assertTrue(FlatRows.of(g.answer("entry_points nomatch")).contains("entry_points (0)"));
        assertTrue(FlatRows.of(g.answer("used_by Nope.x")).contains("Not found"));
    }

    @Test
    void fieldUsersIncludeLombokAccessorsAndBuilder(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by Client.terms"));
        assertTrue(out.contains("Use.java:2") && out.contains("Use.java:3"), out);
    }
}
