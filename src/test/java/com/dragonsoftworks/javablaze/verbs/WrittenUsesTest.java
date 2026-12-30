package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The beans, relations and queries kept from annotation and method strings. */
class WrittenUsesTest {

    private static String ask(Path root, String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question));
    }

    private static void project(Path root) throws Exception {
        entities(root);
        guards(root);
        policy(root);
    }

    private static void entities(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Human.java",
                "package p;\n"
                        + "@Entity(name = \"Person\")\n"
                        + "@Table(name = \"humans\")\n"
                        + "class Human {\n"
                        + "  String name;\n"
                        + "  @OneToMany(mappedBy = \"owner\") java.util.List<Purchase> purchases;\n"
                        + "  @OneToOne(mappedBy = \"about\", optional = false) Card card;\n"
                        + "  @OneToMany(mappedBy = \" \") java.util.List<Purchase> blank;\n"
                        + "  @ManyToOne(mappedBy = \"purchases\") Purchase bad;\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Purchase.java",
                "package p; @Entity class Purchase { Human owner; int tax; }");
        Fixtures.write(
                root,
                "p/Card.java",
                "package p; class Card { Human about; @OneToMany(mappedBy = \"purchases\")"
                        + " java.util.List<Human> holders; }");
        Fixtures.write(
                root,
                "p/Marked.java",
                "package p;\n"
                        + "@Something(mappedBy = \"name\")\n"
                        + "class Marked { String name; }\n");
        Fixtures.write(root, "a/Thing.java", "package a; @Entity class Thing { String aField; }");
        Fixtures.write(root, "b/Thing.java", "package b; @Entity class Thing { String bField; }");
        Fixtures.write(root, "p/Dto.java", "package p; record Dto(String label) {}");
    }

    private static void guards(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/SingleGuard.java",
                "package p;\n"
                        + "@Component(\"single\")\n"
                        + "class SingleGuard {\n"
                        + "  boolean can(String a) { return true; }\n"
                        + "  boolean can(String a, String b) { return true; }\n"
                        + "  boolean zero() { return true; }\n"
                        + "  boolean nested(String a, String b) { return true; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/DupA.java",
                "package p; @Component(\"dup\") class DupA { boolean hit(String a) { return true; }"
                        + " }");
        Fixtures.write(
                root,
                "p/DupB.java",
                "package p; @Component(\"dup\") class DupB { boolean hit(String a) { return true; }"
                        + " }");
        Fixtures.write(
                root,
                "p/Made.java",
                "package p; class Made { boolean run(String a) { return true; } }");
        Fixtures.write(
                root,
                "p/Config.java",
                "package p;\n"
                        + "@Configuration\n"
                        + "class Config {\n"
                        + "  @Bean(\"made\") Made make() { return null; }\n"
                        + "  @Bean Missing broken() { return null; }\n"
                        + "}\n");
    }

    private static void policy(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Policy.java",
                "package p;\n"
                    + "class Policy {\n"
                    + "  static final boolean FLAG = false;\n"
                    + "  static final String SQL = \"select p.tax from Purchase p\";\n"
                    + "  @PreAuthorize(\"@single.can(#a, 'x,y')\")\n"
                    + "  void two(String a) {}\n"
                    + "  @PreAuthorize(\"@single.can(#a)\")\n"
                    + "  void one(String a) {}\n"
                    + "  @PreAuthorize(\"@single.zero()\")\n"
                    + "  void none() {}\n"
                    + "  @PreAuthorize(\"@single.nested(f(a, b), {c: [d, e]})\")\n"
                    + "  void nested() {}\n"
                    + "  @PreAuthorize(\"@single.can(#a\")\n"
                    + "  void unclosed(String a) {}\n"
                    + "  @PreAuthorize(\"@dup.hit(#a)\")\n"
                    + "  void duplicate(String a) {}\n"
                    + "  @PreAuthorize(\"@missing.call(#a)\")\n"
                    + "  void missing(String a) {}\n"
                    + "  @PreAuthorize(\"@made.run(#a)\")\n"
                    + "  void made(String a) {}\n"
                    + "  @PreAuthorize(\"@broken.run(#a)\")\n"
                    + "  void broken(String a) {}\n"
                    + "  @NamedQuery(name = \"ok\", query = \"select p.tax from Purchase p\")\n"
                    + "  @NamedQuery(name = \"bad\", hints = @QueryHint(name = \"x\", value ="
                    + " \"y\"))\n"
                    + "  void named() {}\n"
                    + "  @Query(value = \"select p.tax from Purchase p\", nativeQuery = false)\n"
                    + "  void falseNative() {}\n"
                    + "  @Query(value = \"select p.tax from Purchase p\", countQuery = \"select"
                    + " count(p) from Purchase p\")\n"
                    + "  void counted() {}\n"
                    + "  @Query(value = \"select p.tax from Purchase p\", nativeQuery = true)\n"
                    + "  void nativeOne() {}\n"
                    + "  @Query(value = \"select p.tax from Purchase p\", nativeQuery = FLAG)\n"
                    + "  void flagNative() {}\n"
                    + "  @Query(\"select new Dto('x') from Purchase p\")\n"
                    + "  void simpleDto() {}\n"
                    + "  @Query(\"select new a.Thing(1) from a.Thing t\")\n"
                    + "  void ambiguousThing() {}\n"
                    + "  void calls(javax.persistence.EntityManager em, String sql) {\n"
                    + "    em.createQuery(sql);\n"
                    + "    em.createQuery(SQL);\n"
                    + "    em.find(Purchase.class, 1);\n"
                    + "  }\n"
                    + "}\n");
    }

    @Test
    void mappedByPointsAtFieldsOfTheDeclaredOrTargetType(@TempDir Path root) throws Exception {
        project(root);
        String owner = ask(root, "used_by Purchase.owner");
        assertTrue(owner.contains("Human.java:6"), owner);
        String about = ask(root, "used_by Card.about");
        assertTrue(about.contains("Human.java:7"), about);
        String purchases = ask(root, "used_by Human.purchases");
        assertTrue(purchases.contains("Card.java"), purchases);
        assertFalse(ask(root, "used_by Marked.name").contains("Card.java"));
    }

    @Test
    void beanExpressionsCallOnlyAUniqueBeanAndReadTheirArgumentCounts(@TempDir Path root)
            throws Exception {
        project(root);
        String canOne = ask(root, "used_by SingleGuard.can(String)");
        assertTrue(canOne.contains("Policy.one"), canOne);
        assertFalse(canOne.contains("Policy.two"), canOne);
        assertFalse(canOne.contains("Policy.unclosed"), canOne);
        String canTwo = ask(root, "used_by SingleGuard.can(String,String)");
        assertTrue(canTwo.contains("Policy.two"), canTwo);
        assertFalse(canTwo.contains("Policy.unclosed"), canTwo);
        assertTrue(ask(root, "used_by SingleGuard.zero()").contains("Policy.none"));
        assertTrue(
                ask(root, "used_by SingleGuard.nested(String,String)").contains("Policy.nested"));
        assertTrue(ask(root, "used_by Made.run(String)").contains("Policy.made"));
        assertFalse(ask(root, "used_by DupA.hit(String)").contains("Policy.duplicate"));
        assertFalse(ask(root, "used_by DupB.hit(String)").contains("Policy.duplicate"));
    }

    @Test
    void queriesKeepTheirEntitiesConstructorsAndCreateQueryText(@TempDir Path root)
            throws Exception {
        project(root);
        String tax = ask(root, "used_by Purchase.tax");
        assertTrue(tax.contains("Policy.named"), tax);
        assertTrue(tax.contains("Policy.falseNative"), tax);
        assertTrue(tax.contains("Policy.counted"), tax);
        assertTrue(tax.contains("Policy.flagNative"), tax);
        assertFalse(tax.contains("Policy.nativeOne"), tax);
        assertTrue(tax.contains("Policy.calls"), tax);
        assertTrue(ask(root, "used_by Dto(String)").contains("Policy.simpleDto"));
        assertFalse(ask(root, "used_by a.Thing.aField").contains("Policy.ambiguousThing"));
    }
}
