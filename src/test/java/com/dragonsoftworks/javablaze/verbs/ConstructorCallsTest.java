package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ConstructorCallsTest {

    @Test
    void superThisQualifiedAndFieldCallsFindTheirConstructor(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                "package p; public class Base { public Base(String a) {}\n"
                        + "  public Base() { this(\"x\"); } }");
        Fixtures.write(
                root,
                "p/Child.java",
                "package p; public class Child extends Base { Child(String a) { super(a); } }");
        Fixtures.write(
                root,
                "p/Sibling.java",
                "package p; public class Sibling extends Base { Sibling(String a) { super(a); } }");
        Fixtures.write(
                root,
                "p/Outer.java",
                "package p; public class Outer { public record Id(String a, String b) {\n"
                        + "  public Id(String a) { this(a, a); } } }");
        Fixtures.write(
                root,
                "q/Holder.java",
                "package q; import p.Outer; class Holder {\n"
                        + "  Object one = new Outer.Id(\"a\");\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String base = g.answer("used_by Base(String)");
        assertTrue(base.contains("Base.<init>()"), base);
        assertTrue(base.contains("Child.<init>"), base);
        assertTrue(base.contains("Sibling.<init>"), base);
        String child = g.answer("used_by Child(String)");
        assertFalse(child.contains("Sibling.<init>"), child);
        String one = g.answer("used_by Outer.Id(String)");
        assertTrue(one.contains("Holder.java:2"), one);
        assertFalse(g.answer("used_by Outer.Id(String,String)").contains("Holder"), one);
    }

    @Test
    void overloadsArePickedByTheArgumentTypes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Fail.java",
                "package p; public class Fail {\n"
                    + "  Fail(String a, java.time.Duration d) {}\n"
                    + "  Fail(String a, Throwable t) {}\n"
                    + "  void report(String a) {}\n"
                    + "  void report(Fail a) { report(\"a\" + 1); }\n"
                    + "  Object make() { try { return null; } catch (IllegalStateException e) {\n"
                    + "    return new Fail(\"x\", e); } }\n"
                    + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Fail(String,Throwable)").contains("Fail.make"));
        assertFalse(g.answer("used_by Fail(String,Duration)").contains("Fail.make"));
        assertTrue(g.answer("used_by Fail.report(String)").contains("Fail.report(Fail)"));
        assertFalse(
                FlatRows.of(g.answer("used_by Fail.report(Fail)"))
                        .contains("Fail.java:5  Fail.report"));
    }

    @Test
    void aReferenceTakesTheOverloadItIsHandedAndVarargsAreWritten(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Job.java",
                "package p; import java.util.List; public class Job {\n"
                        + "  Job(String... names) {}\n"
                        + "  void run(List<Job> sites) { sites.forEach(this::remind); }\n"
                        + "  void remind() {}\n"
                        + "  void remind(Job site) {}\n"
                        + "  static Job make() { return new Job(\"a\", \"b\"); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Job.remind(Job)").contains("Job.run"));
        assertFalse(g.answer("used_by Job.remind()").contains("Job.run"));
        assertTrue(g.answer("used_by Job(String[])").contains("Job.make"));
    }

    @Test
    void implicitCallsReachTheConstructor(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                "package p; class Base {\n  Base() {}\n  Base(int n) { this(); } }\n"
                        + "class Bare extends Base {}\n"
                        + "class Written extends Base { Written() {} }\n"
                        + "class Super extends Base { Super() { super(1); } }\n"
                        + "class Own extends Base { Own() { this(1); } Own(int n) { super(n); } }\n"
                        + "@lombok.AllArgsConstructor class Made extends Base { int id; }\n"
                        + "class Anon { Base make() { return new Base() {}; }\n"
                        + "  Object other() { return new Runnable() { public void run() {} }; } }");
        Fixtures.write(
                root,
                "p/Op.java",
                "package p; enum Op {\n"
                        + "  ADD(\"+\") { int go() { return 1; } },\n"
                        + "  SUB(\"-\");\n"
                        + "  Op(String s) {}\n"
                        + "  int go() { return 0; } }");
        Fixtures.write(root, "p/Lone.java", "package p; class Lone { Lone() {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String base = FlatRows.of(g.answer("used_by Base()"));
        for (String caller :
                new String[] {
                    "Base.java:4  Bare.<init>()",
                    "Base.java:5  Written.<init>()",
                    "Base.java:8  Made.<init>(int)",
                    "Base.java:9  Anon.make()",
                    "Base.java:3  Base.<init>(int)"
                }) {
            assertTrue(base.contains(caller), caller + "\n" + base);
        }
        assertFalse(base.contains("Super.") || base.contains("Own."), base);
        assertFalse(base.contains("Base.java:4  Bare\n"), base);
        // nothing names the type there: the class row alone tells that it extends Base
        String users = FlatRows.of(g.answer("used_by Base"));
        assertTrue(users.contains("Base.java:4  Bare"), users);
        assertFalse(users.contains("Bare.<init>") || users.contains("Written.<init>"), users);
        String op = FlatRows.of(g.answer("used_by Op(String)"));
        assertTrue(op.contains("Op.java:2  Op x2  [also :3]"), op);
        String unused = FlatRows.of(g.answer("unused"));
        assertTrue(unused.contains("Lone"), unused);
        assertFalse(unused.contains("Base.<init>") || unused.contains("Op.<init>"), unused);
    }

    @Test
    void aConstructorOnlyASubclassCallsIsUsed(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Jobs.java",
                "package p; class Task { Task() {} Task(int n) {} }\n"
                        + "class Mail extends Task {}\n"
                        + "class Start { public static void main(String[] a) { new Mail(); } }");
        String unused = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("unused"));
        assertTrue(unused.contains("Task.<init>(int)"), unused);
        assertFalse(unused.contains("Task.<init>()"), unused);
    }

    @Test
    void tryWithResourcesClosesItsResource(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Res.java",
                "package p; public class Res implements AutoCloseable {\n"
                        + "  public void close() {}\n"
                        + "  void use() {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void f() {\n"
                        + "    try (var res = new Res()) {\n"
                        + "      res.use();\n"
                        + "    }\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = FlatRows.of(g.answer("used_by Res.close"));
        assertTrue(used.contains("Use.java:3  Use.f"), used);
        String calls = g.answer("calls Use.f");
        assertTrue(calls.contains("Res.close()"), calls);
    }

    @Test
    void aReferenceWithNoExpectedTypeMayBeEveryOverload(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Use.java",
                """
                package p;
                class Base { Base() {} }
                class One extends Base { One(String a) {} }
                class Two { Two(Long a) {} Two(String a) {} }
                class Use {
                  void one(Unknown u) { u.bar(One::new); }
                  void two(Unknown u) { u.bar(Two::new); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String one = FlatRows.of(g.answer("used_by One.<init>"));
        assertTrue(one.contains("Use.one"), one);
        String two = FlatRows.of(g.answer("used_by Two.<init>"));
        assertTrue(two.contains("Use.two"), two);
        String calls = g.answer("calls Use.two");
        assertTrue(calls.contains("Two.<init>(Long) or another overload"), calls);
        String sole = g.answer("calls Use.one");
        assertFalse(sole.contains("another overload"), sole);
    }
}
