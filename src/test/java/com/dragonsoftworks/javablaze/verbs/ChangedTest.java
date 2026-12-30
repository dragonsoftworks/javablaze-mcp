package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** What a branch changed, seen from the code around it. */
class ChangedTest {

    private static final String SHOP =
            """
            package p;
            /** A shop. */
            public class Shop {
              /** Ships. */
              public int ship() {
                return 1;
              }
              public int idle() { return 2; }
            }
            """;

    @TempDir Path root;

    private void write(String file, String text) throws Exception {
        Fixtures.write(root, file, text);
    }

    private void git(String... args) throws Exception {
        List<String> command =
                new ArrayList<>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t"));
        command.addAll(List.of(args));
        Process git = new ProcessBuilder(command).directory(root.toFile()).start();
        git.getInputStream().readAllBytes();
        assertEquals(0, git.waitFor(), () -> String.join(" ", args));
    }

    private Grammar.AskReply ask(String question) throws Exception {
        return new Grammar(SourceIndex.build(root, 2)).askOnly(question).orElseThrow();
    }

    @BeforeEach
    void commit() throws Exception {
        write("src/main/java/p/Shop.java", SHOP);
        write(
                "src/main/java/p/Desk.java",
                "package p; class Desk { int serve(Shop s) { return s.ship(); } }");
        write(
                "src/test/java/p/DeskTest.java",
                "package p; class DeskTest {\n"
                        + "  @org.junit.jupiter.api.Test void serves() {"
                        + " new Desk().serve(new Shop()); }\n"
                        + "}\n");
        write("web/package.json", "{\"name\":\"w\"}");
        write("web/src/price.ts", "export function price() {\n  return 1;\n}\n");
        write(
                "web/src/total.ts",
                "import { price } from './price';\n"
                        + "export function total() {\n  return price();\n}\n");
        write(
                "web/src/total.spec.ts",
                "import { total } from './total';\nit('x', () => total());\n");
        git("init", "-q", "-b", "main");
        git("add", "-A");
        git("commit", "-qm", "one");
    }

    @Test
    void theUsersAndTestsOfAChangeInBothLanguages() throws Exception {
        write("src/main/java/p/Shop.java", SHOP.replace("return 1", "return 3"));
        write("web/src/price.ts", "export function price() {\n  return 2;\n}\n");
        write("notes.sql", "select 1;\n");
        String r = ask("changed").text();
        assertTrue(r.contains(" (main): 3 files, 2 declarations; 1 not read"), r);
        assertTrue(r.contains("affected, not changed (2)\n"), r);
        assertTrue(r.contains("Desk.java:1  Desk.serve(Shop)  [uses Shop.ship]"), r);
        assertTrue(r.contains("web/src/total.ts:3  total  [uses price]"), r);
        assertTrue(r.contains("tests to run (2)\n"), r);
        assertTrue(r.contains("DeskTest.java:2  serves  [through Desk.serve]"), r);
        assertTrue(r.contains("web/src/total.spec.ts:2  [through total]"), r);
    }

    @Test
    void aUserChangedWithItIsNoNews() throws Exception {
        write("src/main/java/p/Shop.java", SHOP.replace("return 1", "return 3"));
        write(
                "src/main/java/p/Desk.java",
                "package p; class Desk { int serve(Shop s) { return s.ship() + 1; } }");
        assertTrue(ask("changed").text().contains("affected, not changed (0)\n"));
    }

    @Test
    void aCommentIsNoChangeOfTheCode() throws Exception {
        write(
                "src/main/java/p/Shop.java",
                SHOP.replace("A shop.", "One shop.").replace("Ships.", "Ships it."));
        String r = ask("changed").text();
        assertTrue(r.contains("1 file, 0 declarations\n") && r.contains("tests to run (0)"), r);
    }

    @Test
    void linesTakenOutChangeTheMethodAroundThem() throws Exception {
        write("src/main/java/p/Shop.java", SHOP.replace("    return 1;\n", ""));
        assertTrue(ask("changed").text().contains("[uses Shop.ship]"));
    }

    @Test
    void aChangedHeadOfATypeGivesItsUsersNotItself() throws Exception {
        write("src/main/java/p/Shop.java", SHOP.replace("class Shop", "final class Shop"));
        String r = ask("changed").text();
        assertTrue(r.contains("[uses Shop]") && !r.contains("Shop.java"), r);
    }

    @Test
    void aChangedOrNewTestIsRunFirst() throws Exception {
        write("web/src/new.spec.ts", "it('y', () => {});\n");
        write(
                "src/test/java/p/DeskTest.java",
                "package p; class DeskTest {\n"
                        + "  @org.junit.jupiter.api.Test void waits() {}\n"
                        + "}\n");
        String r = ask("changed").text();
        assertTrue(r.contains("DeskTest.java:2  waits\n") && r.contains("new.spec.ts:1\n"), r);
    }

    @Test
    void aBranchIsComparedWithWhereItLeft() throws Exception {
        git("checkout", "-qb", "side");
        write("src/main/java/p/Shop.java", SHOP.replace("return 1", "return 3"));
        git("commit", "-qam", "two");
        assertTrue(ask("changed main").text().contains("[uses Shop.ship]"));
        assertTrue(ask("changed HEAD").text().contains("0 files"));
    }

    @Test
    void whatCannotBeComparedFails() throws Exception {
        assertTrue(ask("changed nope").failed());
        assertTrue(ask("changed --output=x").failed());
        assertFalse(Files.exists(root.resolve("x")));
    }
}
