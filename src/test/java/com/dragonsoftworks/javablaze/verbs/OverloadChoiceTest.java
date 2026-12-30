package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** The overload javac takes is the one that gets the call: phases, specificity and access. */
class OverloadChoiceTest {

    @Test
    void boxingComesAfterWideningAndVarargsLast(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/app/Log.java",
                """
                package app;
                class Log {
                    void add(long v) {}
                    void add(Object v) {}
                    void add(Object... v) {}
                    void put(Integer v) {}
                    void put(Number v) {}
                    void put(Object v) {}
                    void all(int[] v) {}
                    void all(Object v) {}
                    void row(String s, Object... v) {}
                    void row(String s, String v) {}
                }
                class Use {
                    void widens(Log l) { l.add(1); }
                    void boxes(Log l) { l.add(true); }
                    void spreads(Log l) { l.add("a", "b"); }
                    void own(Log l) { l.put(1); }
                    void number(Log l) { l.put(1.5); }
                    void object(Log l) { l.put('c'); }
                    void array(Log l, int[] v) { l.all(v); }
                    void other(Log l, String[] v) { l.all(v); }
                    void fixed(Log l) { l.row("a", "b"); }
                    void free(Log l) { l.row("a", 1); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(List.of("Use.widens(Log)"), users(g, "Log.add(long)"));
        assertEquals(List.of("Use.boxes(Log)"), users(g, "Log.add(Object)"));
        assertEquals(List.of("Use.spreads(Log)"), users(g, "Log.add(Object...)"));
        assertEquals(List.of("Use.own(Log)"), users(g, "Log.put(Integer)"));
        assertEquals(List.of("Use.number(Log)"), users(g, "Log.put(Number)"));
        assertEquals(List.of("Use.object(Log)"), users(g, "Log.put(Object)"));
        assertEquals(List.of("Use.array(Log,int[])"), users(g, "Log.all(int[])"));
        assertEquals(List.of("Use.other(Log,String[])"), users(g, "Log.all(Object)"));
        assertEquals(List.of("Use.fixed(Log)"), users(g, "Log.row(String,String)"));
        assertEquals(List.of("Use.free(Log)"), users(g, "Log.row(String,Object...)"));
    }

    @Test
    void theBoundOfATypeVariableTellsTheOverload(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/app/Store.java",
                """
                package app;
                interface Item {}
                class Book implements Item {}
                class Store<K extends Item> {
                    class Shelf { void put(K item) {} void put(String name) {} }
                    <T extends Item> void save(T item) {}
                    <T extends Comparable<T>> void save(T item) {}
                    void save(Object item) {}
                }
                class Use {
                    void item(Store<Book> s) { s.save(new Book()); }
                    void name(Store<Book> s) { s.save("a"); }
                    void object(Store<Book> s) { s.save(new Object()); }
                    void inner(Store<Book>.Shelf s) { s.put(new Book()); }
                    void text(Store<Book>.Shelf s) { s.put("a"); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(List.of("Use.object(Store)"), users(g, "Store.save(Object)"));
        assertEquals(List.of("Use.inner(Shelf)"), users(g, "Shelf.put(K)"));
        assertEquals(List.of("Use.text(Shelf)"), users(g, "Shelf.put(String)"));
    }

    @Test
    void anOverloadTheCallerCannotNameIsNoChoice(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/lib/Base.java",
                """
                package lib;
                public class Base {
                    public void run(Object o) {}
                    protected void run(CharSequence s) {}
                    void run(String s) {}
                    public void near() { run("a"); }
                }
                """);
        Fixtures.write(
                root,
                "src/main/java/app/Use.java",
                """
                package app;
                import lib.Base;
                class Use { void a(Base b) { b.run("a"); } }
                class Sub extends Base {
                    void b() { run("a"); }
                    class In { void c() { run("a"); } }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(List.of("Use.a(Base)"), users(g, "Base.run(Object)"));
        assertEquals(List.of("Sub.b()", "Sub.In.c()"), users(g, "Base.run(CharSequence)"));
        assertEquals(List.of("Base.near()"), users(g, "Base.run(String)"));
    }

    private static List<String> users(Grammar g, String target) {
        return FlatRows.of(g.answer("used_by " + target))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(l -> l.strip().replaceFirst("\\S+\\s+", ""))
                .toList();
    }
}
