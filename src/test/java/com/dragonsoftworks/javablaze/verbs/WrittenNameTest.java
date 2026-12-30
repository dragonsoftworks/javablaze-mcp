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
}
