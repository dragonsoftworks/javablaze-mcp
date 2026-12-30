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
        assertTrue(gradle.endsWith("run  ./gradlew :core:test --tests 'p.ATest'\n"), gradle);
    }

    @Test
    void eachAngularProjectIsNamedAndRunsItsOwnSpecs(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "angular.json",
                "{\"projects\": {\n"
                        + "  \"web\": {\"root\": \"projects/web\"},\n"
                        + "  \"admin\": {\"root\": \"projects/admin\"}\n"
                        + "}}\n");
        Fixtures.write(root, "package.json", "{}");
        Fixtures.write(
                root,
                "projects/web/src/app/cart.ts",
                "export class Cart { total() { return 1; } }");
        Fixtures.write(
                root,
                "projects/web/src/app/cart.service.spec.ts",
                "import { Cart } from './cart';\n"
                        + "describe('w', () => { it('x', () => { new Cart().total(); }); });\n");
        Fixtures.write(
                root,
                "projects/web/src/app/other.spec.ts",
                "import { Cart } from './cart';\n"
                        + "describe('o', () => { it('y', () => { new Cart().total(); }); });\n");
        Fixtures.write(
                root,
                "projects/admin/src/app/admin.service.spec.ts",
                "import { Cart } from '../../../web/src/app/cart';\n"
                        + "describe('a', () => { it('z', () => { new Cart().total(); }); });\n");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("tests Cart.total");
        String rows =
                "tests (3)\n"
                        + "  projects/admin/src/app/admin.service.spec.ts:2\n"
                        + "  projects/web/src/app/cart.service.spec.ts:2\n"
                        + "  projects/web/src/app/other.spec.ts:2\n";
        assertEquals(
                rows
                        + "run  npx ng test admin --watch=false --include="
                        + "projects/admin/src/app/admin.service.spec.ts\n"
                        + "run  npx ng test web --watch=false --include="
                        + "projects/web/src/app/cart.service.spec.ts"
                        + " --include=projects/web/src/app/other.spec.ts\n",
                r);
    }

    @Test
    void aTestUnderTestsWithoutASuffixIsRunAndItsHelperIsNoRow(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/angular.json", "{}");
        Fixtures.write(root, "web/package.json", "{}");
        Fixtures.write(root, "web/src/cart.ts", "export class Cart { total() { return 1; } }");
        Fixtures.write(
                root,
                "web/src/__tests__/cart.ts",
                "import { Cart } from '../cart';\n"
                        + "describe('cart', () => { it('x', () => { new Cart().total(); });"
                        + " });\n");
        Fixtures.write(
                root,
                "web/src/__tests__/helper.ts",
                "import { Cart } from '../cart';\n"
                        + "export function make() { return new Cart().total(); }\n");
        Fixtures.write(
                root,
                "web/src/foo.integration-test.ts",
                "import { Cart } from './cart';\n"
                        + "describe('foo', () => { it('y', () => { new Cart().total(); });"
                        + " });\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String r = g.answer("tests Cart.total");
        assertEquals(
                "tests (2)\n"
                        + "  web/src/__tests__/cart.ts:2\n"
                        + "  web/src/foo.integration-test.ts:2\n"
                        + "run  cd web && npx ng test --watch=false"
                        + " --include=src/__tests__/cart.ts"
                        + " --include=src/foo.integration-test.ts\n",
                r);
        assertTrue(
                g.answer("tests web/src/__tests__/cart.ts")
                        .startsWith("tests (1)\n  web/src/__tests__/cart.ts:1\n"),
                g.answer("tests web/src/__tests__/cart.ts"));
        assertTrue(
                g.answer("tests web/src/__tests__/helper.ts").startsWith("tests (0)\n"),
                g.answer("tests web/src/__tests__/helper.ts"));
    }

    @Test
    void gradleRunsIntegrationTestsInTheirTaskWithTheFullClassName(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "core/src/main/java/p/Order.java",
                "package p; public class Order { public int total() { return 1; } }");
        Fixtures.write(
                root,
                "core/src/integrationTest/java/p/OrderIT.java",
                "package p; class OrderIT {\n"
                        + "  @org.junit.jupiter.api.Test void total() { new Order().total(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "core/src/test/java/p/OrderTest.java",
                "package p; class OrderTest {\n"
                        + "  @org.junit.jupiter.api.Test void total() { new Order().total(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "core/src/test/java/p/ExtraOrderTest.java",
                "package p; class ExtraOrderTest {\n"
                        + "  @org.junit.jupiter.api.Test void other() {}\n"
                        + "}\n");
        Fixtures.write(root, "settings.gradle.kts", "include(\"core\")");
        Fixtures.write(root, "gradlew", "");
        Fixtures.write(root, "core/build.gradle.kts", "");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("tests Order.total");
        assertTrue(
                r.endsWith(
                        "run  ./gradlew :core:integrationTest --tests 'p.OrderIT'\n"
                                + "run  ./gradlew :core:test --tests 'p.OrderTest'\n"),
                r);
        assertFalse(r.contains("ExtraOrderTest"), r);
    }

    @Test
    void aModuleInACommentDoesNotMakeTheParentABuildRoot(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "pom.xml",
                "<project>\n" + "  <!-- example: <module>foo</module> -->\n" + "</project>\n");
        Fixtures.write(root, "sub/pom.xml", "<project/>");
        Fixtures.write(
                root,
                "sub/src/main/java/p/Solo.java",
                "package p; public class Solo { public void run() {} }");
        Fixtures.write(
                root,
                "sub/src/test/java/p/SoloTest.java",
                "package p; class SoloTest {\n"
                        + "  @org.junit.jupiter.api.Test void t() { new Solo().run(); }\n"
                        + "}\n");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("tests Solo.run");
        assertTrue(r.endsWith("run  cd sub && mvn test -Dtest=SoloTest\n"), r);
    }

    @Test
    void aParentThatDoesNotListTheModuleIsNoBuildRoot(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "pom.xml", "<project><modules><module>other</module></modules></project>");
        Fixtures.write(root, "other/pom.xml", "<project/>");
        Fixtures.write(
                root,
                "sub/pom.xml",
                "<project><parent><groupId>g</groupId><artifactId>a</artifactId>"
                        + "<relativePath>../pom.xml</relativePath></parent></project>");
        Fixtures.write(
                root,
                "sub/src/main/java/p/Solo.java",
                "package p; public class Solo { public void run() {} }");
        Fixtures.write(
                root,
                "sub/src/test/java/p/SoloTest.java",
                "package p; class SoloTest {\n"
                        + "  @org.junit.jupiter.api.Test void t() { new Solo().run(); }\n"
                        + "}\n");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("tests Solo.run");
        assertTrue(r.endsWith("run  cd sub && mvn test -Dtest=SoloTest\n"), r);
    }

    @Test
    void modulesOfModulesAndProfileModulesClimbToTheOuterPom(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "back/pom.xml",
                "<project><modules><module>core</module></modules>\n"
                        + "  <profiles><profile><modules><module>extra</module></modules>"
                        + "</profile></profiles></project>");
        Fixtures.write(root, "back/mvnw", "");
        Fixtures.write(
                root,
                "back/core/pom.xml",
                "<project><modules><module>service</module></modules></project>");
        Fixtures.write(root, "back/core/service/pom.xml", "<project/>");
        Fixtures.write(root, "back/extra/pom.xml", "<project/>");
        Fixtures.write(
                root,
                "back/core/service/src/main/java/p/Svc.java",
                "package p; public class Svc { public void go() {} }");
        Fixtures.write(
                root,
                "back/core/service/src/test/java/p/SvcTest.java",
                "package p; class SvcTest {\n"
                        + "  @org.junit.jupiter.api.Test void t() { new Svc().go(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "back/extra/src/main/java/q/Extra.java",
                "package q; public class Extra { public void go() {} }");
        Fixtures.write(
                root,
                "back/extra/src/test/java/q/ExtraTest.java",
                "package q; class ExtraTest {\n"
                        + "  @org.junit.jupiter.api.Test void t() { new Extra().go(); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(
                g.answer("tests Svc.go")
                        .endsWith(
                                "run  cd back && ./mvnw -pl core/service -am test"
                                        + " -Dtest=SvcTest"
                                        + " -Dsurefire.failIfNoSpecifiedTests=false\n"),
                g.answer("tests Svc.go"));
        assertTrue(
                g.answer("tests Extra.go")
                        .endsWith(
                                "run  cd back && ./mvnw -pl extra -am test"
                                        + " -Dtest=ExtraTest"
                                        + " -Dsurefire.failIfNoSpecifiedTests=false\n"),
                g.answer("tests Extra.go"));
    }
}
