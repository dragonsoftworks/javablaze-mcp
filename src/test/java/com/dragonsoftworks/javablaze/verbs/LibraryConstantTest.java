package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** A constant of a library class as an argument tells the overload by its type. */
class LibraryConstantTest {

    /** The subjects of an answer's rows, without their places. */
    private static List<String> rows(Grammar g, String question) {
        return FlatRows.of(g.answer(question))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(l -> l.strip().replaceFirst("\\S+\\s+", ""))
                .toList();
    }

    private static Grammar project(Path root, String text) throws Exception {
        Fixtures.write(root, "src/main/java/app/All.java", text);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aConstantOfTheJdkHasItsDeclaredType(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import java.math.BigDecimal;
                        import java.nio.charset.*;
                        import java.util.concurrent.TimeUnit;
                        class Job {
                          void in(long n, TimeUnit u) {}
                          void in(long n, String cron) {}
                          void read(byte[] b, Charset c) {}
                          void read(byte[] b, String c) {}
                          void of(BigDecimal b) {}
                          void of(String b) {}
                          void size(int b) {}
                          void size(String b) {}
                          void a() { in(5, TimeUnit.SECONDS); }
                          void b() { read(null, StandardCharsets.UTF_8); }
                          void c() { of(BigDecimal.ZERO); }
                          void d() { size(Integer.MAX_VALUE); }
                          void e() { size(java.io.File.separator); }
                        }
                        class Fast extends Thread {
                          void f(Job j) { j.size(MAX_PRIORITY); }
                        }
                        """);
        assertEquals(List.of("Job.a()"), rows(g, "used_by Job.in(long,TimeUnit)"));
        assertEquals(List.of(), rows(g, "used_by Job.in(long,String)"));
        assertEquals(List.of("Job.b()"), rows(g, "used_by Job.read(byte[],Charset)"));
        assertEquals(List.of("Job.c()"), rows(g, "used_by Job.of(BigDecimal)"));
        assertEquals(List.of(), rows(g, "used_by Job.of(String)"));
        assertEquals(List.of("Job.d()", "Fast.f(Job)"), rows(g, "used_by Job.size(int)"));
        assertEquals(List.of("Job.e()"), rows(g, "used_by Job.size(String)"));
    }

    private static final String ERRORS =
            """
            package app;
            import org.springframework.http.HttpStatus;
            import org.springframework.http.ProblemDetail;
            enum ErrorCode { STALE }
            class ApiException extends RuntimeException {
              ApiException(ErrorCode code, String message) { super(message); }
              ApiException(HttpStatus status, String message) { super(message); }
            }
            class Log {
              static void add(Object any) {}
              static void add(HttpStatus status) {}
              static void add(ErrorCode code) {}
            }
            class Use {
              void a() { throw new ApiException(HttpStatus.NOT_FOUND, "no order"); }
              void b() { Log.add(HttpStatus.NOT_FOUND); }
            }
            """;

    @Test
    void aConstantOfAnUnknownLibraryIsNoTypeOfTheProject(@TempDir Path root) throws Exception {
        Grammar g = project(root, ERRORS);
        assertEquals(List.of("Use.a()"), rows(g, "used_by ApiException(HttpStatus,String)"));
        assertEquals(List.of(), rows(g, "used_by ApiException(ErrorCode,String)"));
        assertEquals(List.of("ApiException.<init>(HttpStatus,String)"), rows(g, "calls Use.a"));
    }

    @Test
    void aCallOfAnOpenOverloadIsKeptAndSaysSo(@TempDir Path root) throws Exception {
        Grammar g = project(root, ERRORS);
        List<String> open = List.of("Use.b()  [or another overload]");
        assertEquals(open, rows(g, "used_by Log.add(HttpStatus)"));
        assertEquals(open, rows(g, "used_by Log.add(Object)"));
        assertEquals(List.of(), rows(g, "used_by Log.add(ErrorCode)"));
        assertEquals(List.of("Log.add(Object) or another overload"), rows(g, "calls Use.b"));
    }

    @Test
    void aStaticImportIsReadBeforeATypeOfThatName(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import static java.math.BigDecimal.*;
                        import static java.util.Map.Entry;
                        import static java.util.concurrent.TimeUnit.SECONDS;
                        import static org.springframework.http.HttpStatus.CONFLICT;
                        import org.springframework.http.HttpStatus;
                        enum ErrorCode { STALE }
                        class Err {
                          Err(ErrorCode code) {}
                          Err(HttpStatus status) {}
                          Err(java.util.concurrent.TimeUnit unit) {}
                          Err(java.math.BigDecimal sum) {}
                          Err(java.util.Comparator<?> order) {}
                        }
                        class SECONDS {}
                        class Use {
                          static final ErrorCode Usual = ErrorCode.STALE;
                          Object a() { return new Err(SECONDS); }
                          Object b() { return new Err(TEN); }
                          Object c() { return new Err(Usual); }
                          Object d() { return new Err(Entry.comparingByKey()); }
                          Object e() { return new Err(CONFLICT); }
                        }
                        """);
        assertEquals(List.of("Err.<init>(TimeUnit)"), rows(g, "calls Use.a"));
        assertEquals(List.of("Err.<init>(BigDecimal)"), rows(g, "calls Use.b"));
        assertEquals(List.of("Err.<init>(ErrorCode)"), rows(g, "calls Use.c"));
        assertEquals(List.of("Err.<init>(Comparator)"), rows(g, "calls Use.d"));
        assertEquals(List.of("Use.e()  [or another overload]"), rows(g, "used_by Err(HttpStatus)"));
        assertEquals(List.of("Use.c()"), rows(g, "used_by Err(ErrorCode)"));
    }

    @Test
    void aStaticallyImportedTypeIsStillAType(@TempDir Path root) throws Exception {
        project(
                root,
                """
                package app;
                import static lib.Outer.Inner;
                class Use { void a() { Inner.make(); } }
                """);
        Fixtures.write(
                root,
                "src/main/java/lib/Outer.java",
                "package lib; public class Outer { public static class Inner {"
                        + " public static void make() {} } }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(List.of("Use.a()"), rows(g, "used_by Inner"));
    }

    @Test
    void aStaticallyImportedConstantOfAnUnknownLibraryIsNoType(@TempDir Path root)
            throws Exception {
        String single = "import static org.springframework.http.HttpStatus.CONFLICT;";
        String error =
                """
                package app;
                import org.springframework.http.HttpStatus;
                import static org.springframework.http.HttpStatus.CONFLICT;
                enum ErrorCode { STALE }
                class ApiException extends RuntimeException {
                  ApiException(ErrorCode code, String message) { super(message); }
                  ApiException(HttpStatus status, String message) { super(message); }
                }
                class Use { void b() { throw new ApiException(CONFLICT, "stale"); } }
                """;
        Grammar g = project(root, error);
        assertEquals(List.of("ApiException.<init>(HttpStatus,String)"), rows(g, "calls Use.b"));
        assertEquals(List.of(), rows(g, "used_by ApiException(ErrorCode,String)"));
        // on demand, the constant may as well come from elsewhere
        g = project(root, error.replace(single, single.replace("CONFLICT", "*")));
        List<String> open = List.of("Use.b()  [or another overload]");
        assertEquals(open, rows(g, "used_by ApiException(HttpStatus,String)"));
        assertEquals(open, rows(g, "used_by ApiException(ErrorCode,String)"));
    }

    @Test
    void aPrivateOverloadIsNoChoiceOfAnotherClass(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import ext.*;
                        class Filter {
                          void run(Request r) { run((HttpRequest) r); }
                          private void run(HttpRequest r) {}
                        }
                        class Use { void a(Filter f, MockRequest r) { f.run(r); } }
                        """);
        assertEquals(List.of("Use.a(Filter,MockRequest)"), rows(g, "used_by Filter.run(Request)"));
        assertEquals(List.of("Filter.run(Request)"), rows(g, "used_by Filter.run(HttpRequest)"));
    }

    @Test
    void theTestsOfAnOpenOverloadAreNotLost(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/test/java/app/LogTest.java",
                """
                package app;
                import org.junit.jupiter.api.Test;
                import org.springframework.http.HttpStatus;
                class LogTest { @Test void adds() { Log.add(HttpStatus.OK); } }
                """);
        Grammar g = project(root, ERRORS);
        assertEquals(
                List.of(
                        "Use.b()  [or another overload]",
                        "LogTest.adds()  [test; or another overload]"),
                rows(g, "used_by Log.add(HttpStatus)"));
        assertTrue(g.answer("tests Log.add(HttpStatus)").contains("LogTest"));
    }
}
