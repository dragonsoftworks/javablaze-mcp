package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The name, access and file rules of the untyped receiver guess. */
class NameGuessRulesTest {

    private static final String OWNERS =
            """
            package p;
            public class ShoppingCart {
              public String getKey() { return ""; }
            }
            class Value2 {
              public String getValue() { return ""; }
            }
            class Basket {
              public void put(String s) {}
            }
            class Outer {
              class Inner {
                public boolean matches(String s) { return true; }
              }
            }
            """;

    private static final String USE =
            """
            package p;
            class Use {
              void related() {
                shoppingCart.getKey();
                value2.getValue();
                basket.KEY.put("x");
                inner.matches("x");
              }
              void wrong() {
                NotAThing.getKey();
                pick().getKey();
              }
            }
            """;

    private static final String ACCESS =
            """
            package p;
            public class Access {
              public void pub() {}
              protected void prot() {}
              void pkg() {}
              private void priv() {}
            }
            class Outer {
              private void secret() {}
              void run() {
                this.stock.secret();
              }
            }
            class Other {
              void run() {
                this.stock.secret();
              }
            }
            class All {
              void run() {
                this.stock.pub();
                this.stock.prot();
                this.stock.pkg();
              }
            }
            class Outer2 {
              private static class Hidden {
                public void peekA() {}
              }
              static class Pack {
                public void peekB() {}
              }
              void run() {
                this.stock.peekA();
                this.stock.peekB();
              }
            }
            class Sees {
              void run() {
                this.stock.peekB();
              }
            }
            """;

    private static final String FAR =
            """
            package q;
            class Far extends p.Access {
              void run() {
                this.stock.pub();
                this.stock.prot();
                this.stock.pkg();
                this.stock.peekB();
              }
            }
            """;

    private static final String PAGE =
            """
            package p;
            class Page {
              Object same = new Object() {
                public void sameAnon() {}
              };
              void run() {
                this.stock.mainSvc();
                this.stock.testOnly();
                this.stock.settle(1);
                this.stock.sameAnon();
              }
              void bad() {
                this.stock.settle();
              }
            }
            """;

    private static final String PAGETEST =
            """
            package p;
            class PageTest {
              public void testOnly() {}
              void testRun() {
                this.stock.testOnly();
              }
            }
            """;

    private static String ask(Path root, String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question));
    }

    @Test
    void receiversMatchOwnerWordsAndSkipClassLikeOrUnknownNames(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "p/Owners.java", OWNERS);
        Fixtures.write(root, "p/Use.java", USE);
        String key = ask(root, "used_by ShoppingCart.getKey");
        assertTrue(key.contains("Use.related"), key);
        assertFalse(key.contains("Use.wrong"), key);
        assertTrue(ask(root, "used_by Value2.getValue").contains("Use.related"));
        assertTrue(ask(root, "used_by Basket.put(String)").contains("Use.related"));
        assertTrue(ask(root, "used_by Outer.Inner.matches(String)").contains("Use.related"));
    }

    @Test
    void accessAndEnclosingTypeReachabilityDecideTheGuess(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Access.java", ACCESS);
        Fixtures.write(root, "q/Far.java", FAR);
        String secret = ask(root, "used_by Outer.secret()");
        assertTrue(secret.contains("Outer.run"), secret);
        assertFalse(secret.contains("Other.run"), secret);
        String pub = ask(root, "used_by Access.pub()");
        assertTrue(pub.contains("All.run"), pub);
        assertTrue(pub.contains("Far.run"), pub);
        String prot = ask(root, "used_by Access.prot()");
        assertTrue(prot.contains("All.run"), prot);
        assertTrue(prot.contains("Far.run"), prot);
        String pkg = ask(root, "used_by Access.pkg()");
        assertTrue(pkg.contains("All.run"), pkg);
        assertFalse(pkg.contains("Far.run"), pkg);
        String peekA = ask(root, "used_by Outer2.Hidden.peekA()");
        assertTrue(peekA.contains("Outer2.run"), peekA);
        String peekB = ask(root, "used_by Outer2.Pack.peekB()");
        assertTrue(peekB.contains("Outer2.run"), peekB);
        assertTrue(peekB.contains("Sees.run"), peekB);
        assertFalse(peekB.contains("Far.run"), peekB);
    }

    @Test
    void testFilesArityAndAnonymousOwnersFilterCandidates(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/MainSvc.java",
                "package p; public class MainSvc { public void mainSvc() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Arity.java",
                "package p; public class Arity { public void settle(int n) {} }");
        Fixtures.write(root, "src/main/java/p/Page.java", PAGE);
        Fixtures.write(root, "src/test/java/p/PageTest.java", PAGETEST);
        assertTrue(ask(root, "used_by MainSvc.mainSvc()").contains("Page.run"));
        String anon = ask(root, "calls Page.run");
        assertTrue(anon.contains("sameAnon"), anon);
        String testOnly = ask(root, "used_by PageTest.testOnly()");
        assertTrue(testOnly.contains("PageTest.testRun"), testOnly);
        assertFalse(testOnly.contains("Page.run"), testOnly);
        String settle = ask(root, "used_by Arity.settle(int)");
        assertTrue(settle.contains("Page.run"), settle);
        assertFalse(settle.contains("Page.bad"), settle);
    }
}
