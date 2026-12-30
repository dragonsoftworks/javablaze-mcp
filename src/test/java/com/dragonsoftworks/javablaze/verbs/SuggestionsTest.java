package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** Names from the index suggested after Not found, in a fixed tier order. */
class SuggestionsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Order.java",
                "package p; class Order {\n"
                        + "  String status;\n"
                        + "  void place(int n) {}\n"
                        + "  void place(String s) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/OrderService.java",
                "package p; class OrderService {\n" + "  void place(int n) {}\n" + "}");
        Fixtures.write(
                root,
                "p/Invoice.java",
                "package p; class Invoice {\n"
                        + "  void place(int n) {}\n"
                        + "  void pay(long id) {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void sameMemberNameWithOtherParametersOrAnotherTypeComesFirst(@TempDir Path root)
            throws Exception {
        String out = project(root).answer("used_by Order.place(long)");
        assertTrue(out.startsWith("Not found: Order.place(long)\ndid you mean  "), out);
        assertTrue(out.contains("p/Order.java:3  Order.place(int)"), out);
        assertTrue(out.contains("p/Order.java:4  Order.place(String)"), out);
        assertTrue(out.contains("p/OrderService.java:2  OrderService.place(int)"), out);
        assertFalse(out.contains("Invoice.place"), out);
        assertTrue(out.indexOf("Order.place") < out.indexOf("OrderService.place"), out);
    }

    @Test
    void anotherTypeWithNothingInCommonIsLeftOut(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Foo.java", "package p; class Foo { int id; }");
        Fixtures.write(
                root, "p/FooService.java", "package p; class FooService { String getId() {} }");
        Fixtures.write(root, "p/Invoice.java", "package p; class Invoice { String getId() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Foo.getId");
        assertTrue(out.contains("p/FooService.java:1  FooService.getId()"), out);
        assertFalse(out.contains("Invoice.getId"), out);
        assertFalse(FlatRows.of(out).contains("p/Foo.java:1  p.Foo"), out);
    }

    @Test
    void closestTypeComesFirst(@TempDir Path root) throws Exception {
        project(root);
        Fixtures.write(
                root,
                "p/PreOrder.java",
                "package p; class PreOrder {\n" + "  void place(int n) {}\n" + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Order.place(long)");
        assertTrue(out.contains("OrderService.place"), out);
        assertTrue(out.contains("PreOrder.place"), out);
        assertTrue(out.indexOf("PreOrder.place") < out.indexOf("OrderService.place"), out);
        assertTrue(out.indexOf("Order.place") < out.indexOf("PreOrder.place"), out);
    }

    @Test
    void typeWhoseNameContainsTheAskedTypeComesAfterOtherSuggestions(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root, "p/OrderService.java", "package p; class OrderService { void run() {} }");
        Fixtures.write(root, "p/Ordre.java", "package p; class Ordre { void run() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Order");
        assertTrue(out.contains("did you mean  p/Ordre.java:1  Ordre"), out);
        assertTrue(out.contains("did you mean  p/OrderService.java:1  OrderService"), out);
        assertTrue(out.indexOf("Ordre.java") < out.indexOf("OrderService.java"), out);
    }

    @Test
    void ownSimilarMemberComesBeforeTypesAndNotTheTypeItself(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/ConnectionService.java",
                "package p; class ConnectionService {\n" + "  void verify() {}\n" + "}");
        Fixtures.write(
                root,
                "p/ConnectionServiceFactory.java",
                "package p; class ConnectionServiceFactory {}");
        String out =
                new Grammar(SourceIndex.build(root, 2)).answer("used_by ConnectionService.verfy");
        assertTrue(out.contains("p/ConnectionService.java:2  ConnectionService.verify()"), out);
        assertTrue(
                out.indexOf("ConnectionService.verify") < out.indexOf("ConnectionServiceFactory"),
                out);
        assertFalse(
                FlatRows.of(out)
                        .contains("did you mean  p/ConnectionService.java:1  ConnectionService"),
                out);
    }

    @Test
    void sameTypeOrMemberIgnoringCaseComesNext(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String type = g.answer("calls order");
        assertTrue(type.contains("did you mean  p/Order.java:1  Order"), type);
        String member = g.answer("calls Order.PLACE");
        assertTrue(member.contains("did you mean  p/Order.java:3  Order.place(int)"), member);
    }

    @Test
    void editDistanceComesLast(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = g.answer("used_by Order.plce");
        assertTrue(out.contains("did you mean  p/Order.java:3  Order.place(int)"), out);
        String field = g.answer("used_by Order.stat");
        assertTrue(field.contains("did you mean  p/Order.java:2  Order.status"), field);
    }

    @Test
    void tierOrderIsFixedAndNoSuggestionAnswersTheMiss(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Ordr.place(long)");
        assertTrue(out.startsWith("Not found: Ordr.place(long)\n"), out);
        assertFalse(out.contains("used_by ("), out);
        assertTrue(out.indexOf("Order.place") < out.indexOf("java:1  Order"), out);
        int rows = out.split("did you mean  ", -1).length - 1;
        assertTrue(rows > 0 && rows <= 5, out);
    }

    @Test
    void noSuggestionLeavesNotFoundsAsBefore(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals("Not found: Nothing.zzzzz", g.answer("used_by Nothing.zzzzz"));
        assertEquals("Not found: Nothing.zzzzz", g.answer("calls Nothing.zzzzz"));
    }

    @Test
    void suggestionsHaveNoMoreThanFiveRows(@TempDir Path root) throws Exception {
        for (int i = 0; i < 7; i++) {
            Fixtures.write(
                    root,
                    "q/Close" + i + ".java",
                    "package q; class Close" + i + " { void run() {} }");
        }
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Close");
        int rows = out.split("did you mean  ", -1).length - 1;
        assertTrue(rows > 0 && rows <= 5, out);
    }

    @Test
    void aTestTypeSuggestsItsOwnMembersOnly(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Order.java", "package p; class Order { void place() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/OrderTest.java",
                "package p; class OrderTest { void plaice() {} }");

        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by OrderTest.place");

        assertTrue(out.contains("OrderTest.plaice()"), out);
        assertFalse(out.contains("Order.place"), out);
    }

    @Test
    void aMisspeltTestTypeSuggestsTestTypesAfterMainOnes(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/OrderLifeSet.java", "package p; class OrderLifeSet {}");
        Fixtures.write(
                root, "src/test/java/p/OrderLifeTest.java", "package p; class OrderLifeTest {}");

        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by OrderLifeTes");

        int main = out.indexOf("OrderLifeSet");
        assertTrue(main >= 0 && main < out.indexOf("OrderLifeTest"), out);
    }

    @Test
    void aRealTypeWithoutTheMemberPointsToItsMembersNotToStrangers(@TempDir Path root)
            throws Exception {
        Grammar g = project(root);
        assertEquals(
                "Not found: Invoice.stats\nmembers: search Invoice.*",
                g.answer("used_by Invoice.stats"));
        assertFalse(g.answer("used_by Invoice.<init>(int,int)").contains("members:"));
        String part = g.answer("used_by Invoice.placeOrder");
        assertTrue(part.contains("Invoice.place(int)") && !part.contains("members:"), part);
    }

    @Test
    void theMembersOfAMisspeltTypeSuggestTheType(@TempDir Path root) throws Exception {
        String out = project(root).answer("search Ordr.*");
        assertTrue(out.startsWith("Not found: Ordr.*\ndid you mean  p/Order.java:1  Order"), out);
    }

    @Test
    void aDottedJavaNameIsNotTakenForAConfigKey(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/app/mail/OrderService.java",
                "package app.mail; public class OrderService { public void send() {} }");
        Fixtures.write(
                root, "src/main/resources/application.properties", "app.mail.host=localhost\n");
        String out =
                new Grammar(SourceIndex.build(root, 2))
                        .answer("used_by app.mail.OrderService.sends");
        assertTrue(out.contains("OrderService.send()"), out);
        assertFalse(out.contains("app.mail.host"), out);
    }

    @Test
    void aFileWithoutAnOutlineIsReadDirectly(@TempDir Path root) throws Exception {
        Fixtures.write(root, "docs/notes.md", "# Notes");
        Grammar g = project(root);
        String hint = "\nit is on disk without an outline: read it directly";
        assertEquals("Not found: docs/notes.md" + hint, g.answer("source docs/notes.md"));
        assertEquals("Not found: ../notes.md", g.answer("source ../notes.md"));
    }

    @Test
    void aRecordComponentAndItsAccessorAreOneSuggestion(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Item.java", "package p; record Item(String title) {}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Item.titel");
        assertEquals(2, out.split("did you mean  ", -1).length, out);
    }

    @Test
    void aConstructorAskedByAQualifiedTypeGivesTheRealOne(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Outer.java",
                "package p; public class Outer { static class Inner { Inner(int x) {} } }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String asked : List.of("Outer.Inner(String)", "p.Outer.Inner(String)")) {
            String r = g.answer("used_by " + asked);
            assertTrue(r.contains("Outer.Inner.<init>(int)"), r);
            assertFalse(r.contains("search Outer.*"), r);
        }
    }
}
