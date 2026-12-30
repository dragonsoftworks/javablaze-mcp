package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class UsedByTestsTest {

    private static String answer(Path root, String question) throws Exception {
        return new Grammar(TestsTest.project(root)).answer(question);
    }

    @Test
    void usersEndWithTheTests(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by Ship.ship");
        assertTrue(r.contains("used_by (") && r.indexOf("tests (2)") > r.indexOf("used_by ("), r);
        assertTrue(r.endsWith("SubTest.java:3  a  [through setUp]\n"), r);
    }

    @Test
    void unusedTargetStillSaysItHasNoTest(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by Ship.idle");
        assertTrue(r.contains("used_by (0)") && r.endsWith("tests (0)\n"), r);
    }

    @Test
    void templateOnlyMemberShowsTheSpec(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by PageComponent.go");
        assertTrue(r.endsWith("web/src/page.spec.ts:2  [through renderPage]\n"), r);
    }

    @Test
    void aMemberUsedByASubclassStillShowsTheSpecsOfItsClass(@TempDir Path root) throws Exception {
        TestsTest.project(root);
        Fixtures.write(
                root,
                "web/src/sub.component.ts",
                "import { PageComponent } from './page.component';\n"
                        + "export class SubComponent extends PageComponent {\n"
                        + "  run(): void { this.go(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/sub.spec.ts",
                "import { SubComponent } from './sub.component';\n"
                        + "it('runs', () => { new SubComponent().run(); });\n");
        String r = answer(root, "used_by PageComponent.go");
        assertTrue(r.contains("web/src/sub.spec.ts:2"), r);
        assertTrue(r.contains("web/src/page.spec.ts:2"), r);
    }

    @Test
    void testCodeAndLaterPagesHaveNoSection(@TempDir Path root) throws Exception {
        assertFalse(answer(root, "used_by ShipTest.send").contains("tests ("));
        assertFalse(answer(root, "used_by renderPage").contains("tests ("));
        Grammar g = new Grammar(TestsTest.project(root));
        String second = g.answer(new Grammar.Call(Tool.USED_BY, "Ship.ship", 0, 2));
        assertFalse(second.contains("tests ("), second);
    }
}
