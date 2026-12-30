package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The outline {@code source} gives for a type or a file. */
class OutlineTest {

    @Test
    void aLongerDeclarationReadsItsFirstAndLastLine(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root,
                "p/A.java",
                """
                package p;

                @lombok.Builder
                class A {
                    private String name;

                    void f() {
                    }

                    String[] all = {
                        "a"
                    };
                }
                """);
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.writeLong(
                root,
                "web/src/row.ts",
                """
                export class Row {
                    n = 1;
                    size(): number {
                        return 1;
                    }
                }
                export function add(
                    n: number): number { return n + 1; }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String a = FlatRows.of(g.answer("source p/A.java"));
        assertTrue(a.contains("p/A.java:4-13  A\n"), a);
        assertTrue(a.contains("p/A.java:5  name: String\n"), a);
        assertTrue(a.contains("p/A.java:7-8  f(): void\n"), a);
        assertTrue(a.contains("p/A.java:10-12  all: String"), a);
        String builder = FlatRows.of(g.answer("source A.ABuilder"));
        assertTrue(builder.contains("p/A.java:3  A.ABuilder\n"), builder);
        String row = FlatRows.of(g.answer("source web/src/row.ts"));
        assertTrue(row.contains("web/src/row.ts:1-6  Row\n"), row);
        assertTrue(row.contains("web/src/row.ts:2  n = 1\n"), row);
        assertTrue(row.contains("web/src/row.ts:3-5  method size(): number\n"), row);
        assertTrue(g.answer("source row.ts").contains(":7-8  function add"), row);
        assertFalse(g.answer("search A.f").contains(":7-8"));
    }

    @Test
    void nestedTypesAreOneRowAndLocalAndAnonymousOnesNone(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root,
                "p/A.java",
                """
                package p;

                class A {
                    record Row(String a, int b, int c) {}

                    static {
                        class Early {}
                    }

                    void f() {
                        class Local {}
                        new Object() {
                            int hidden;
                        };
                    }

                    enum Kind {
                        ONE {},
                        TWO;

                        class Deep {}
                    }

                    Runnable r = () -> {
                        class InLambda {}
                    };

                    @interface Mark {}

                    interface Port {
                        void open();
                    }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String a = FlatRows.of(g.answer("source p/A.java"));
        assertTrue(a.contains("p/A.java:4  record Row (3 members)\n"), a);
        assertTrue(a.contains("p/A.java:17-22  enum Kind (4 members)\n"), a);
        assertTrue(a.contains("p/A.java:28  @interface Mark\n"), a);
        assertTrue(a.contains("p/A.java:30-32  interface Port (1 member)\n"), a);
        assertFalse(a.contains("Early") || a.contains("Local") || a.contains("InLambda"), a);
        assertFalse(a.contains("anon") || a.contains("Deep") || a.contains("open"), a);
    }

    @Test
    void recordAccessorsNobodyWroteAreLeftOut(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root,
                "p/R.java",
                "package p;\nrecord R(int a, int b) {\n  public int b() { return b; }\n}\n");
        String r = new Grammar(SourceIndex.build(root, 1)).answer("source p/R.java");
        assertFalse(r.contains("a(): int"), r);
        assertTrue(r.contains("b(): int"), r);
    }

    @Test
    void docSentencesReadEntitiesAsCharacters(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root,
                "p/D.java",
                "package p;\nclass D {\n  /** A &lt;T&gt; &quot;x&quot; &#64;y &amp;lt; z. */\n"
                        + "  void f() {}\n}\n");
        String d = new Grammar(SourceIndex.build(root, 1)).answer("source p/D.java");
        assertTrue(d.contains("A <T> \"x\" @y &lt; z."), d);
    }
}
