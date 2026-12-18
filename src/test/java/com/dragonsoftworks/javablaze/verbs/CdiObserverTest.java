package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class CdiObserverTest {

    private static String entries(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Feed.java",
                "package p;\n"
                        + "import jakarta.enterprise.event.Observes;\n"
                        + "import jakarta.enterprise.event.ObservesAsync;\n"
                        + "class Feed {\n"
                        + "  void onUpdate(@Observes Updated e) {}\n"
                        + "  void onLater(@ObservesAsync @Qual Updated e) {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
    }

    @Test
    void cdiObserverParameterIsListener(@TempDir Path root) throws Exception {
        String out = entries(root);
        assertTrue(out.contains("Observes -> Feed.onUpdate(Updated)"), out);
        assertTrue(out.contains("ObservesAsync -> Feed.onLater(Updated)"), out);
    }
}
