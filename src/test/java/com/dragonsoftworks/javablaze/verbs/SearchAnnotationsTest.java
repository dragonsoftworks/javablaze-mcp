package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code search @Annotation} lists every declaration that carries it. */
class SearchAnnotationsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Service.java",
                """
                package p;
                @Marked
                class Service {
                  @Marked int count;
                  @Marked Service(@Marked String name) {}
                  @Marked void run() {}
                  void takes(
                      @Marked String s) {}
                  @org.springframework.scheduling.annotation.Scheduled(cron = "0 0 * * * *")
                  void job() {}
                  enum Kind {
                    @Marked ONE
                  }
                }
                record Money(@Marked int amount) {}
                @q.Full
                class Other {}
                """);
        Fixtures.write(
                root,
                "src/test/java/p/ServiceTest.java",
                "package p;\n@Marked\nclass ServiceTest {\n  @Marked void checks() {}\n}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void everyAnnotatedDeclarationIsOneRowByDeclarationLine(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("search @Marked"));
        assertTrue(out.contains("annotated ("), out);
        assertTrue(out.contains("p/Service.java:3  Service\n"), out);
        assertTrue(out.contains("p/Service.java:4  Service.count\n"), out);
        assertTrue(out.contains("p/Service.java:5  Service.<init>(String)\n"), out);
        assertTrue(out.contains("p/Service.java:6  Service.run()\n"), out);
        assertTrue(out.contains("p/Service.java:7  Service.takes(String)\n"), out);
        assertTrue(out.contains("p/Service.java:12  Service.Kind.ONE\n"), out);
        assertTrue(out.contains("p/Service.java:15  Money.amount\n"), out);
    }

    @Test
    void testCodeStandLastAndTagged(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("search @Marked"));
        int tests = out.indexOf("tests (2)");
        assertTrue(tests > out.indexOf("annotated ("), out);
        assertTrue(out.substring(tests).contains("p/ServiceTest.java:3  ServiceTest  [test]"), out);
        assertTrue(
                out.substring(tests).contains("p/ServiceTest.java:4  ServiceTest.checks()  [test]"),
                out);
        assertFalse(out.substring(0, tests).contains("ServiceTest"), out);
    }

    @Test
    void namesMatchSimpleOrFullCaseBlindWithGlobs(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(FlatRows.of(g.answer("search @Scheduled")).contains("Service.job()"));
        assertTrue(
                FlatRows.of(g.answer("search @org.springframework.scheduling.annotation.Scheduled"))
                        .contains("Service.job()"));
        assertTrue(FlatRows.of(g.answer("search @q.Full")).contains("Other"));
        assertTrue(FlatRows.of(g.answer("search @Full")).contains("Other"));
        assertTrue(FlatRows.of(g.answer("search @mark?d")).contains("Service.run()"));
        assertTrue(FlatRows.of(g.answer("search @Mark*")).contains("Service.count"));
    }

    @Test
    void noneFoundAndCommaListsAnswerLikeAnyPattern(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(g.answer("search @Missing").startsWith("Not found: @Missing"));
        assertTrue(g.answer("search @Missing*").startsWith("Not found: @Missing*"));
        String list = g.answer("search @Marked,@Missing");
        assertTrue(list.contains("== @Marked\nannotated ("), list);
        assertTrue(list.contains("== @Missing\nNot found: @Missing"), list);
        assertFalse(g.answer("search Marked").contains("annotated ("), "without @ unchanged");
    }
}
