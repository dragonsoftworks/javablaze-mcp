package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Which test classes run the set-up methods and nested classes of JUnit 4, 5 and TestNG. */
class JUnitSetUpTest {

    private static final String SHIP = "package p; public class Ship { public void ship() {} }";

    private static String ask(Path root, String test) throws Exception {
        Fixtures.write(root, "pom.xml", "<project/>");
        Fixtures.write(root, "src/main/java/p/Ship.java", SHIP);
        Fixtures.write(root, "src/test/java/p/BaseTest.java", test);
        return new Grammar(SourceIndex.build(root, 1)).answer("tests Ship.ship");
    }

    @Test
    void theSetUpOfJUnit4AndTestNgRunsBeforeEveryTest(@TempDir Path root) throws Exception {
        for (String setUp :
                new String[] {
                    "org.junit.Before",
                    "org.junit.AfterClass",
                    "org.testng.annotations.BeforeMethod"
                }) {
            String r =
                    ask(
                            root,
                            "package p; import "
                                    + setUp
                                    + "; import org.junit.Test;\npublic class BaseTest {\n  @"
                                    + setUp.substring(setUp.lastIndexOf('.') + 1)
                                    + " public void up() { new Ship().ship(); }\n"
                                    + "  @Test public void t() {}\n}\n");
            assertTrue(r.contains("BaseTest.java:4  t  [through up]"), setUp + "\n" + r);
        }
    }

    @Test
    void aNestedClassOfAnAbstractBaseRunsInTheConcreteClass(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/test/java/p/ShipTest.java",
                "package p; class ShipTest extends BaseTest {}\n");
        String r =
                ask(
                        root,
                        "package p; import org.junit.jupiter.api.*;\n"
                                + "abstract class BaseTest {\n  @Nested class Sending {\n"
                                + "    @Test void t() { new Ship().ship(); }\n  }\n}\n");
        assertTrue(r.contains("tests (1)"), r);
        assertTrue(r.contains("run  mvn test -Dtest=ShipTest\n"), r);
    }
}
