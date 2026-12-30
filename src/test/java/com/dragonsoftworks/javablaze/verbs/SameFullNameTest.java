package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class SameFullNameTest {

    private static void fixture(Path root) throws Exception {
        repo(root, "one", "one");
        repo(root, "two", "two");
    }

    private static void repo(Path root, String module, String method) throws Exception {
        Fixtures.write(
                root,
                module + "/src/main/java/p/Repo.java",
                "package p; public class Repo { public void " + method + "() {} }");
        Fixtures.write(
                root,
                module + "/src/main/java/p/Service.java",
                "package p; class Service { Repo repo() { return new Repo(); }\n"
                        + "  void local() { repo()."
                        + method
                        + "(); } }");
        Fixtures.write(
                root,
                module + "/src/main/java/q/Service.java",
                "package q; import p.Repo;\n"
                        + "class Service { void other() { new Repo()."
                        + method
                        + "(); } }");
    }

    private static Grammar build(Path root) throws Exception {
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void importedCallResolvesToTheCopyInTheCallersModule(@TempDir Path root) throws Exception {
        fixture(root);
        Grammar g = build(root);
        String one = g.answer("used_by Repo.one");
        assertTrue(one.contains("one/src/main/java/q/Service.java"), one);
        assertFalse(one.contains("two/src/main/java/q/Service.java"), one);
        String two = g.answer("used_by Repo.two");
        assertTrue(two.contains("two/src/main/java/q/Service.java"), two);
        assertFalse(two.contains("one/src/main/java/q/Service.java"), two);
    }

    @Test
    void samePackageCallResolvesToTheCopyInTheCallersModule(@TempDir Path root) throws Exception {
        fixture(root);
        Grammar g = build(root);
        String one = g.answer("used_by Repo.one");
        assertTrue(one.contains("one/src/main/java/p/Service.java"), one);
        assertFalse(one.contains("two/src/main/java/p/Service.java"), one);
        String two = g.answer("used_by Repo.two");
        assertTrue(two.contains("two/src/main/java/p/Service.java"), two);
        assertFalse(two.contains("one/src/main/java/p/Service.java"), two);
    }

    @Test
    void testFileUsesTheMainCopyNextToItsTestRoot(@TempDir Path root) throws Exception {
        fixture(root);
        Fixtures.write(
                root,
                "one/src/test/java/q/CallerTest.java",
                "package q; import p.Repo;\n"
                        + "class CallerTest { void uses() { new Repo().one(); } }");
        Grammar g = build(root);
        String out = g.answer("used_by Repo.one");
        assertTrue(out.contains("one/src/test/java/q/CallerTest.java"), out);
    }

    @Test
    void twoCopiesEquallyNearFromAThirdModuleGiveNoRow(@TempDir Path root) throws Exception {
        fixture(root);
        Fixtures.write(
                root,
                "three/src/main/java/r/Third.java",
                "package r; import p.Repo;\n"
                        + "class Third { void imported(Repo r) { r.one(); r.two(); } }");
        Fixtures.write(
                root,
                "three/src/main/java/p/Third.java",
                "package p;\n"
                        + "class Third { void local() { new Repo().one(); new Repo().two(); } }");
        Grammar g = build(root);
        String one = g.answer("used_by Repo.one");
        assertFalse(one.contains("three/"), one);
        String two = g.answer("used_by Repo.two");
        assertFalse(two.contains("three/"), two);
    }
}
