package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The {@code tests} question: which tests to run for some names, and how. */
class TestsToolTest {

    private static final String SHIP_ROWS =
            "  src/test/java/p/ShipTest.java:5  two, +3\n"
                    + "  src/test/java/p/SubTest.java:3  a  [through setUp]\n";
    private static final String PAGE_ROW = "  web/src/page.spec.ts:2  [through renderPage]\n";

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project/>");
        Fixtures.write(root, "web/angular.json", "{}");
        return new Grammar(TestsTest.project(root));
    }

    @Test
    void namesGiveTheirTestsOnceAndTheCommandsThatRunThem(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals(
                "tests (2)\n" + SHIP_ROWS + "run  mvn test -Dtest=ShipTest,SubTest\n",
                g.answer("tests Ship.ship"));
        assertEquals(
                "tests (3)\n"
                        + SHIP_ROWS
                        + PAGE_ROW
                        + "run  mvn test -Dtest=ShipTest,SubTest\n"
                        + "run  cd web && npx ng test --watch=false --include=src/page.spec.ts\n",
                sorted(g.answer("tests Ship.ship, PageComponent.go")));
        assertEquals("tests (0)\n", g.answer("tests Ship.idle"));
    }

    /** The same rows in the order of the languages: nearness puts the spec between. */
    private static String sorted(String reply) {
        return reply.replace(PAGE_ROW, "").replace("run  mvn", PAGE_ROW + "run  mvn");
    }

    @Test
    void aFileStandsForAllItDeclaresAndATestForItself(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String file = g.answer("tests src/main/java/p/Ship.java");
        assertTrue(file.startsWith("tests (2)\n" + SHIP_ROWS.replace("5  two", "4  one")), file);
        assertEquals(file, g.answer("tests Ship, Ship.ship"));
        assertTrue(g.answer("tests web/src/page.component.ts").contains(PAGE_ROW));
        String own =
                "tests (1)\n  src/test/java/p/SubTest.java:3  a\nrun  mvn test -Dtest=SubTest\n";
        assertEquals(own, g.answer("tests SubTest"));
        assertEquals(own, g.answer("tests src/test/java/p/SubTest.java"));
        assertTrue(
                g.answer("tests page.spec.ts")
                        .startsWith("tests (1)\n  web/src/page.spec.ts:1\nrun  cd web && "));
    }

    @Test
    void anUnknownNameIsSaidAndTheOthersAnswered(@TempDir Path root) throws Exception {
        String r = project(root).answer("tests Shop.ship, Ship.ship, web/src/none.ts");
        assertTrue(r.startsWith("Not found: Shop.ship\n"), r);
        assertTrue(r.contains("Not found: web/src/none.ts\n"), r);
        assertTrue(r.contains("tests (2)\n" + SHIP_ROWS), r);
        assertFalse(project(root).answer("tests Shop.ship").contains("tests ("));
    }

    @Test
    void usersAndSourceOnlyCountTheTestsAndSayHowToList(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(g.answer("used_by Ship.ship").endsWith("\ntests (2): ask `tests Ship.ship`\n"));
        assertTrue(g.answer("source Ship.ship").endsWith("\ntests (2): ask `tests Ship.ship`\n"));
        assertTrue(g.answer("used_by Ship.idle").endsWith("\ntests (0)\n"));
    }

    @Test
    void theNearestTwentyAreListedAndRunTheRestOnTheNextPage(@TempDir Path root) throws Exception {
        for (int i = 10; i < 32; i++) {
            Fixtures.write(
                    root,
                    "src/test/java/p/More" + i + "Test.java",
                    "package p; class More"
                            + i
                            + "Test {\n"
                            + "  @org.junit.jupiter.api.Test void m() { new Front().go(new Ship());"
                            + " }\n"
                            + "}\n");
        }
        Grammar g = project(root);
        String first = g.answer("tests Ship.ship");
        assertTrue(first.startsWith("tests (24)\n"), first);
        assertTrue(first.contains("\n  +4 more (page 2)\nrun  mvn test -Dtest=More10Test,"), first);
        assertFalse(first.contains("More31Test"), first);
        String second = g.answer("tests Ship.ship page 2");
        assertTrue(second.contains("More31Test") && !second.contains("ShipTest"), second);
    }

    private static void orderTests(Path root, boolean nested) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/OrderService.java",
                "package p; public class OrderService { public String place(String item) { return"
                        + " \"placed:\" + item; } }");
        Fixtures.write(
                root,
                "src/test/java/p/BaseOrderTest.java",
                "package p;\n"
                        + "import org.junit.jupiter.api.Test;\n"
                        + "import static org.junit.jupiter.api.Assertions.assertEquals;\n"
                        + "abstract class BaseOrderTest {\n"
                        + "  abstract OrderService service();\n"
                        + "  @Test void inheritedPlaceTest() {\n"
                        + "    assertEquals(\"placed:pen\", service().place(\"pen\"));\n"
                        + "  }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/ConcreteOrderTest.java",
                "package p;\n"
                        + "class ConcreteOrderTest extends BaseOrderTest {\n"
                        + "  @Override OrderService service() { return new OrderService(); }\n"
                        + "}\n");
        if (nested) {
            Fixtures.write(
                    root,
                    "src/test/java/p/OrderServiceNestedTest.java",
                    "package p;\n"
                            + "import org.junit.jupiter.api.Nested;\n"
                            + "import org.junit.jupiter.api.Test;\n"
                            + "class OrderServiceNestedTest {\n"
                            + "  @Nested class WhenPlacing {\n"
                            + "    @Test void placesItem() { new OrderService().place(\"bag\"); }\n"
                            + "  }\n"
                            + "}\n");
        }
    }

    @Test
    void anAbstractTestsMethodIsListedAndRunInItsConcreteSubclass(@TempDir Path root)
            throws Exception {
        project(root);
        orderTests(root, false);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String r = g.answer("tests OrderService.place");
        assertTrue(r.startsWith("tests (1)\n"), r);
        assertTrue(r.contains("ConcreteOrderTest.inheritedPlaceTest"), r);
        assertTrue(r.contains("run  mvn test -Dtest=ConcreteOrderTest\n"), r);
        assertFalse(r.contains("run  mvn test -Dtest=BaseOrderTest"), r);
        String abstractAsked = g.answer("tests BaseOrderTest");
        assertEquals("tests (0)\n", abstractAsked);
        String concrete = g.answer("tests ConcreteOrderTest");
        assertTrue(concrete.startsWith("tests (1)\n"), concrete);
        assertTrue(concrete.contains("inheritedPlaceTest"), concrete);
        assertTrue(concrete.contains("run  mvn test -Dtest=ConcreteOrderTest\n"), concrete);
    }

    @Test
    void nestedTestsAreListedForTheirOuterClass(@TempDir Path root) throws Exception {
        project(root);
        orderTests(root, true);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String both = g.answer("tests OrderService.place");
        assertTrue(both.startsWith("tests (2)\n"), both);
        assertTrue(
                both.contains("ConcreteOrderTest") && both.contains("OrderServiceNestedTest"),
                both);
        for (String question :
                new String[] {
                    "tests OrderServiceNestedTest",
                    "tests src/test/java/p/OrderServiceNestedTest.java"
                }) {
            String r = g.answer(question);
            assertTrue(r.startsWith("tests (1)\n"), r);
            assertTrue(r.contains("OrderServiceNestedTest.java:") && r.contains("placesItem"), r);
            assertTrue(r.contains("run  mvn test -Dtest=OrderServiceNestedTest\n"), r);
        }
    }

    @Test
    void aConcreteBaseTestIsListedOnlyItself(@TempDir Path root) throws Exception {
        project(root);
        Fixtures.write(
                root,
                "src/main/java/p/OrderService.java",
                "package p; public class OrderService { public void place() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/PlainBaseTest.java",
                "package p; class PlainBaseTest {\n"
                    + "  @org.junit.jupiter.api.Test void base() { new OrderService().place(); }\n"
                    + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/ChildTest.java",
                "package p; class ChildTest extends PlainBaseTest {\n"
                        + "  @org.junit.jupiter.api.Test void child() {}\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String r = g.answer("tests OrderService.place");
        assertTrue(r.startsWith("tests (1)\n"), r);
        assertTrue(r.contains("PlainBaseTest.java:") && r.contains("base"), r);
        assertFalse(r.contains("ChildTest"), r);
        assertTrue(r.contains("run  mvn test -Dtest=PlainBaseTest\n"), r);
    }

    @Test
    void aPagePastTheLastSaysSo(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String r = g.answer("tests Ship.ship page 5");
        assertTrue(r.contains("past the end"), r);
    }

    @Test
    void anOverrideThatCallsSuperStillRunsTheSetUp(@TempDir Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project/>");
        Fixtures.write(
                root,
                "src/main/java/p/Ship.java",
                "package p; public class Ship { public void ship() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/BaseSetupTest.java",
                "package p;\n"
                        + "import org.junit.jupiter.api.BeforeEach;\n"
                        + "class BaseSetupTest {\n"
                        + "  @BeforeEach void setUp() { new Ship().ship(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/KeepTest.java",
                "package p;\n"
                        + "import org.junit.jupiter.api.BeforeEach;\n"
                        + "import org.junit.jupiter.api.Test;\n"
                        + "class KeepTest extends BaseSetupTest {\n"
                        + "  @Override @BeforeEach void setUp() { super.setUp(); }\n"
                        + "  @Test void kept() {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/DropTest.java",
                "package p;\n"
                        + "import org.junit.jupiter.api.BeforeEach;\n"
                        + "import org.junit.jupiter.api.Test;\n"
                        + "class DropTest extends BaseSetupTest {\n"
                        + "  @Override @BeforeEach void setUp() {}\n"
                        + "  @Test void dropped() {}\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String r = g.answer("tests Ship.ship");
        assertTrue(r.startsWith("tests (1)\n"), r);
        assertTrue(r.contains("KeepTest.java:6  kept  [through setUp]"), r);
        assertFalse(r.contains("DropTest"), r);
    }

    @Test
    void afterEachAndAfterAllRunTheCodeToo(@TempDir Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project/>");
        Fixtures.write(
                root,
                "src/main/java/p/Ship.java",
                "package p; public class Ship { public void ship() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/AfterEachTest.java",
                "package p;\n"
                        + "import org.junit.jupiter.api.AfterEach;\n"
                        + "import org.junit.jupiter.api.Test;\n"
                        + "class AfterEachTest {\n"
                        + "  @AfterEach void after() { new Ship().ship(); }\n"
                        + "  @Test void t() {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/AfterAllTest.java",
                "package p;\n"
                        + "import org.junit.jupiter.api.AfterAll;\n"
                        + "import org.junit.jupiter.api.Test;\n"
                        + "class AfterAllTest {\n"
                        + "  @AfterAll static void afterAll() { new Ship().ship(); }\n"
                        + "  @Test void t() {}\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String r = g.answer("tests Ship.ship");
        assertTrue(r.contains("AfterEachTest.java:6  t  [through after]"), r);
        assertTrue(r.contains("AfterAllTest.java:6  t  [through afterAll]"), r);
    }

    @Test
    void pathsWithParenthesesOrSpacesAnswerForTheirFilesAndTests(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "pom.xml", "<project/>");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root, "web/src/app/(auth)/login.ts", "export function login() { return true; }\n");
        Fixtures.write(
                root,
                "web/src/app/(auth)/login.spec.ts",
                "import { login } from './login';\n" + "it('logs in', () => { login(); });\n");
        Fixtures.write(
                root,
                "src/my dir/Spaced.java",
                "package p; public class Spaced { public void go() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/SpacedTest.java",
                "package p;\n"
                        + "class SpacedTest {\n"
                        + "  @org.junit.jupiter.api.Test void goes() { new Spaced().go(); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String target :
                new String[] {
                    "web/src/app/(auth)/login.ts",
                    "src/my dir/Spaced.java",
                    "web/src/app/(auth)/login.ts:1",
                    "src/my dir/Spaced.java:1-2"
                }) {
            String r = g.answer("tests " + target);
            assertFalse(r.startsWith("Not found"), target + "\n" + r);
            assertTrue(r.startsWith("tests (1)\n"), target + "\n" + r);
        }
        assertTrue(g.answer("tests web/src/app/(auth)/login.ts").contains("login.spec.ts:2"));
        assertTrue(g.answer("tests src/my dir/Spaced.java").contains("SpacedTest.java:3  goes"));
    }

    @Test
    void aModuleRunsFromTheBuildItBelongsTo(@TempDir Path root) throws Exception {
        String test =
                "package p; class ATest { @org.junit.jupiter.api.Test void a() { new A().a(); } }";
        String main = "package p; public class A { public void a() {} }";
        Fixtures.write(
                root,
                "back/pom.xml",
                "<project><modules><module>core</module></modules></project>");
        Fixtures.write(root, "back/mvnw", "");
        Fixtures.write(root, "back/core/pom.xml", "<project/>");
        Fixtures.write(root, "back/core/src/main/java/p/A.java", main);
        Fixtures.write(root, "back/core/src/test/java/p/ATest.java", test);
        assertTrue(
                new Grammar(SourceIndex.build(root, 1))
                        .answer("tests A.a")
                        .endsWith(
                                "run  cd back && ./mvnw -pl core -am test -Dtest=ATest"
                                        + " -Dsurefire.failIfNoSpecifiedTests=false\n"));
    }

    @Test
    void gradleRunsByTestFilterAndNoBuildFileGivesNoCommand(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "core/src/main/java/p/A.java",
                "package p; public class A { public void a() {} }");
        Fixtures.write(
                root,
                "core/src/test/java/p/ATest.java",
                "package p; class ATest { @org.junit.jupiter.api.Test void a() { new A().a(); } }");
        String none = new Grammar(SourceIndex.build(root, 1)).answer("tests A.a");
        assertTrue(none.endsWith("ATest.java:1  a\n"), none);
        Fixtures.write(root, "settings.gradle.kts", "include(\"core\")");
        Fixtures.write(root, "gradlew", "");
        Fixtures.write(root, "core/build.gradle.kts", "");
        String gradle = new Grammar(SourceIndex.build(root, 1)).answer("tests A.a");
        assertTrue(gradle.endsWith("run  ./gradlew :core:test --tests '*ATest'\n"), gradle);
    }
}
