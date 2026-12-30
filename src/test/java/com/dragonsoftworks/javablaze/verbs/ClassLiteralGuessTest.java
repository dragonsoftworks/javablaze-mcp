package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A library call handed one source class literal gives a value of that class. */
class ClassLiteralGuessTest {

    @Test
    void oneClassLiteralTypesReceiversAndVariablesForDeclaredMembers(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/BaseConfig.java",
                "package p; public class BaseConfig { public void validate() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Config.java",
                "package p; public class Config extends BaseConfig { public void check() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Other.java",
                "package p; public class Other { public void validate() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Job.java",
                "package p; public class Job { public void run() {} }");
        Fixtures.write(root, "src/main/java/p/Item.java", "package p; public class Item {}");
        Fixtures.write(
                root,
                "src/main/java/p/Noise.java",
                "package p; public class Noise { public void foo() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Use.java",
                """
                package p;
                import com.google.gson.Gson;
                import com.google.inject.Injector;
                import static org.assertj.core.api.InstanceOfAssertFactories.list;
                class Helper { Object make(Class<Config> c) { return null; } }
                class Use {
                  Gson gson;
                  Injector injector;
                  JsonCodec mapper;
                  ApplicationContext context;
                  UnknownLib lib;
                  Helper helper;
                  String s;
                  Object m;
                  Object q;
                  void c0() { gson.fromJson(s, Config.class).validate(); }
                  void c1() { injector.getInstance(Job.class).run(); }
                  void c2() { var c = mapper.convertValue(m, Config.class); c.validate(); }
                  void c3() { context.getBean(Job.class).run(); }
                  void c4() { lib.count(q, Item.class).foo(); }
                  void c5() { list(Config.class).validate(); }
                  void c6() { helper.make(Config.class).validate(); }
                  void c7() { gson.fromJson(s, Config.class).check(); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String base = FlatRows.of(g.answer("used_by BaseConfig.validate"));
        assertTrue(base.contains("Use.c0()"), base);
        assertTrue(base.contains("Use.c2()"), base);
        assertFalse(base.contains("Use.c5()"), base);
        assertFalse(base.contains("Use.c6()"), base);
        assertFalse(FlatRows.of(g.answer("used_by Other.validate")).contains("Use.c2()"));
        String job = FlatRows.of(g.answer("used_by Job.run"));
        assertTrue(job.contains("Use.c1()"), job);
        assertTrue(job.contains("Use.c3()"), job);
        String check = FlatRows.of(g.answer("used_by Config.check"));
        assertTrue(check.contains("Use.c7()"), check);
        assertFalse(
                FlatRows.of(g.answer("used_by Noise.foo")).contains("Use.c4()"),
                "no member declared by Item");
    }
}
