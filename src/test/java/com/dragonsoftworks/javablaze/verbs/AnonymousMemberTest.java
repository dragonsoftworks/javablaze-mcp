package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class AnonymousMemberTest {

    @Test
    void anonymousMembersAnswerUnderTheEnclosingType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Tr.java", "package p; public interface Tr { void go(); }");
        Fixtures.write(
                root,
                "p/Owner.java",
                "package p; public class Owner {\n"
                        + "  Tr t = new Tr() {\n"
                        + "    public void go() { helper(); }\n"
                        + "    void helper() {}\n"
                        + "  };\n"
                        + "}");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("used_by Owner.helper");
        assertFalse(r.contains("Not found"), r);
        assertTrue(r.contains("Owner.java:3"), r);
    }
}
