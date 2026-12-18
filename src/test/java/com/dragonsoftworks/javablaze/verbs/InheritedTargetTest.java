package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A Sub.NAME target resolves through the supertypes. */
class InheritedTargetTest {

    @Test
    void resolvesThroughSupertypes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                "package p; public abstract class Base<T> {\n"
                        + "  protected int subId;\n"
                        + "  protected T get() { return null; }\n"
                        + "}");
        Fixtures.write(root, "p/Mid.java", "package p; public class Mid<T> extends Base<T> {}");
        Fixtures.write(
                root,
                "p/Api.java",
                "package p; public interface Api { default void hello() {} }");
        Fixtures.write(
                root,
                "p/Sub.java",
                "package p; public class Sub extends Mid<String> implements Api {}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Sub s;\n"
                        + "  void a() { s.get(); }\n"
                        + "  void b() { s.hello(); }\n"
                        + "  int c() { return s.subId; }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String get = g.answer("used_by Sub.get");
        assertTrue(get.contains("Use.java:3"), get);
        String calls = g.answer("calls Sub.get");
        assertTrue(calls.contains("Base.java"), calls);
        String hello = g.answer("used_by Sub.hello");
        assertTrue(hello.contains("Use.java:4"), hello);
        String f = g.answer("used_by Sub.subId");
        assertTrue(f.contains("Use.java:5"), f);
        String none = g.answer("used_by Sub.nope");
        assertTrue(none.contains("Not found"), none);
    }

    @Test
    void siblingReceiversAreNotCallers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "p/Base.java", "package p; public class Base { public void m() {} }");
        Fixtures.write(root, "p/Sub1.java", "package p; public class Sub1 extends Base {}");
        Fixtures.write(root, "p/Sub2.java", "package p; public class Sub2 extends Base {}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Sub1 a; Sub2 b; Base c;\n"
                        + "  void f1() { a.m(); }\n"
                        + "  void f2() { b.m(); }\n"
                        + "  void f3() { c.m(); }\n"
                        + "  void f4(Object o) { o.m(); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = g.answer("used_by Sub1.m");
        assertTrue(out.contains("Use.java:3"), out);
        assertTrue(!out.contains("Use.java:4"), out);
        assertTrue(!out.contains("Use.java:5"), out);
    }
}
