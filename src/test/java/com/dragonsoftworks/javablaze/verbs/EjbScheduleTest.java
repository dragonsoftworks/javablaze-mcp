package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class EjbScheduleTest {

    private static String entries(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Scanner.java",
                "package p;\n"
                        + "import jakarta.ejb.Schedule;\n"
                        + "class Scanner {\n"
                        + "  @Schedule(minute = \"*/2\", hour = \"*\")\n"
                        + "  void scan() {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
    }

    @Test
    void ejbScheduleIsScheduled(@TempDir Path root) throws Exception {
        String out = entries(root);
        assertTrue(out.contains("Schedule -> Scanner.scan"), out);
    }
}
