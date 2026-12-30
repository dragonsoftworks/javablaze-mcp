package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A for-each over a source type calls its {@code iterator()}. */
class ForEachIteratorTest {

    @Test
    void aForEachCallsTheIteratorOfTheTypeItGoesOver(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Item.java", "package p; public class Item {}");
        Fixtures.write(
                root,
                "p/Items.java",
                "package p; import java.util.Iterator;\n"
                        + "public class Items implements Iterator<Item> {\n"
                        + "  public boolean hasNext() { return false; }\n"
                        + "  public Item next() { return null; } }");
        Fixtures.write(
                root,
                "p/Repo.java",
                "package p; public class Repo implements Iterable<Item> {\n"
                        + "  public Items iterator() { return null; } }");
        Fixtures.write(root, "p/Sub.java", "package p; public class Sub extends Repo {}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; import java.util.List;\n"
                        + "@Entity class Use {\n"
                        + "  Repo repo() { return null; }\n"
                        + "  void field(Repo r) { for (Item i : r) {} }\n"
                        + "  void call() { for (var i : repo()) {} }\n"
                        + "  void inherited(Sub s) { for (Item i : s) {} }\n"
                        + "  void list(List<Repo> l, Repo[] a) {\n"
                        + "    for (Repo r : l) {} for (Repo r : a) {} }\n"
                        + "  void unknown() { for (Object o : Lib.all()) {} }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String users = g.answer("used_by Repo.iterator");
        for (String user : new String[] {"Use.field", "Use.call", "Use.inherited"}) {
            assertTrue(users.contains(user), users);
        }
        assertFalse(users.contains("Use.list") || users.contains("Use.unknown"), users);
        String calls = g.answer("calls Use.field");
        assertTrue(calls.contains("Repo.iterator"), calls);
        assertFalse(calls.contains("hasNext") || calls.contains("next()"), calls);
    }
}
