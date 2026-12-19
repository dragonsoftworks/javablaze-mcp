package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The bounded walk that decides whether a folder holds Java. */
class PrewarmWalkTest {

    @TempDir Path root;

    private void file(String rel) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, "x");
    }

    @Test
    void aJavaFileAnywhereWithinTheDepthCounts() throws Exception {
        file("a/b/c/Order.java");
        assertTrue(Prewarm.hasJava(root));
    }

    @Test
    void aFolderWithOnlyOtherFilesHasNoJava() throws Exception {
        file("a/readme.md");
        file("pom.xml");
        assertFalse(Prewarm.hasJava(root));
    }

    @Test
    void aHiddenFolderIsNotEntered() throws Exception {
        file(".git/hooks/Order.java");
        assertFalse(Prewarm.hasJava(root));
    }

    @Test
    void aJavaFileInADeepPackageTreeIsFound() throws Exception {
        file("service/src/main/java/org/acme/shop/orders/web/api/v2/Order.java");
        assertTrue(Prewarm.hasJava(root));
    }

    @Test
    void aJavaFileBelowTheDepthLimitIsNotFound() throws Exception {
        file("1/2/3/4/5/6/7/8/9/10/11/12/13/14/15/16/Order.java");
        assertFalse(Prewarm.hasJava(root));
    }

    @Test
    void aMissingFolderHasNoJava() {
        assertFalse(Prewarm.hasJava(root.resolve("absent")));
    }

    @Test
    void aRootWithMoreFilesThanTheVisitLimitStopsTheWalk() throws Exception {
        Path dir = Files.createDirectories(root.resolve("many"));
        for (int i = 0; i < 5001; i++) {
            Files.createFile(dir.resolve("f" + i + ".txt"));
        }
        file("zzz/Order.java");
        assertFalse(Prewarm.hasJava(root));
    }
}
