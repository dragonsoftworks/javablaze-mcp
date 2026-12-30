package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** A receiver whose type is in no source is guessed by its name, within what Java allows. */
class UntypedReceiverTest {

    @TempDir Path root;

    @BeforeEach
    void cart() throws Exception {
        Fixtures.write(
                root,
                "p/Cart.java",
                """
                package p;
                public class Cart {
                  public void add(String s) {}
                  public int total() { return 0; }
                  private void secret() {}
                  void near() {}
                  protected void kept() {}
                  public void settle(int cents) {}
                }
                """);
    }

    private List<String> rows(String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(String::strip)
                .toList();
    }

    @Test
    void anInheritedLibraryFieldIsNotGuessedByName() throws Exception {
        Fixtures.write(
                root,
                "p/Page.java",
                """
                package p;
                class Page extends ext.BasePage {
                  void run() {
                    cart.add("x");
                    this.shoppingCart.add("x");
                    this.stock.add("x");
                    stock.add("x");
                    this.stock.total();
                    this.stock.near();
                    this.stock.secret();
                    this.stock.settle();
                    this.stock.probe();
                    this.stock.hush();
                  }
                }
                """);
        Fixtures.write(
                root,
                "p/Other.java",
                "package p; class Other { Object o = new Object() { public void hush() {} }; }");
        Fixtures.write(
                root,
                "src/test/java/p/PageTest.java",
                "package p; class PageTest { void probe() {} }");
        assertEquals(List.of(), rows("calls Page.run"));
    }

    @Test
    void whatAnotherPackageCannotSeeIsNotCalledThere() throws Exception {
        Fixtures.write(
                root,
                "q/Far.java",
                """
                package q;
                class Far extends ext.BasePage {
                  void run() {
                    this.cart.near();
                    cart.near();
                    this.stock.kept();
                    this.stock.total();
                  }
                }
                """);
        Fixtures.write(
                root,
                "q/Special.java",
                """
                package q;
                class Special extends p.Cart {
                  void run() {
                    this.stock.kept();
                  }
                }
                """);
        assertEquals(List.of(), rows("calls Far.run"));
        assertEquals(List.of("q/Special.java:4  Cart.kept()"), rows("calls Special.run"));
    }

    @Test
    void externalChainsAliasesAndLambdaParametersAreNotGuessed() throws Exception {
        Fixtures.write(
                root,
                "p/TargetSvc.java",
                "package p; public class TargetSvc { public void pingTarget() {} }");
        Fixtures.write(
                root,
                "p/Widget.java",
                "package p; public class Widget { public void frobnicateWidget() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                """
                package p;
                import ext.Api;
                import ext.Callbacks;
                import ext.Ext;
                import ext.Holder;
                class Use {
                  Api api;
                  Holder extField;
                  Callbacks c;
                  Ext ext;
                  void chain() {
                    api.holder.inner.pingTarget();
                    var x = api.holder.inner;
                    x.pingTarget();
                    var sub = api.holder.getSub();
                    sub.pingTarget();
                    var y = extField.nested;
                    y.frobnicateWidget();
                    c.withItem(item -> item.frobnicateWidget());
                    ext.each(item -> { var z = item; z.pingTarget(); });
                  }
                }
                """);
        Fixtures.write(
                root,
                "p/Use2.java",
                """
                package p;
                import ext.Io;
                import ext.Pair;
                class Use2 {
                  Io io;
                  Pair<Widget> pair;
                  void run() {
                    var a = io.pick();
                    a.pingTarget();
                    var b = pair.value();
                    b.frobnicateWidget();
                    io.pick().pingTarget();
                  }
                }
                """);
        assertEquals(List.of(), rows("calls Use.chain"));
        assertEquals(List.of(), rows("calls Use2.run"));
        assertEquals(List.of(), rows("used_by TargetSvc.pingTarget"));
        assertEquals(List.of(), rows("used_by Widget.frobnicateWidget"));
    }

    @Test
    void aStaticCallOnALibraryClassGoesToThatClass() throws Exception {
        Fixtures.write(
                root,
                "p/Books.java",
                """
                package p;
                import ext.Ledger;
                class Books {
                  void run() {
                    Ledger.total();
                    ext.Ledger.total();
                    ext.Ledger.Page.total();
                  }
                }
                """);
        assertEquals(List.of(), rows("calls Books.run"));
        assertEquals(List.of(), rows("used_by Cart.total"));
    }

    @Test
    void anInheritedLibraryAccessorIsNotGuessedFromItsName() throws Exception {
        Fixtures.write(root, "p/Letter.java", "package p; public record Letter(String body) {}");
        Fixtures.write(
                root,
                "p/Page.java",
                "package p; class Page extends ext.BasePage { void run() { sent.body(); } }");
        assertEquals(List.of(), rows("calls Page.run"));
        assertEquals(List.of(), rows("used_by Letter.body"));
    }

    @Test
    void aClassNamedLikeTheReceiverIsNoAnswerWhenOthersHaveTheMethod() throws Exception {
        Fixtures.write(root, "p/Till.java", "package p; class Till { int total() { return 0; } }");
        Fixtures.write(
                root,
                "p/Page.java",
                "package p; class Page extends ext.BasePage { void run() { cart.total(); } }");
        assertEquals(List.of(), rows("calls Page.run"));
    }

    @Test
    void methodsOfMapEntriesAndPatternsAreTheLibrarys() throws Exception {
        Fixtures.write(
                root,
                "p/Setting.java",
                """
                package p;
                public class Setting {
                  public String getKey() { return ""; }
                  public String getValue() { return ""; }
                  public boolean matches(String s) { return true; }
                }
                """);
        Fixtures.write(
                root,
                "p/Page.java",
                """
                package p;
                class Page extends ext.BasePage {
                  void run() {
                    entry.getKey();
                    entry.getValue();
                    shape.matches("x");
                  }
                  void own() { setting.getKey(); }
                }
                """);
        Fixtures.write(
                root,
                "p/Own.java",
                """
                package p;
                class Own {
                  Setting setting;
                  void own() { setting.getKey(); }
                }
                """);
        assertEquals(List.of(), rows("calls Page.run"));
        assertEquals(List.of(), rows("calls Page.own"));
        assertEquals(List.of("p/Own.java:4  Setting.getKey()"), rows("calls Own.own"));
    }
}
