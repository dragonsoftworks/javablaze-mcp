package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

/** When the held index counts as stale: content, listing and folders, never a bare touch. */
class FreshnessTest {

    @TempDir Path root;

    private SourceIndex index;

    private void write(String rel, String text) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @BeforeEach
    void build() throws Exception {
        write("src/Order.java", "class Order { void place() {} }");
        write("src/Invoice.java", "class Invoice {}");
        write("src/main/resources/application.properties", "a=1\n");
        index = SourceIndex.build(root, 1);
    }

    private static void later(Path p) throws IOException {
        Files.setLastModifiedTime(
                p, FileTime.fromMillis(Files.getLastModifiedTime(p).toMillis() + 5000));
    }

    @Test
    void anUntouchedTreeIsFresh() throws Exception {
        assertFalse(index.changed());
        assertFalse(index.changed());
    }

    @Test
    void aTouchWithTheSameContentIsNoChange() throws Exception {
        later(root.resolve("src/Order.java"));
        assertFalse(index.changed());
    }

    @Test
    void aContentChangeOfASourceOrAConfigIsAChange() throws Exception {
        write("src/Order.java", "class Order { void place() {} void pay() {} }");
        assertTrue(index.changed());
    }

    @Test
    void aConfigChangeIsAChange() throws Exception {
        write("src/main/resources/application.properties", "a=2\n");
        assertTrue(index.changed());
    }

    @Test
    void aChangeWithTheSameSizeAndANewTimeIsAChange() throws Exception {
        Path p = root.resolve("src/Invoice.java");
        write("src/Invoice.java", "class Invoicf {}");
        later(p);
        assertTrue(index.changed());
    }

    @Test
    void aChangeThatLeavesAVeryRecentTimeIsAChange() throws Exception {
        Path file = root.resolve("src/Invoice.java");
        Path folder = root.resolve("src");
        later(file);
        later(folder);
        FileTime fileTime = Files.getLastModifiedTime(file);
        FileTime folderTime = Files.getLastModifiedTime(folder);
        index = SourceIndex.build(root, 1);
        write("src/Invoice.java", "class Invoicf {}");
        Files.setLastModifiedTime(file, fileTime);
        assertTrue(index.changed());

        index = SourceIndex.build(root, 1);
        write("src/Customer.java", "class Customer {}");
        Files.setLastModifiedTime(folder, folderTime);
        assertTrue(index.changed());
    }

    @Test
    void anAddedFileIsAChange() throws Exception {
        write("src/Customer.java", "class Customer {}");
        assertTrue(index.changed());
    }

    @Test
    void aFileInANewFolderIsAChange() throws Exception {
        write("src/billing/Payment.java", "class Payment {}");
        assertTrue(index.changed());
    }

    @Test
    void aRemovedFileIsAChange() throws Exception {
        Files.delete(root.resolve("src/Invoice.java"));
        assertTrue(index.changed());
    }

    @Test
    void anAddedNonSourceFileIsNoChange() throws Exception {
        write("src/notes.txt", "noise");
        assertFalse(index.changed());
        assertFalse(index.changed());
    }

    @Test
    void aFolderTouchedWithTheSameListingIsNoChange() throws Exception {
        write("src/notes.txt", "noise");
        Files.delete(root.resolve("src/notes.txt"));
        later(root.resolve("src"));
        assertFalse(index.changed());
        assertFalse(index.changed());
    }

    @Test
    void theFirstSourceOfAFolderWithoutAnyIsAChange() throws Exception {
        write("docs/notes.txt", "noise");
        Files.createDirectories(root.resolve("src/empty"));
        assertFalse(index.changed());
        write("docs/Sample.java", "class Sample {}");
        assertTrue(index.changed());
        Files.delete(root.resolve("docs/Sample.java"));
        assertFalse(index.changed());
        write("src/empty/Late.java", "class Late {}");
        assertTrue(index.changed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"pom.xml", "web/tsconfig.json", "web/tsconfig.app.json", ".gitignore"})
    void anAddedOrEditedSettingIsAChange(String setting) throws Exception {
        write(setting, "{}");
        assertTrue(index.changed());
        index = SourceIndex.build(root, 1);
        assertFalse(index.changed());
        write(setting, "{ }");
        assertTrue(index.changed());
    }

    @ParameterizedTest
    @ValueSource(strings = {".gitignore", "mid/.gitignore"})
    void anIgnoreFileAboveTheRootIsHeld(String above) throws Exception {
        new ProcessBuilder("git", "init", "-q").directory(root.toFile()).start().waitFor();
        write("mid/app/Kept.java", "class Kept {}");
        write("mid/app/Gen.java", "class Gen {}");
        Path app = root.resolve("mid/app");
        index = SourceIndex.build(app, 1);
        assertFalse(index.changed());

        write(above, "Gen.java\n");
        assertTrue(index.changed());
        index = SourceIndex.update(app.toRealPath(), 1, index.snapshot());
        assertEquals(0, index.types("Gen").size());
        assertFalse(index.changed());

        write(above, "Kept.java\n");
        assertTrue(index.changed());
        index = SourceIndex.update(app.toRealPath(), 1, index.snapshot());
        assertEquals(1, index.types("Gen").size());
        assertEquals(0, index.types("Kept").size());

        Files.delete(root.resolve(above));
        assertTrue(index.changed());
        index = SourceIndex.update(app.toRealPath(), 1, index.snapshot());
        assertEquals(1, index.types("Kept").size());
        assertFalse(index.changed());
    }
}
