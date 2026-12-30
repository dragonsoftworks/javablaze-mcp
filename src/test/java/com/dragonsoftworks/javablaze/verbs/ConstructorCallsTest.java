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
}
