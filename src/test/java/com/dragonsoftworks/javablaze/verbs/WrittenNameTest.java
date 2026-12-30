package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class WrittenNameTest {

    private static String ask(Path root, String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question));
    }

    @Test
    void aPlaceholderInAnyAnnotationStringUsesTheKey(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Jobs.java",
                "package p;\n"
                        + "class Jobs {\n"
                        + "  static final String GROUP = \"acme.jobs.group\";\n"
                        + "  @KafkaListener(topics = \"#{'${acme.jobs.topics}'.split(',')}\",\n"
                        + "      groupId = \"${\" + GROUP + \"}\",\n"
                        + "      concurrency = \"${acme.jobs.threads:${acme.threads:1}}\")\n"
                        + "  void onJob(String s) {}\n"
                        + "  @Size(message = \"was ${validatedValue}\") String name;\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "acme:\n  threads: 2\n  jobs:\n    topics: a,b\n");
        for (String key : new String[] {"topics", "group", "threads"}) {
            String out = ask(root, "used_by acme.jobs." + key);
            assertTrue(out.contains("Jobs.onJob"), key + out);
        }
        assertTrue(ask(root, "used_by acme.threads").contains("Jobs.onJob"));
        assertTrue(ask(root, "used_by validatedValue").startsWith("Not found"));
    }

    @Test
    void anEnvironmentReadUsesTheKey(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Reads.java",
                "package p;\n"
                    + "import org.springframework.core.env.Environment;\n"
                    + "class Reads {\n"
                    + "  private final Environment env = null;\n"
                    + "  String url() { return env.getProperty(\"acme.url\"); }\n"
                    + "  String id(Environment e) { return e.getRequiredProperty(\"acme.id\"); }\n"
                    + "  String no(java.util.Properties p) { return p.getProperty(\"acme.no\"); }\n"
                    + "}\n");
        assertTrue(ask(root, "used_by acme.url").contains("Reads.url"));
        assertTrue(ask(root, "used_by acme.id").contains("Reads.id"));
        assertTrue(ask(root, "used_by acme.no").startsWith("Not found"));
    }

    @Test
    void aNameAnnotationSaysWhatAComponentBindsFrom(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Mail.java",
                "package p;\n"
                        + "import org.springframework.boot.context.properties.bind.Name;\n"
                        + "@ConfigurationProperties(\"acme.mail\")\n"
                        + "record Mail(@Name(\"from-address\") String from) {}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "acme:\n  mail:\n    from-address: a@b\n");
        assertTrue(ask(root, "used_by acme.mail.from-address").contains("Mail.from"));
    }

    @Test
    void aBeanCallInAnExpressionStringUsesTheMethod(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/ItemGuard.java",
                "package p;\n"
                        + "@Component\n"
                        + "class ItemGuard {\n"
                        + "  boolean canRead(String sku) { return true; }\n"
                        + "  boolean canRead(String sku, int n) { return true; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Items.java",
                "package p;\n"
                        + "class Items {\n"
                        + "  @PreAuthorize(\"hasRole('x') and @itemGuard.canRead(#sku)\")\n"
                        + "  void read(String sku) {}\n"
                        + "  @PreAuthorize(\"@other.canRead(#sku)\")\n"
                        + "  void other(String sku) {}\n"
                        + "}\n");
        String out = ask(root, "used_by ItemGuard.canRead(String)");
        assertTrue(out.contains("Items.read"), out);
        assertFalse(out.contains("Items.other"), out);
        String two = ask(root, "used_by ItemGuard.canRead(String,int)");
        assertFalse(two.contains("Items.read"), two);
    }

    @Test
    void mappedByUsesTheMemberOfTheOtherSide(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Customer.java",
                "package p;\n"
                        + "@Entity class Customer {\n"
                        + "  @OneToMany(mappedBy = \"customer\")\n"
                        + "  java.util.List<Purchase> purchases;\n"
                        + "  @OneToOne(mappedBy = \"owner\", targetEntity = Card.class)\n"
                        + "  Object card;\n"
                        + "  private java.util.Map<String, Note> notes;\n"
                        + "  @OneToMany(mappedBy = \"about\")\n"
                        + "  java.util.Map<String, Note> getNotes() { return notes; }\n"
                        + "}\n");
        Fixtures.write(root, "p/Purchase.java", "package p; class Purchase { Customer customer; }");
        Fixtures.write(root, "p/Card.java", "package p; class Card { Customer owner; }");
        Fixtures.write(root, "p/Note.java", "package p; class Note { Customer about; }");
        String out = ask(root, "used_by Purchase.customer");
        assertTrue(out.contains("p/Customer.java:3  Customer"), out);
        assertTrue(ask(root, "used_by Card.owner").contains("p/Customer.java:5  Customer"));
        assertTrue(ask(root, "used_by Note.about").contains("Customer.getNotes"));
    }

    @Test
    void aJpqlStringUsesEntitiesMembersAndConstructors(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "com/acme/Customer.java",
                "package com.acme;\n"
                    + "@Entity(name = \"Client\")\n"
                    + "@NamedQuery(name = \"c\", query = \"select c.name from Client c\")\n"
                    + "class Customer { Tier tier; String name; java.util.List<Purchase> purchases;"
                    + " }\n");
        Fixtures.write(root, "com/acme/Tier.java", "package com.acme; class Tier { String name; }");
        Fixtures.write(
                root,
                "com/acme/Purchase.java",
                "package com.acme; @Entity class Purchase { int total; int tax; Customer buyer; }");
        Fixtures.write(
                root,
                "com/acme/TierCount.java",
                "package com.acme; record TierCount(String name, long count) {}");
        Fixtures.write(
                root,
                "com/acme/other/Repo.java",
                "package com.acme.other;\n"
                        + "interface Repo {\n"
                        + "  @Query(\"\"\"\n"
                        + "      select new com.acme.TierCount(c.tier.name, count(p.total))\n"
                        + "      from Client c join c.purchases as p\n"
                        + "      where p.buyer.name like 'x.tax' group by c.tier.name\"\"\")\n"
                        + "  java.util.List<Object> counts();\n"
                        + "  @Query(value = \"select p.tax from Purchase p\", nativeQuery = true)\n"
                        + "  int nativeOne();\n"
                        + "}\n");
        Fixtures.write(
                root,
                "com/acme/Dao.java",
                "package com.acme;\n"
                        + "class Dao {\n"
                        + "  void wipe(EntityManager em) {\n"
                        + "    em.createQuery(\"update Purchase p set p.tax = 0 \"\n"
                        + "        + \"where p.total > :min\");\n"
                        + "  }\n"
                        + "}\n");
        String tier = ask(root, "used_by Customer.tier");
        assertTrue(tier.contains("com/acme/other/Repo.java:4  Repo.counts"), tier);
        assertTrue(ask(root, "used_by Tier.name").contains("Repo.counts"));
        assertTrue(ask(root, "used_by Customer.purchases").contains("Repo.counts"));
        assertTrue(ask(root, "used_by Customer.name").contains("Repo.counts"));
        assertTrue(ask(root, "used_by Customer.name").contains("com/acme/Customer.java:3"));
        assertTrue(ask(root, "used_by TierCount").contains("Repo.counts"));
        assertTrue(ask(root, "used_by TierCount(String,long)").contains("Repo.counts"));
        String tax = ask(root, "used_by Purchase.tax");
        assertTrue(tax.contains("Dao.wipe"), tax);
        assertFalse(tax.contains("Repo.nativeOne"), tax);
    }

    @Test
    void aDltHandlerIsAnEntryPoint(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Jobs.java",
                "package p;\n"
                        + "class Jobs {\n"
                        + "  @KafkaListener(topics = \"t\") void on(String s) {}\n"
                        + "  @DltHandler void dead(String s) {}\n"
                        + "}\n");
        String out = ask(root, "entry_points");
        assertTrue(out.contains("Jobs.dead"), out);
    }

    @Test
    void unusedLeavesOutConstructorsAFrameworkCalls(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Codec.java", "package p; class Codec { public Codec() {} }");
        Fixtures.write(
                root,
                "p/Dto.java",
                "package p; class Dto { @JsonDeserialize(using = Codec.class) String a; }");
        Fixtures.write(
                root,
                "p/Check.java",
                "package p; class Check implements ConstraintValidator<Ok, String> {"
                        + " public Check() {} }");
        Fixtures.write(
                root, "p/Base.java", "package p; abstract class Base extends QuartzJobBean {}");
        Fixtures.write(
                root,
                "p/Nightly.java",
                "package p; class Nightly extends Base { public Nightly() {} }");
        Fixtures.write(root, "p/Plain.java", "package p; class Plain { public Plain() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use { static void main(String[] a) { Object[] all = {Codec.class,"
                        + " Check.class, Nightly.class, Plain.class}; } }");
        String out = ask(root, "unused");
        assertTrue(out.contains("Plain.<init>"), out);
        assertFalse(out.contains("Check.<init>"), out);
        assertFalse(out.contains("Nightly.<init>"), out);
        assertFalse(out.contains("Codec.<init>"), out);
    }
}
