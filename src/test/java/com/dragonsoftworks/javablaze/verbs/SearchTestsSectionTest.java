package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code search} ends with the test types a pattern names. */
class SearchTestsSectionTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "src/main/java/p/Order.java", "package p; class Order { int total; }");
        Fixtures.write(
                root,
                "src/test/java/p/OrderTest.java",
                "package p;\nclass OrderTest {\n  int seed;\n  void totals() {}\n}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void testTypesStandLastAndTagged(@TempDir Path root) throws Exception {
        String out = project(root).answer("search Order");
        int tests = out.indexOf("tests (1)\n");
        assertTrue(tests > out.indexOf("declarations (1)"), out);
        assertTrue(out.substring(tests).contains("OrderTest  [test]"), out);
        assertFalse(out.substring(0, tests).contains("OrderTest"), out);
    }

    @Test
    void theirMembersNeedADot(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertFalse(g.answer("search totals").contains("OrderTest.totals"));
        String out = FlatRows.of(g.answer("search OrderTest.*"));
        assertTrue(out.startsWith("tests (2)\n"), out);
        assertTrue(out.contains(":3  OrderTest.seed  [test]"), out);
        assertTrue(out.contains(":4  OrderTest.totals()  [test]"), out);
    }

    @Test
    void aNameOnlyTestsHaveIsFound(@TempDir Path root) throws Exception {
        String out = project(root).answer("search OrderTest");
        assertTrue(out.startsWith("tests (1)\n"), out);
        assertTrue(out.contains("OrderTest (2 members)  [test]"), out);
    }
}
