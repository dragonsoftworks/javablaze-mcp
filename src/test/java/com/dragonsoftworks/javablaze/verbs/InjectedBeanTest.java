package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Which bean Spring injects, asked with calls and with used_by. */
class InjectedBeanTest {

    /** One file per source, each with its package. */
    private static Grammar beans(Path root, String... sources) throws Exception {
        for (int i = 0; i < sources.length; i++) {
            Fixtures.write(root, "p/F" + i + ".java", "package p; " + sources[i]);
        }
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** Whether the user's method reaches the method: both questions have to say the same. */
    private static boolean reaches(Grammar g, String user, String bean) {
        String calls = g.answer("calls " + user);
        String usedBy = g.answer("used_by " + bean);
        assertEquals(calls.contains(bean + "("), usedBy.contains(user + "("), calls + usedBy);
        return calls.contains(bean + "(");
    }

    private static final String CACHE = "interface Cache { void read(); }";

    private static String cache(String annotations, String name) {
        return annotations + " class " + name + " implements Cache { public void read() {} }";
    }

    @Test
    void anAnnotationThatCarriesAQualifierPicksTheBeanThatHasIt(@TempDir Path root)
            throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "@Qualifier @interface Fast {}",
                        "@Qualifier @interface Durable {}",
                        cache("@Component @Fast", "Memory"),
                        cache("@Component @Durable", "Disk"),
                        "@Service class Reader {\n"
                                + "  private final Cache a;\n"
                                + "  private final Cache b;\n"
                                + "  @Autowired @Durable Cache c;\n"
                                + "  Reader(@Fast Cache fast, @Durable Cache durable) {"
                                + " this.a = fast; this.b = Objects.requireNonNull(durable); }\n"
                                + "  void fast() { a.read(); }\n"
                                + "  void durable() { b.read(); }\n"
                                + "  void field() { c.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.fast", "Memory.read"));
        assertFalse(reaches(g, "Reader.fast", "Disk.read"));
        assertFalse(reaches(g, "Reader.durable", "Memory.read"));
        assertTrue(reaches(g, "Reader.durable", "Disk.read"));
        assertFalse(reaches(g, "Reader.field", "Memory.read"));
        assertTrue(reaches(g, "Reader.field", "Disk.read"));
    }

    @Test
    void theValuesOfAQualifierTellBeansOfOneAnnotationApart(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "enum Kind { HOT, COLD }",
                        "@Qualifier @interface Tier { Kind kind(); String zone(); }",
                        "@Qualifier(\"nightly\") @interface Nightly {}",
                        "class Made implements Cache { public void read() {} }",
                        "class Slow implements Cache { public void read() {} }",
                        "class Night implements Cache { public void read() {} }",
                        "@Configuration class Config {\n"
                                + "  @Bean @Tier(kind = Kind.HOT, zone = \"eu\") Cache made() {"
                                + " return new Made(); }\n"
                                + "  @Bean @Tier(kind = Kind.COLD, zone = \"eu\") Cache slow() {"
                                + " return new Slow(); }\n"
                                + "  @Bean(\"nightly\") Cache night() { return new Night(); }\n"
                                + "}",
                        "@Service class Reader {\n"
                                + "  @Autowired @Tier(kind = Kind.HOT, zone = \"eu\") Cache hot;\n"
                                + "  @Autowired @Tier(kind = Kind.COLD, zone = Zones.EU)"
                                + " Cache cold;\n"
                                + "  @Autowired @Nightly Cache nightly;\n"
                                + "  void hot() { hot.read(); }\n"
                                + "  void cold() { cold.read(); }\n"
                                + "  void nightly() { nightly.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.hot", "Made.read"));
        assertFalse(reaches(g, "Reader.hot", "Slow.read"));
        assertFalse(reaches(g, "Reader.hot", "Night.read"));
        // a value that is not known leaves every bean
        assertTrue(reaches(g, "Reader.cold", "Slow.read"));
        assertTrue(reaches(g, "Reader.cold", "Made.read"));
        assertTrue(reaches(g, "Reader.nightly", "Night.read"));
        assertFalse(reaches(g, "Reader.nightly", "Made.read"));
    }

    @Test
    void theQualifierGoesBeforeThePrimaryBean(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "@Qualifier @interface Fast {}",
                        cache("@Component @Fast", "Memory"),
                        cache("@Component @Primary", "Disk"),
                        "@Service class Reader {\n"
                                + "  @Autowired @Fast Cache fast;\n"
                                + "  @Autowired Cache plain;\n"
                                + "  @Autowired @Qualifier(Names.FAST) Cache named;\n"
                                + "  void fast() { fast.read(); }\n"
                                + "  void plain() { plain.read(); }\n"
                                + "  void named() { named.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.fast", "Memory.read"));
        assertFalse(reaches(g, "Reader.fast", "Disk.read"));
        assertFalse(reaches(g, "Reader.plain", "Memory.read"));
        assertTrue(reaches(g, "Reader.plain", "Disk.read"));
        assertTrue(reaches(g, "Reader.named", "Memory.read"));
    }

    @Test
    void aPrimaryBeanThatWrapsAnotherIsNotGivenItself(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        cache("@Component", "Disk"),
                        "@Primary @Component class Counted implements Cache {\n"
                                + "  private final Cache next;\n"
                                + "  Counted(Cache next) { this.next = next; }\n"
                                + "  public void read() { next.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Counted.read", "Disk.read"));
    }

    /** Two caches without a primary one, and a reader that is given one. */
    private static Grammar twoCaches(Path root, String memory, String disk, String reader)
            throws Exception {
        return beans(root, CACHE, cache(memory, "Memory"), cache(disk, "Disk"), reader);
    }

    private static final String BY_NAME =
            "@Service class Reader {\n"
                    + "  private final Cache cache;\n"
                    + "  Reader(Cache fast) { this.cache = fast; }\n"
                    + "  void go() { cache.read(); }\n"
                    + "}";

    @Test
    void theNameOfAParameterPicksTheBeanOfThatName(@TempDir Path root) throws Exception {
        Grammar g =
                twoCaches(root, "@Component(\"fast\")", "@Component(value = \"slow\")", BY_NAME);
        assertTrue(reaches(g, "Reader.go", "Memory.read"));
        assertFalse(reaches(g, "Reader.go", "Disk.read"));
    }

    @Test
    void aBeanWithoutAWrittenNameIsNamedByItsClassOrMethod(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        cache("@Component", "Memory"),
                        cache("", "Disk"),
                        "@Configuration class Config {"
                                + " @Bean Cache slow() { return new Disk(); } }",
                        "@Service class Reader {\n"
                                + "  @Autowired Cache memory;\n"
                                + "  @Autowired Cache slow;\n"
                                + "  @Autowired Cache disk;\n"
                                + "  void memory() { memory.read(); }\n"
                                + "  void slow() { slow.read(); }\n"
                                + "  void disk() { disk.read(); }\n"
                                + "}",
                        "@Service @RequiredArgsConstructor class Copied {\n"
                                + "  private final Cache memory;\n"
                                + "  void copied() { memory.read(); }\n"
                                + "}",
                        "@Service record Kept(Cache memory) {\n"
                                + "  void kept() { memory.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.memory", "Memory.read"));
        assertFalse(reaches(g, "Reader.memory", "Disk.read"));
        assertFalse(reaches(g, "Reader.slow", "Memory.read"));
        assertTrue(reaches(g, "Reader.slow", "Disk.read"));
        // no bean has the name
        assertTrue(reaches(g, "Reader.disk", "Memory.read"));
        assertTrue(reaches(g, "Reader.disk", "Disk.read"));
        assertFalse(reaches(g, "Copied.copied", "Disk.read"));
        assertTrue(reaches(g, "Copied.copied", "Memory.read"));
        assertFalse(reaches(g, "Kept.kept", "Disk.read"));
        assertTrue(reaches(g, "Kept.kept", "Memory.read"));
    }

    @Test
    void thePrimaryBeanGoesBeforeTheOneOfTheName(@TempDir Path root) throws Exception {
        Grammar g = twoCaches(root, "@Component(\"fast\")", "@Component @Primary", BY_NAME);
        assertFalse(reaches(g, "Reader.go", "Memory.read"));
        assertTrue(reaches(g, "Reader.go", "Disk.read"));
    }

    @Test
    void aResourceWithoutANameTakesTheBeanOfTheField(@TempDir Path root) throws Exception {
        Grammar g =
                twoCaches(
                        root,
                        "@Component(\"fast\")",
                        "@Component @Primary",
                        "@Service class Reader { @Resource Cache fast;"
                                + " void go() { fast.read(); } }");
        assertTrue(reaches(g, "Reader.go", "Memory.read"));
        assertFalse(reaches(g, "Reader.go", "Disk.read"));
    }

    /** Both caches stay when it is open which bean the name picks. */
    private static void assertOpen(Grammar g) {
        assertTrue(reaches(g, "Reader.go", "Memory.read"));
        assertTrue(reaches(g, "Reader.go", "Disk.read"));
    }

    @Test
    void aConditionalBeanOfTheNameLeavesTheOthers(@TempDir Path root) throws Exception {
        assertOpen(
                twoCaches(
                        root,
                        "@Component(\"fast\") @Profile(\"prod\")",
                        "@Component(\"slow\")",
                        BY_NAME));
    }

    @Test
    void aBeanWithAPriorityMayGoBeforeTheOneOfTheName(@TempDir Path root) throws Exception {
        assertOpen(twoCaches(root, "@Component(\"fast\")", "@Component @Priority(1)", BY_NAME));
    }

    @Test
    void aBeanThatIsNoCandidateIsNotPickedByItsName(@TempDir Path root) throws Exception {
        assertOpen(
                beans(
                        root,
                        CACHE,
                        cache("", "Memory"),
                        cache("@Component", "Disk"),
                        "@Configuration class Config {\n"
                                + "  @Bean(autowireCandidate = false) Cache fast() {"
                                + " return new Memory(); }\n"
                                + "}",
                        BY_NAME));
    }

    @Test
    void aFieldThatSpringMayNotFillIsNotPickedByName(@TempDir Path root) throws Exception {
        assertOpen(
                twoCaches(
                        root,
                        "@Component(\"fast\")",
                        "@Component(\"slow\")",
                        "class Reader {\n"
                                + "  private final Cache fast;\n"
                                + "  Reader(Cache fast) { this.fast = fast; }\n"
                                + "  void go() { fast.read(); }\n"
                                + "}"));
    }

    @Test
    void aSecondConstructorLeavesOpenWhichNameIsAskedFor(@TempDir Path root) throws Exception {
        assertOpen(
                twoCaches(
                        root,
                        "@Component(\"fast\")",
                        "@Component(\"slow\")",
                        "@Service class Reader {\n"
                                + "  private Cache cache;\n"
                                + "  Reader() {}\n"
                                + "  Reader(Cache fast) { this.cache = fast; }\n"
                                + "  void go() { cache.read(); }\n"
                                + "}"));
    }

    @Test
    void aFieldOfATypeVariableIsNotGivenABeanOfAnotherType(@TempDir Path root) throws Exception {
        assertOpen(
                beans(
                        root,
                        CACHE,
                        cache("@Component", "Memory"),
                        cache("@Component", "Disk"),
                        "@Component(\"store\") class Store {}",
                        "abstract class Reader<T extends Cache> {\n"
                                + "  @Autowired T store;\n"
                                + "  void go() { store.read(); }\n"
                                + "}"));
    }

    @Test
    void theOnlyBeanThatFitsIsTheBeanWhateverItsName(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        cache("@Component(\"memory\")", "Memory"),
                        cache("", "Manual"),
                        "@Service class Reader {\n"
                                + "  @Autowired Cache cache;\n"
                                + "  void go() { cache.read(); }\n"
                                + "}",
                        "@Service class Built {\n"
                                + "  private final Cache other;\n"
                                + "  Built(Cache other) { this.other = other; }\n"
                                + "  void go() { other.read(); }\n"
                                + "}",
                        "class Plain {\n"
                                + "  private final Cache given;\n"
                                + "  Plain(Cache given) { this.given = given; }\n"
                                + "  void go() { given.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.go", "Memory.read"));
        assertFalse(reaches(g, "Reader.go", "Manual.read"));
        assertFalse(reaches(g, "Built.go", "Manual.read"));
        // whoever makes a class that is no bean gives it any of them
        assertTrue(reaches(g, "Plain.go", "Manual.read"));
    }

    @Test
    void aFieldOfATestMayHoldAFakeOfTheTests(@TempDir Path root) throws Exception {
        String head = "package p; import org.springframework.beans.factory.annotation.Autowired;\n";
        Fixtures.write(
                root,
                "src/main/java/p/Store.java",
                "package p; public interface Store { void put(); }");
        Fixtures.write(
                root,
                "src/main/java/p/DiskStore.java",
                "package p; import org.springframework.stereotype.Component;\n"
                        + "@Component class DiskStore implements Store { public void put() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Saver.java",
                head
                        + "@org.springframework.stereotype.Service class Saver {\n"
                        + "  @Autowired Store store;\n"
                        + "  void save() { store.put(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/test/java/p/FakeStore.java",
                "package p; class FakeStore implements Store { public void put() {} }");
        Fixtures.write(
                root,
                "src/test/java/p/SaverTest.java",
                head
                        + "@org.springframework.context.annotation.Import(FakeStore.class)\n"
                        + "class SaverTest {\n"
                        + "  @Autowired Store store;\n"
                        + "  @org.junit.jupiter.api.Test void saves() { store.put(); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String fake = g.answer("used_by FakeStore.put");
        assertTrue(fake.contains("SaverTest.saves"), fake);
        assertFalse(fake.contains("Saver.save()"), fake);
        String real = g.answer("used_by DiskStore.put");
        assertTrue(real.contains("Saver.save()"), real);
        assertTrue(real.contains("SaverTest"), real);
    }

    @Test
    void aMemberThatIsLeftOutHasItsDefault(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "enum Kind { HOT, COLD }",
                        "@Qualifier @interface Tier { Kind kind() default Kind.HOT;"
                                + " String zone() default \"eu\"; String[] tags() default {}; }",
                        cache("@Component @Tier(kind = Kind.HOT)", "Memory"),
                        cache("@Component @Tier(kind = Kind.HOT, zone = \"us\")", "Disk"),
                        cache("@Component @Tier(kind = Kind.COLD, tags = \"a\")", "Tape"),
                        "@Service class Reader {\n"
                            + "  @Autowired @Tier(kind = Kind.HOT, zone = \"eu\") Cache hot;\n"
                            + "  @Autowired @Tier(zone = \"us\") Cache far;\n"
                            + "  @Autowired @Tier(kind = Kind.COLD, tags = {\"a\"}) Cache cold;\n"
                            + "  void hot() { hot.read(); }\n"
                            + "  void far() { far.read(); }\n"
                            + "  void cold() { cold.read(); }\n"
                            + "}");
        assertTrue(reaches(g, "Reader.hot", "Memory.read"));
        assertFalse(reaches(g, "Reader.hot", "Disk.read"));
        assertFalse(reaches(g, "Reader.hot", "Tape.read"));
        assertTrue(reaches(g, "Reader.far", "Disk.read"));
        assertFalse(reaches(g, "Reader.far", "Memory.read"));
        assertTrue(reaches(g, "Reader.cold", "Tape.read"));
        assertFalse(reaches(g, "Reader.cold", "Memory.read"));
    }
}
