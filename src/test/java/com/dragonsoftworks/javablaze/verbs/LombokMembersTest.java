package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The constructors, accessors, loggers and withers Lombok and records add. */
class LombokMembersTest {

    private static String ask(Path root, String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question));
    }

    @Test
    void constructorsFollowTheirAnnotationsAndDefaultRules(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ctors.java",
                "package p;\n"
                        + "import lombok.*;\n"
                        + "@NoArgsConstructor @RequiredArgsConstructor @AllArgsConstructor\n"
                        + "public class AllCtors {\n"
                        + "  static String skip;\n"
                        + "  String optional;\n"
                        + "  int initialized = 1;\n"
                        + "  final String required;\n"
                        + "  @NonNull String marked;\n"
                        + "}\n"
                        + "@Data class DataCtor { String name; final int count; }\n"
                        + "@Value class ValueCtor { String a; int b; }\n"
                        + "@Data class Explicit { final int x; String name;\n"
                        + "  Explicit(int x, String name) { this.x = x; this.name = name; } }\n"
                        + "@Data class Empty {}\n");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p;\n"
                        + "class Use {\n"
                        + "  void make() {\n"
                        + "    new AllCtors();\n"
                        + "    new AllCtors(\"r\", \"m\");\n"
                        + "    new AllCtors(\"o\", 1, \"r\", \"m\");\n"
                        + "    DataCtor d = new DataCtor(1);\n"
                        + "    d.setName(\"n\"); d.getName(); d.equals(d); d.hashCode();"
                        + " d.toString();\n"
                        + "    ValueCtor v = new ValueCtor(\"a\", 2); v.getA(); v.getB();\n"
                        + "    new Explicit(1, \"e\");\n"
                        + "    new Empty();\n"
                        + "  }\n"
                        + "}\n");
        assertTrue(ask(root, "used_by AllCtors.<init>()").contains("Use.make"));
        assertTrue(ask(root, "used_by AllCtors.<init>(String,String)").contains("Use.make"));
        assertTrue(
                ask(root, "used_by AllCtors.<init>(String,int,String,String)")
                        .contains("Use.make"));
        assertTrue(ask(root, "used_by DataCtor.<init>(int)").contains("Use.make"));
        assertTrue(ask(root, "used_by ValueCtor.<init>(String,int)").contains("Use.make"));
        assertTrue(ask(root, "used_by Explicit.<init>(int,String)").contains("Use.make"));
        assertFalse(ask(root, "used_by Explicit.<init>(int)").contains("Use.make"));
        assertTrue(ask(root, "used_by Empty.<init>()").contains("Use.make"));
        assertTrue(ask(root, "used_by DataCtor.getName()").contains("Use.make"));
        assertTrue(ask(root, "used_by DataCtor.setName(String)").contains("Use.make"));
        assertTrue(ask(root, "used_by DataCtor.getName").contains("Use.make"));
        assertFalse(ask(root, "used_by ValueCtor.setA").contains("Use.make"));
    }

    private static void beans(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Beans.java",
                "package p;\n"
                        + "import lombok.*;\n"
                        + "@Getter @Setter @Accessors\n"
                        + "class Bean {\n"
                        + "  String name;\n"
                        + "  boolean active;\n"
                        + "  boolean isReady;\n"
                        + "  @Getter final String code;\n"
                        + "  @Getter static String skip;\n"
                        + "  @Accessors(fluent = true) String fluentField;\n"
                        + "  @Accessors(fluent = true, chain = false) String flatField;\n"
                        + "  @Setter @Accessors(chain = false) String plainField;\n"
                        + "  @Accessors(fluent = false) String still;\n"
                        + "}\n"
                        + "@Getter @Setter @Accessors(prefix = \"f\")\n"
                        + "class Prefixed { String fName; }\n"
                        + "@With class House {\n"
                        + "  String a;\n"
                        + "  @With(value = lombok.AccessLevel.NONE) String b;\n"
                        + "  @With(lombok.AccessLevel.PUBLIC) String c;\n"
                        + "  @With(value = lombok.AccessLevel.PUBLIC) String d;\n"
                        + "}\n"
                        + "@With record Rec(String a, @With(lombok.AccessLevel.NONE) String b) {\n"
                        + "  public String a() { return a; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/BeanUse.java",
                "package p;\n"
                        + "import static lombok.AccessLevel.PUBLIC;\n"
                        + "class BeanUse {\n"
                        + "  @With(PUBLIC) String single;\n"
                        + "  void run(Bean b, House h, Rec r) {\n"
                        + "    b.getName(); b.setName(\"n\");\n"
                        + "    b.isActive(); b.setActive(true);\n"
                        + "    b.isReady(); b.setReady(true);\n"
                        + "    b.getCode();\n"
                        + "    b.fluentField(\"x\").fluentField();\n"
                        + "    b.flatField(\"x\"); b.flatField();\n"
                        + "    b.setPlainField(\"y\"); b.getPlainField();\n"
                        + "    b.getStill(); b.setStill(\"s\");\n"
                        + "    h.withA(\"a\"); h.withC(\"c\"); h.withD(\"d\");\n"
                        + "    r.a(); r.withA(\"z\");\n"
                        + "  }\n"
                        + "}\n");
    }

    @Test
    void gettersSettersAndAccessorsFollowTheirFieldRules(@TempDir Path root) throws Exception {
        beans(root);
        assertTrue(ask(root, "used_by Bean.getName()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.isActive()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.isReady()").contains("BeanUse.run"));
        assertFalse(ask(root, "used_by Bean.isIsReady").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.setReady(boolean)").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.getCode()").contains("BeanUse.run"));
        assertFalse(ask(root, "used_by Bean.setCode").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.fluentField(String)").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.fluentField()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.flatField(String)").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.flatField()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.getPlainField()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.setPlainField(String)").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Bean.getStill()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by House.withA").contains("BeanUse.run"));
        assertFalse(ask(root, "used_by House.withB").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by House.withC").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by House.withD").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Rec.a()").contains("BeanUse.run"));
        assertTrue(ask(root, "used_by Rec.withA").contains("BeanUse.run"));
        assertFalse(ask(root, "used_by Rec.withB").contains("BeanUse.run"));
    }

    @Test
    void loggersTypesSingularNamesAndImplicitEnumMembersWork(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/More.java",
                "package p;\n"
                        + "import lombok.*;\n"
                        + "@Slf4j @Data class Logged { String x; }\n"
                        + "@Data @Log4j2 class Logged2 { String y; }\n"
                        + "@Log4j2 @ToString @EqualsAndHashCode class Plain { String z; }\n"
                        + "@SuperBuilder class Bag {\n"
                        + "  @Getter @Singular(\"item\") java.util.List<String> items;\n"
                        + "  @Singular(value = \"thing\") java.util.List<String> things;\n"
                        + "}\n"
                        + "enum Kind { A, B; }\n"
                        + "enum Forced {\n"
                        + "  A;\n"
                        + "  public static Forced[] values() { return new Forced[0]; }\n"
                        + "  public static Forced valueOf(String s) { return A; }\n"
                        + "}\n"
                        + "@Data class HasLog { static final Object log = null; String a; }\n");
        Fixtures.write(
                root,
                "p/MoreUse.java",
                "package p;\n"
                        + "class MoreUse {\n"
                        + "  void run(Logged l, Logged2 l2, Plain p) {\n"
                        + "    Logged.log.toString(); l.getX();\n"
                        + "    l2.getY();\n"
                        + "    p.equals(p); p.hashCode(); p.toString();\n"
                        + "    Bag.builder().item(\"a\").thing(\"b\").build();\n"
                        + "    Kind.values(); Kind.valueOf(\"A\");\n"
                        + "    Forced.values(); Forced.valueOf(\"A\");\n"
                        + "    HasLog.log.toString();\n"
                        + "  }\n"
                        + "}\n");
        assertTrue(ask(root, "used_by Logged.log").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Logged.getX()").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Logged2.getY()").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Plain.equals").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Plain.hashCode").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Plain.toString").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Bag.items").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Bag.things").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by BagBuilder.item").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by BagBuilder.thing").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Kind.values()").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Kind.valueOf(String)").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by Forced.values()").contains("MoreUse.run"));
        assertTrue(ask(root, "used_by HasLog.log").contains("MoreUse.run"));
    }
}
