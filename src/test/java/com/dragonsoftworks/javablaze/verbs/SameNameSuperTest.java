package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class SameNameSuperTest {

    @Test
    void sameNamedSuperInAnotherPackageIsNotTheOneExtended(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "a/Base.java",
                "package a; import org.springframework.context.ApplicationListener;\n"
                        + "public interface Base extends ApplicationListener<Object> {}");
        Fixtures.write(root, "b/Base.java", "package b; public interface Base {}");
        Fixtures.write(root, "b/Plain.java", "package b; class Plain implements Base {}");
        Fixtures.write(
                root,
                "c/Heard.java",
                "package c; import a.Base; class Heard implements Base {}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("Heard"), out);
        assertFalse(out.contains("Plain"), out);
    }
}
