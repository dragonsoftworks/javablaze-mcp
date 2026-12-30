package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.server.Session;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

class UnusedTest {

    private static Grammar project(Path root) throws Exception {
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void unusedIsAQuestionOfAskOnly(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/A.java", "package p; class A { void idle() {} }");
        Fixtures.write(root, "p/Use.java", "package p; @Entity class Use { A ref; }");
        Grammar g = project(root);
        assertTrue(g.askOnly("source A").isEmpty());
        assertTrue(Tool.named("unused").isEmpty());
        assertTrue(g.answer("unused").startsWith("unused (1)"), g.answer("unused"));
        Session.Answer a = new Session().ask(root, "unused");
        assertFalse(a.failed());
        assertTrue(a.text().contains("A.idle()"), a.text());
    }

    @Test
    void anEmptyAnswerIsUnusedZero(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/A.java", "package p; class A { void go() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; @SpringBootApplication class Use { void call(A a) { a.go(); } }");
        String out = project(root).answer("unused");
        assertEquals("unused (0)\n", out);
        assertEquals("unused (0)\n", project(root).answer("unused page 2"));
    }

    @Test
    void sectionsNameTestsOnlyAndUncalledRoutesOnlyWithWebCode(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Lib.java",
                "package p; public class Lib { void onlyTest() {} void missed() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/LibTest.java",
                "package p; class LibTest { @org.junit.jupiter.api.Test void t() { new"
                        + " Lib().onlyTest(); } }");
        Fixtures.write(
                root,
                "p/Ctl.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController class Ctl {\n"
                        + "  @GetMapping(\"/called\") void called() {}\n"
                        + "  @GetMapping(\"/uncalled/{id}\") void uncalled() {}\n"
                        + "}\n");
        Fixtures.write(root, "p/Use.java", "package p; @Entity class Use { Lib lib; }");
        Fixtures.write(root, "p/Old.java", "package p; class Old { void gone() {} }");
        Fixtures.write(root, "src/test/java/p/OldTest.java", "package p; class OldTest { Old o; }");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root, "web/src/api.ts", "export function load() { return fetch('/called'); }\n");
        String out = project(root).answer("unused");
        assertTrue(out.contains("unused (1)\n"), out);
        assertTrue(out.contains("  Lib.missed()\n"), out);
        assertTrue(out.contains("used only by tests (2)\n"), out);
        assertTrue(out.contains("  Lib.onlyTest()\n"), out);
        assertTrue(out.contains("  Old\n") && !out.contains("Old.gone"), out);
        assertTrue(out.contains("routes with no caller in this repo (1)\n"), out);
        assertTrue(out.contains("GET /uncalled/{id} -> Ctl.uncalled"), out);
        assertFalse(out.contains("/called"), out);
    }

    @Test
    void routesSectionIsLeftOutWithoutWebCode(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ctl.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController class Ctl { @GetMapping(\"/x\") void x() {} }\n");
        String out = project(root).answer("unused");
        assertEquals("unused (0)\n", out);
    }

    @Test
    void aPrefixFiltersPackagesAndTypes(@TempDir Path root) throws Exception {
        Fixtures.write(root, "a/One.java", "package a; public class One { void idle() {} }");
        Fixtures.write(
                root, "a/sub/Two.java", "package a.sub; public class Two { void idle() {} }");
        Fixtures.write(root, "b/Three.java", "package b; public class Three { void idle() {} }");
        Fixtures.write(
                root,
                "a/Use.java",
                "package a; @Entity class Use { One one; a.sub.Two two; b.Three three; }");
        Grammar g = project(root);
        String pkg = g.answer("unused a");
        assertTrue(pkg.contains("One.idle()") && pkg.contains("Two.idle()"), pkg);
        assertFalse(pkg.contains("Three.idle()"), pkg);
        String type = g.answer("unused Th");
        assertTrue(type.contains("Three.idle()"), type);
        assertFalse(type.contains("One.idle()"), type);
    }

    @Test
    void rowsPageAtTheReplyCap(@TempDir Path root) throws Exception {
        StringBuilder body = new StringBuilder("package p; class Big {\n");
        for (int i = 0; i < 105; i++) {
            body.append("  void m").append(String.format("%03d", i)).append("() {}\n");
        }
        Fixtures.write(root, "p/Big.java", body.append("}\n").toString());
        Fixtures.write(root, "p/Use.java", "package p; @Entity class Use { Big ref; }");
        Grammar g = project(root);
        String first = g.answer("unused");
        String second = g.answer("unused page 2");
        assertTrue(first.contains("unused (105)\n"), first);
        assertTrue(first.contains("  +5 more (page 2)\n"), first);
        assertEquals(103, first.lines().count());
        assertTrue(second.contains(":102  Big.m100()"), second);
        assertEquals(5, second.lines().filter(l -> l.contains("Big.m")).count());
    }

    @Test
    void aRouteAJavaTestCallsHasACaller(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ctl.java",
                "package p;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "@RestController class Ctl { @GetMapping(\"/tested\") void tested() {} }\n");
        Fixtures.write(
                root,
                "src/test/java/p/CtlTest.java",
                "package p;\n"
                    + "import org.springframework.test.web.servlet.MockMvc;\n"
                    + "class CtlTest {\n"
                    + "  MockMvc mvc;\n"
                    + "  void calls() throws Exception {"
                    + " mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(\"/tested\"));"
                    + " }\n"
                    + "}\n");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/app.ts", "export const x = 1;\n");
        String out = project(root).answer("unused");
        assertEquals("unused (0)\n", out);
    }

    @Test
    void aRoutePathInAScriptHasACaller(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ctl.java",
                "package p;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "@RestController class Ctl { @GetMapping(\"/listed\") void listed() {} }\n");
        Fixtures.write(root, "bin/call-admin", "#!/bin/sh\ncurl \"/listed\"\n");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/app.ts", "export const x = 1;\n");
        String out = project(root).answer("unused");
        assertEquals("unused (0)\n", out);
    }

    @Test
    void ofAnUnusedTypeOnlyTheTypeIsListed(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "p/Lone.java", "package p; class Lone { int field; void member() {} }");
        String out = project(root).answer("unused");
        assertTrue(out.contains("Lone"), out);
        assertFalse(out.contains("Lone.field") || out.contains("Lone.member"), out);
    }

    @Test
    void anUnusedOverloadIsListedWhenASiblingIsCalled(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Un.java",
                "package p; class Un { void a(int i) {} void a(String s) {} void b() { a(1); }"
                        + " void c() { b(); } }");
        Fixtures.write(root, "p/Use.java", "package p; @Entity class Use { Un ref; }");
        String out = project(root).answer("unused");
        assertTrue(out.contains("Un.a(String)"), out);
        assertFalse(out.contains("Un.a(int)"), out);
        assertTrue(out.contains("Un.c()"), out);
    }

    @Test
    void anOverloadLeftOpenIsNotListedAsUnused(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ov.java",
                "package p; class Ov { void a(int i) {} void a(String s) {} void use(ext.Foreign"
                        + " f) { a(f.x()); } }");
        Fixtures.write(root, "p/Use.java", "package p; @Entity class Use { Ov ref; }");
        String out = project(root).answer("unused");
        assertFalse(out.contains("Ov.a("), out);
    }

    @Test
    void aRouteMainCodeBuildsLinksToHasACaller(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ctl.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController class Ctl {\n"
                        + "  @GetMapping(\"/mail/leave/{token}\") void leave() {}\n"
                        + "  @GetMapping(\"/mail/other/{id}\") void other() {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Links.java",
                "package p; @Entity class Links { String of(String t) {"
                        + " return \"/mail/leave/\" + t + \"/mail/\" + \"/\"; } }");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/a.ts", "export const a = 1;\n");
        String out = project(root).answer("unused");
        assertTrue(out.contains("Ctl.other") && !out.contains("Ctl.leave"), out);
    }

    @Test
    void aRepositoryFragmentImplementationIsNotListedUnused(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Book.java", "package p; class Book { String title; }");
        Fixtures.write(
                root,
                "p/SearchFrag.java",
                "package p; interface SearchFrag { String search(String q); }");
        Fixtures.write(
                root,
                "p/BookRepository.java",
                "package p; import org.springframework.data.jpa.repository.JpaRepository;\n"
                        + "interface BookRepository extends JpaRepository<Book, Long>, SearchFrag"
                        + " {}\n");
        Fixtures.write(
                root,
                "p/SearchFragImpl.java",
                "package p;\n"
                        + "class SearchFragImpl implements SearchFrag {\n"
                        + "  public String search(String q) { return q; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/BookRepositoryImpl.java",
                "package p;\n"
                        + "class BookRepositoryImpl implements SearchFrag {\n"
                        + "  public String search(String q) { return q; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/BookService.java",
                "package p;\n"
                        + "@Service class BookService {\n"
                        + "  BookRepository books;\n"
                        + "  String find(String q) { return books.search(q); }\n"
                        + "}\n");
        String out = project(root).answer("unused");
        assertFalse(out.contains("  SearchFragImpl\n"), out);
        assertFalse(out.contains("  BookRepositoryImpl\n"), out);
    }

    @Test
    void aRepositoryFragmentConstructorIsNotListedUnused(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Book.java", "package p; class Book { String title; }");
        Fixtures.write(
                root,
                "p/TagFilterFragment.java",
                "package p; interface TagFilterFragment<T> { T find(String q); }");
        Fixtures.write(
                root,
                "p/ArticleRepo.java",
                "package p; import org.springframework.data.jpa.repository.JpaRepository;\n"
                        + "interface ArticleRepo extends JpaRepository<Book, Long>,"
                        + " TagFilterFragment<Book> {}\n");
        Fixtures.write(
                root,
                "p/TagFilterFragmentImpl.java",
                "package p;\n"
                        + "class TagFilterFragmentImpl implements TagFilterFragment<Book> {\n"
                        + "  final Object em;\n"
                        + "  final Object recorder;\n"
                        + "  TagFilterFragmentImpl(Object em, Object recorder) {\n"
                        + "    this.em = em;\n"
                        + "    this.recorder = recorder;\n"
                        + "  }\n"
                        + "  public Book find(String q) { return null; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/BookService.java",
                "package p;\n"
                        + "@Service class BookService {\n"
                        + "  ArticleRepo books;\n"
                        + "  Book find(String q) { return books.find(q); }\n"
                        + "}\n");
        String out = project(root).answer("unused");
        assertFalse(out.contains("TagFilterFragmentImpl.<init>"), out);
    }

    private static void tax(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Tax.java",
                """
                package p;
                public class Tax {
                  public void inLineComment() {}
                  public void inBlockComment() {}
                  public void inJavadoc() {}
                  public void inLastComment() {}
                  public void afterCharQuote() {}
                  public void afterEscapedQuote() {}
                  public void afterBackslash() {}
                  public void afterDivision() {}
                  public void inEscapedString() {}
                  public void inTextBlock() {}
                  public void afterQuotesInBlock() {}
                  public void afterBlock() {}
                  public void afterSlashString() {}
                }
                """);
    }

    @Test
    void aNameInAStringIsAUseAndOneInACommentIsNot(@TempDir Path root) throws Exception {
        tax(root);
        Fixtures.write(
                root,
                "p/Use.java",
                """
                package p;
                @SpringBootApplication
                class Use {
                  Tax tax;
                  // see "inLineComment" and 'inLineComment'
                  /* "inBlockComment" ** / " */
                  /** It's {@code "inJavadoc"}. */
                  char a = '"'; int afterCharQuote; char a2 = '"';
                  char b = '\\''; int afterEscapedQuote; char b2 = '\\'';
                  String c = "\\\\"; int afterBackslash; String c2 = "\\\\";
                  int d = 6 / 2; int afterDivision = 4 /2;
                  String e = "say \\"inEscapedString\\"";
                  String f = \"""
                      call "inTextBlock" or \\\""" then ""\\" afterQuotesInBlock ""
                      \"""; int afterBlock;
                  String g = "http://x/*"; int afterSlashString; String h = "*/";
                }
                // "inLastComment"
                """);
        assertEquals(
                List.of(
                        "p/Tax.java:3  Tax.inLineComment()",
                        "p/Tax.java:4  Tax.inBlockComment()",
                        "p/Tax.java:5  Tax.inJavadoc()",
                        "p/Tax.java:6  Tax.inLastComment()",
                        "p/Tax.java:7  Tax.afterCharQuote()",
                        "p/Tax.java:8  Tax.afterEscapedQuote()",
                        "p/Tax.java:9  Tax.afterBackslash()",
                        "p/Tax.java:10  Tax.afterDivision()",
                        "p/Tax.java:14  Tax.afterBlock()",
                        "p/Tax.java:15  Tax.afterSlashString()"),
                FlatRows.of(project(root).answer("unused"))
                        .lines()
                        .filter(l -> l.startsWith("  "))
                        .map(String::strip)
                        .toList());
    }
}
