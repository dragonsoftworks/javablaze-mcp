package com.dragonsoftworks.javablaze.index.web.ts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.dragonsoftworks.javablaze.index.web.Resolve;
import com.dragonsoftworks.javablaze.index.web.Syntax;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** What a project takes over from the one before it. */
class ParsesTest {

    @TempDir Path root;

    private final Syntax syntax = Syntax.standard();
    private final Parses parses = new Parses();

    private Project project(String... files) {
        List<String> all = List.of(files);
        return new Project(syntax, parses, new Resolve(syntax, root, all), root, all, List.of());
    }

    private void write(String file, String text) throws IOException {
        Files.writeString(root.resolve(file), text);
    }

    @Test
    void onlyAChangedFileIsParsedAgain() throws IOException {
        write("a.ts", "export const a = 1;");
        write("b.ts", "export const b = 1;");
        Project first = project("a.ts", "b.ts");
        Source a = first.source("a.ts");
        Source b = first.source("b.ts");

        write("b.ts", "export const c = 1;");
        Project next = project("a.ts", "b.ts");

        assertSame(a, next.source("a.ts"));
        assertNotSame(b, next.source("b.ts"));
        assertEquals(1, next.source("b.ts").declared.get("c").size());
    }

    @Test
    void aFileThatIsGoneIsNotHeld() throws IOException {
        write("a.ts", "export const a = 1;");
        project("a.ts").source("a.ts");

        assertNull(project().source("a.ts"));
    }
}
