package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** An undeclared name in a class with a library supertype is the library's, not a by-name guess. */
class LibrarySupertypeGuessTest {

    @Test
    void inheritedLibraryNamesAndBareCallsAreNotGuessed(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/g/Server.java",
                "package g; public class Server { public void launch() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Main.java",
                """
                package p;
                class Main extends ext.base.Command {
                  void f() { rocket.launch(); }
                  void g() { this.rocket.launch(); }
                  void h() { var r = rocket(); r.launch(); }
                  void i() { launch(); }
                }
                """);
        String out = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Server.launch"));
        assertFalse(out.contains("Main."), out);
    }
}
