package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** What queries name besides the simple paths and entities. */
class JpqlQueriesTest {

    private static String ask(Path root, String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question));
    }

    private static final String REPO =
            "package p;\n"
                    + "interface Repo {\n"
                    + "  @Query(\"update Purchase p set p.tax = 0 where p.total > :min\")\n"
                    + "  int wipe();\n"
                    + "  @Query(\"delete from Purchase p where p.buyer.name = :who\")\n"
                    + "  int remove(String who);\n"
                    + "  @Query(\"select p, c from Purchase p, Client c where p.buyer = c\")\n"
                    + "  java.util.List<Object> pairs();\n"
                    + "  @Query(\"select p from Purchase p join fetch p.items i \"\n"
                    + "      + \"where i.sku = 'x'\")\n"
                    + "  java.util.List<Purchase> loaded();\n"
                    + "  @Query(\"select p from Purchase p left join p.buyer b \"\n"
                    + "      + \"where b.name = 'x'\")\n"
                    + "  java.util.List<Purchase> joined();\n"
                    + "  @Query(\"select p from Purchase as p where p.tags.label = 'x'\")\n"
                    + "  java.util.List<Purchase> tagged();\n"
                    + "  @Query(\"select new Summary(c.name, count(p.total + f(p.tax, 1)), 'n')"
                    + " \"\n"
                    + "      + \"from Client c join c.purchases p group by c.name\")\n"
                    + "  java.util.List<Summary> summarize();\n"
                    + "  @Query(\"select p.missing.x from Purchase p where p.tax = 1 Order by"
                    + " p.total\")\n"
                    + "  java.util.List<Purchase> odd();\n"
                    + "  @Query(\"from Purchase\")\n"
                    + "  java.util.List<Purchase> bare();\n"
                    + "  @Query(\"select 1 from 1\")\n"
                    + "  int junk();\n"
                    + "  @Query(\"select new Summary() from Purchase p\")\n"
                    + "  java.util.List<Summary> empty();\n"
                    + "  @Query(\"select new Unknown(x) from Purchase p\")\n"
                    + "  java.util.List<Object> unknown();\n"
                    + "  @Query(\"select new Summary(c.name from Client c\")\n"
                    + "  java.util.List<Summary> unclosed();\n"
                    + "  @Query(\"select p. from Purchase p\")\n"
                    + "  java.util.List<Purchase> dot();\n"
                    + "  @Query(\"select p.1 from Purchase p\")\n"
                    + "  java.util.List<Purchase> digit();\n"
                    + "  @Query(\"p.name from Purchase p\")\n"
                    + "  java.util.List<Purchase> barePath();\n"
                    + "  @Query(\"select p from Purchase p where exists (select p from Customer"
                    + " p)\")\n"
                    + "  java.util.List<Purchase> reuse();\n"
                    + "  @Query(\"select p from Purchase p, Purchase p\")\n"
                    + "  java.util.List<Purchase> same();\n"
                    + "  @Query(\"select p from Purchase 1\")\n"
                    + "  java.util.List<Purchase> numbered();\n"
                    + "  @Query(\"select p from Purchase where p.total = 1\")\n"
                    + "  java.util.List<Purchase> keyword();\n"
                    + "  @Query(\"select p from Purchase as where p.total = 1\")\n"
                    + "  java.util.List<Purchase> asKeyword();\n"
                    + "  @Query(\"select p from Purchase\")\n"
                    + "  java.util.List<Purchase> noAlias();\n"
                    + "  @Query(\"select new\")\n"
                    + "  java.util.List<Object> newEnd();\n"
                    + "  @Query(\"select new Summary from Purchase p\")\n"
                    + "  java.util.List<Summary> newNoCall();\n"
                    + "  @Query(\"select p.\")\n"
                    + "  java.util.List<Purchase> trailingDot();\n"
                    + "}\n";

    private static void project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Purchase.java",
                "package p;\n"
                        + "@Entity class Purchase {\n"
                        + "  int total;\n"
                        + "  int tax;\n"
                        + "  Customer buyer;\n"
                        + "  java.util.List<Item> items;\n"
                        + "  java.util.Map<String, Tag> tags;\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Customer.java",
                "package p;\n"
                        + "@Entity(name = \"Client\") class Customer {\n"
                        + "  String name;\n"
                        + "  java.util.List<Purchase> purchases;\n"
                        + "}\n");
        Fixtures.write(root, "p/Item.java", "package p; class Item { String sku; }");
        Fixtures.write(root, "p/Tag.java", "package p; class Tag { String label; }");
        Fixtures.write(
                root,
                "p/Summary.java",
                "package p; record Summary(String name, long count, String note) {}");
        Fixtures.write(root, "p/Repo.java", REPO);
    }

    @Test
    void updateDeleteCommaJoinsFetchAsAndCollectionPaths(@TempDir Path root) throws Exception {
        project(root);
        assertTrue(ask(root, "used_by Purchase.tax").contains("Repo.wipe"));
        assertTrue(ask(root, "used_by Purchase.total").contains("Repo.wipe"));
        assertTrue(ask(root, "used_by Purchase.buyer").contains("Repo.remove"));
        assertTrue(ask(root, "used_by Customer.name").contains("Repo.remove"));
        assertTrue(ask(root, "used_by Purchase.buyer").contains("Repo.pairs"));
        assertTrue(ask(root, "used_by Purchase").contains("Repo.pairs"));
        assertTrue(ask(root, "used_by Customer").contains("Repo.pairs"));
        assertTrue(ask(root, "used_by Purchase.items").contains("Repo.loaded"));
        assertTrue(ask(root, "used_by Item.sku").contains("Repo.loaded"));
        assertTrue(ask(root, "used_by Purchase.buyer").contains("Repo.joined"));
        assertTrue(ask(root, "used_by Customer.name").contains("Repo.joined"));
        assertTrue(ask(root, "used_by Purchase.tags").contains("Repo.tagged"));
        assertTrue(ask(root, "used_by Tag.label").contains("Repo.tagged"));
    }

    @Test
    void constructorExpressionsCountArgumentsAndMissingPathsAddNothing(@TempDir Path root)
            throws Exception {
        project(root);
        String three = ask(root, "used_by Summary(String,long,String)");
        assertTrue(three.contains("Repo.summarize"), three);
        assertFalse(ask(root, "used_by Summary(String,long)").contains("Repo.summarize"));
        assertTrue(ask(root, "used_by Customer.purchases").contains("Repo.summarize"));
        assertTrue(ask(root, "used_by Purchase.total").contains("Repo.summarize"));
        assertTrue(ask(root, "used_by Purchase.tax").contains("Repo.summarize"));
        String odd = ask(root, "used_by Purchase.tax");
        assertTrue(odd.contains("Repo.odd"), odd);
        assertFalse(odd.contains("Purchase.missing"), odd);
        assertFalse(ask(root, "used_by Purchase.tax").contains("Repo.unclosed"));
        assertFalse(ask(root, "used_by Purchase.total").contains("Repo.keyword"));
        assertFalse(ask(root, "used_by Purchase.total").contains("Repo.asKeyword"));
        assertFalse(ask(root, "used_by Purchase.total").contains("Repo.junk"));
        assertFalse(ask(root, "used_by Summary()").contains("Repo.empty"));
        assertFalse(ask(root, "used_by Summary()").contains("Repo.newNoCall"));
    }
}
