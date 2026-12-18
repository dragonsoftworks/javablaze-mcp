package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class AnnotationMemberTest {

    @Test
    void annotationMembersAreMethods(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/A.java", "package p; public @interface A { String req(); }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n  String a(A x) { return x.req(); }\n}");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("used_by A.req");
        assertTrue(r.contains("Use.java:2"), r);
        assertFalse(r.contains("Not found"), r);
    }
}
