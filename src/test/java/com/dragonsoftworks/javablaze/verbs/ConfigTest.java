package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ConfigTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Props.java",
                "package p; @lombok.Data @ConfigurationProperties(prefix = \"halo\") public class Props {"
                        + " private String workDir; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use { Props props; String r() { return props.getWorkDir(); } }");
        Fixtures.write(
                root,
                "p/Plain.java",
                "package p; class Plain { @Value(\"${halo.cache:x}\") String c; String getC() { return c; } }");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "spring:\n  url: file:///${halo.work-dir}/db\nhalo:\n  work-dir: ${user.home}/.halo\n");
        Fixtures.write(
                root, "src/main/resources/application-dev.properties", "halo.work-dir=/tmp/dev\n");
        Fixtures.write(root, "src/test/resources/application.yaml", "halo:\n  work-dir: test\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aGetterListsItsUsers(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Props.getWorkDir");
        assertTrue(out.contains("p/Use.java:1  Use.r()"), out);
    }

    @Test
    void searchListsTheFieldAndTheFileLinesOfAKey(@TempDir Path root) throws Exception {
        String out = project(root).answer("search halo.work-dir");
        assertTrue(out.startsWith("config ("), out);
        assertTrue(out.contains("Props.workDir"), out);
        assertTrue(out.contains("src/main/resources/application-dev.properties:1  halo.work-dir"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:2"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:4"), out);
        assertTrue(!out.contains("src/test"), out);
    }

    @Test
    void aConfigKeyListsItsAccessorsUsersAndFileLines(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("used_by halo.work-dir");
        assertTrue(out.contains("p/Use.java:1  Use.r()"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:4"), out);
        assertTrue(ask.answer("used_by halo.workDir").contains("p/Use.java:1  Use.r()"));
        assertTrue(
                ask.answer("search halo.cache").contains("Plain.c"), "value key binds the field");
        assertTrue(ask.answer("used_by no.such.key").startsWith("Not found"));
    }

    @Test
    void aMavenFilteredYamlLineKeepsTheOtherKeys(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Plain.java",
                "package p; class Plain { @Value(\"${app.name}\") String n; String getN() { return n; } }");
        Fixtures.write(
                root,
                "src/main/resources/application.yml",
                "version: @project.version@\napp:\n  name: demo\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by app.name");
        assertTrue(out.contains("src/main/resources/application.yml:3"), out);
    }
}
