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
    void codeOfAWebClassWithMembersEndsWithItsSpecsButAnOutlineDoesNot(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\": \"w\"}");
        Fixtures.write(
                root,
                "web/src/my.service.ts",
                "export class MyService {\n"
                        + "  save(x: string): string { return x.trim(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/my.service.spec.ts",
                "import { MyService } from './my.service';\n"
                        + "it('x', () => { new MyService().save('a'); });\n");
        StringBuilder fields = new StringBuilder("export class LongService {\n");
        for (int i = 0; i < 204; i++) {
            fields.append("  field").append(i).append(" = ").append(i).append(";\n");
        }
        fields.append("}\n");
        Fixtures.write(root, "web/src/long.service.ts", fields.toString());
        Fixtures.write(
                root,
                "web/src/long.service.spec.ts",
                "import { LongService } from './long.service';\n"
                        + "it('y', () => { new LongService(); });\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String shortClass = g.answer("source MyService");
        assertTrue(shortClass.endsWith("tests (1)\n  web/src/my.service.spec.ts:2\n"), shortClass);
        assertFalse(g.answer("source LongService").contains("tests ("), shortClass);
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
