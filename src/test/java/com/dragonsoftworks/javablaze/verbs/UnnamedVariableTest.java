package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class UnnamedVariableTest {

    @Test
    void aClassUsingUnderscoreVariablesIsStillIndexed(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Svc.java",
                "package p; public class Svc {\n"
                    + "  void run() { java.util.function.Function<String, String> f = _ -> \"x\";"
                    + " }\n"
                    + "  void other() {}\n"
                    + "}");
        Fixtures.write(
                root, "p/Use.java", "package p; class Use { void go(Svc s) { s.other(); } }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Svc.other");
        assertTrue(out.contains("Use.java:1"), out);
    }
}
