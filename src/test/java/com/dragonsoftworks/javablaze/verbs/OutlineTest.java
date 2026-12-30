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
        Fixtures.write(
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
        Fixtures.write(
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
        String a = FlatRows.of(g.answer("source A"));
        assertTrue(a.contains("p/A.java:4-13  A\n"), a);
        assertTrue(a.contains("p/A.java:5  name: String\n"), a);
        assertTrue(a.contains("p/A.java:7-8  f(): void\n"), a);
        assertTrue(a.contains("p/A.java:10-12  all: String"), a);
        String builder = FlatRows.of(g.answer("source A.ABuilder"));
        assertTrue(builder.contains("p/A.java:3  A.ABuilder\n"), builder);
        String row = FlatRows.of(g.answer("source Row"));
        assertTrue(row.contains("web/src/row.ts:1-6  Row\n"), row);
        assertTrue(row.contains("web/src/row.ts:2  n = 1\n"), row);
        assertTrue(row.contains("web/src/row.ts:3-5  method size(): number\n"), row);
        assertTrue(g.answer("source row.ts").contains(":7-8  function add"), row);
        assertFalse(g.answer("search A.f").contains(":7-8"));
    }
}
