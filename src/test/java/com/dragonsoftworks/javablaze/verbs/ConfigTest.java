package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class ConfigTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(
                root,
                "p/Props.java",
                "package p; @lombok.Data @ConfigurationProperties(prefix = \"halo\") public class Props {"
                        + " private String workDir; }");
        write(
                root,
                "p/Use.java",
                "package p; class Use { Props props; String r() { return props.getWorkDir(); } }");
        write(
                root,
                "p/Plain.java",
                "package p; class Plain { @Value(\"${halo.cache:x}\") String c; String getC() { return c; } }");
        write(
                root,
                "src/main/resources/application.yaml",
                "spring:\n  url: file:///${halo.work-dir}/db\nhalo:\n  work-dir: ${user.home}/.halo\n");
        write(root, "src/main/resources/application-dev.properties", "halo.work-dir=/tmp/dev\n");
        write(root, "src/test/resources/application.yaml", "halo:\n  work-dir: test\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void getterOfABoundFieldShowsItsKeyAndFileLines(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers Props.getWorkDir");
        assertTrue(out.contains("config key: halo.work-dir (field Props.workDir"), out);
        assertTrue(
                out.contains("set in:\n    src/main/resources/application-dev.properties:1"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:4"), out);
        assertTrue(
                out.contains("used as ${...} in:\n    src/main/resources/application.yaml:2"), out);
        assertTrue(out.contains("p/Use.java:1 calls Use.r"), out);
        assertTrue(!out.contains("src/test"), out);
    }

    @Test
    void aConfigKeyListsItsFieldGettersCallersAndFileLines(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        for (String verb : new String[] {"callers", "callers", "node"}) {
            String out = ask.answer(verb + " halo.work-dir");
            assertTrue(out.contains("(config key)") || verb.equals("node"), out);
            assertTrue(out.contains("Props.workDir"), out);
            assertTrue(out.contains("src/main/resources/application.yaml:4"), out);
        }
        String out = ask.answer("callers halo.workDir");
        assertTrue(out.contains("p/Use.java:1 calls Use.r"), out);
        assertTrue(
                ask.answer("callers halo.cache").contains("Plain.c"), "value key binds the field");
        assertTrue(ask.answer("callers no.such.key").startsWith("Not found"));
    }
}
