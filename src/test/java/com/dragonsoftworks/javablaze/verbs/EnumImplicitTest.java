package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class EnumImplicitTest {

    @Test
    void valuesAndValueOfOnAnEnumAreUsesOfTheEnum(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Kind.java", "package p; public enum Kind { A, B }");
        Fixtures.write(root, "p/Other.java", "package p; public class Other { void values() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a() { Kind[] k = Kind.values(); }\n"
                        + "  Kind b(String s) { return Kind.valueOf(s); }\n"
                        + "  void c(Other o) { o.values(); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String values = g.answer("used_by Kind.values");
        assertTrue(values.contains("Use.java:2"), values);
        assertFalse(FlatRows.of(values).contains("Use.java:4"), values);
        assertTrue(g.answer("used_by Kind.valueOf").contains("Use.java:3"));
        assertFalse(FlatRows.of(g.answer("used_by Other.values")).contains("Use.java:2"));
    }
}
