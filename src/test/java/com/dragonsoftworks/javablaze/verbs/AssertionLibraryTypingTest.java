package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** JUnit and AssertJ calls carry the source type their arguments or lambdas give. */
class AssertionLibraryTypingTest {

    @Test
    void junitAndSoftAssertionsKeepTheTypeTheyAreHanded(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Bad.java",
                """
                package p;
                public class Bad extends RuntimeException {
                  public String code() { return ""; }
                }
                """);
        Fixtures.write(
                root,
                "src/main/java/p/Noise.java",
                "package p; public class Noise { public String code() { return \"\"; } }");
        Fixtures.write(
                root,
                "src/test/java/p/UseTest.java",
                """
                package p;
                import java.time.Duration;
                import org.assertj.core.api.SoftAssertions;
                import static org.junit.jupiter.api.Assertions.*;
                import static org.assertj.core.api.SoftAssertions.assertSoftly;
                class UseTest {
                  Bad fail() { return null; }
                  void aThrows() { var ex = assertThrows(Bad.class, () -> fail()); ex.code(); }
                  void bThrowsDirect() { assertThrows(Bad.class, () -> fail()).code(); }
                  void cThrowsExactly() { assertThrowsExactly(Bad.class, () -> fail()).code(); }
                  void dInstanceOf(Object o) { assertInstanceOf(Bad.class, o).code(); }
                  void eDoesNotThrow() { assertDoesNotThrow(() -> fail()).code(); }
                  void fDoesNotThrowVar() { var ex = assertDoesNotThrow(() -> fail()); ex.code(); }
                  void gAll() { assertAll(() -> assertThrows(Bad.class, () -> fail()).code()); }
                  void hTimeout() { assertTimeout(Duration.ofSeconds(1), () -> fail()).code(); }
                  void iSoftNew() {
                    SoftAssertions softly = new SoftAssertions();
                    softly.assertThat(fail()).satisfies(b -> b.code());
                    softly.assertAll();
                  }
                  void jSoftStatic() {
                    assertSoftly(s -> s.assertThat(fail()).satisfies(b -> b.code()));
                  }
                }
                """);
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Bad.code"));
        for (String caller :
                new String[] {
                    "aThrows", "bThrowsDirect", "cThrowsExactly", "dInstanceOf", "eDoesNotThrow",
                    "fDoesNotThrowVar", "gAll", "hTimeout", "iSoftNew", "jSoftStatic"
                }) {
            assertTrue(out.contains("UseTest." + caller + "("), caller + " in " + out);
        }
    }
}
