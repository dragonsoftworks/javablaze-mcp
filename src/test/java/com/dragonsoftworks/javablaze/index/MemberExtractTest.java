package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

/** Members and the written names that may be members: kept per file, nothing resolved. */
class MemberExtractTest {

    @TempDir Path root;

    private SourceIndex build() throws Exception {
        Files.createDirectories(root.resolve("src/test"));
        Files.writeString(
                root.resolve("src/Mode.java"),
                "package p; enum Mode { FAST, SLOW; int[] arr; String label; }");
        Files.writeString(
                root.resolve("src/Rec.java"), "package p; record Rec(int hour, String[] tags) {}");
        Files.writeString(
                root.resolve("src/Use.java"),
                "package p; class Use { Object a(Mode m) { int x = 1; return Mode.FAST == m ?"
                        + " m.label : x; } }");
        Files.writeString(
                root.resolve("src/test/UseTest.java"),
                "package p; class UseTest { Object b() { return Mode.SLOW; } }");
        return SourceIndex.build(root, 1);
    }

    @Test
    void membersCoverConstantsFieldsAndRecordComponents() throws Exception {
        SourceIndex index = build();
        FType mode = index.types("Mode").get(0);
        assertEquals(null, mode.member("FAST").type());
        assertEquals("String", mode.member("label").type());
        assertNotNull(mode.member("arr"));
        FMember hour = index.types("Rec").get(0).member("hour");
        assertEquals("int", hour.type());
        assertEquals(1, hour.line());
    }

    @Test
    void writtenNamesAreKeptByNameAndLocalsAreNot() throws Exception {
        SourceIndex index = build();
        assertEquals(1, index.memberUses("FAST").size());
        assertEquals(1, index.memberUses("label").size());
        assertTrue(index.memberUses("x").isEmpty());
        assertEquals(1, index.testMemberUses("SLOW").size());
        assertTrue(index.memberUses("SLOW").isEmpty());
    }
}
