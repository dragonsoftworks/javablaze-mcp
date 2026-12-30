package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class SourceTestsTest {

    private static String answer(Path root, String question) throws Exception {
        return new Grammar(TestsTest.project(root)).answer(question);
    }

    @Test
    void codeOfAMethodEndsWithItsTests(@TempDir Path root) throws Exception {
        String r = answer(root, "source Ship.ship");
        assertTrue(r.contains("tests (2)") && r.endsWith("a  [through setUp]\n"), r);
    }

    @Test
    void codeOfAWebMemberEndsWithItsSpecs(@TempDir Path root) throws Exception {
        String r = answer(root, "source PageComponent.go");
        assertTrue(r.endsWith("web/src/page.spec.ts:2  [through renderPage]\n"), r);
    }

    @Test
    void aTypeIsReachedByCallsOfItsMethods(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Thing.java",
                "package p; public class Thing { public void run() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Things.java",
                "package p; public class Things { static Thing make() { return null; } }");
        Fixtures.write(
                root,
                "src/test/java/p/ThingsTest.java",
                "package p; class ThingsTest {\n"
                        + "  @org.junit.jupiter.api.Test void runs() { Things.make().run(); }\n"
                        + "}\n");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("source Thing");
        assertTrue(r.contains("ThingsTest.java:2  runs"), r);
    }

    @Test
    void severalTargetsOutlinesAndTestCodeHaveNoSection(@TempDir Path root) throws Exception {
        assertFalse(answer(root, "source Ship.ship, Ship.idle").contains("tests ("));
        assertFalse(answer(root, "source src/main/java/p/Ship.java").contains("tests ("));
        assertFalse(answer(root, "source ShipTest.send").contains("tests ("));
    }
}
