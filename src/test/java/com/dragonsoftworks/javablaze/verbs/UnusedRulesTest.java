package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Every rule that leaves a declaration out of {@code unused}, one light case per rule. */
class UnusedRulesTest {

    private record RuleCase(
            String rule, Map<String, String> files, List<String> absent, List<String> present) {}

    private static Map<String, String> files(String... pairs) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put(pairs[i], pairs[i + 1]);
        }
        return out;
    }

    private static Map<String, String> java(String type, String body) {
        return files(
                "src/main/java/p/" + type + ".java",
                "package p;\n" + body,
                "src/main/java/p/Use.java",
                "package p; @Entity class Use { " + type + " ref; }");
    }

    private static RuleCase rule(
            String rule, Map<String, String> files, String[] absent, String... present) {
        return new RuleCase(rule, files, List.of(absent), List.of(present));
    }

    private static List<RuleCase> table() {
        List<RuleCase> t = new ArrayList<>();
        t.addAll(beanAndAnnotationRules());
        t.addAll(frameworkRules());
        t.addAll(overrideAndLifetimeRules());
        t.addAll(serialisedAndRouteRules());
        t.addAll(genericRouteRules());
        t.addAll(routeNestedTypeRules());
        t.addAll(interfaceRules());
        t.addAll(generatedAndUnresolvedRules());
        t.addAll(textNameRules());
        t.addAll(resourceRules());
        t.addAll(typeAndConstructorRules());
        return t;
    }

    private static List<RuleCase> beanAndAnnotationRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "bean",
                        files(
                                "src/main/java/p/Bean.java",
                                "package p; @Service class Bean { void idle() {} }"),
                        new String[] {"Bean"}));
        t.add(
                rule(
                        "annotated member",
                        java(
                                "Annotated",
                                "class Annotated { @SomeThing void hidden() {} void shown() {} }"),
                        new String[] {"Annotated.hidden()"},
                        "Annotated.shown()"));
        t.add(
                rule(
                        "allowed annotations",
                        java(
                                "Allowed",
                                "class Allowed {\n"
                                        + "  @Deprecated void a() {}\n"
                                        + "  @SuppressWarnings(\"x\") void b() {}\n"
                                        + "  @Nullable String c() { return null; }\n"
                                        + "  @NonNull String d() { return \"\"; }\n"
                                        + "  @SafeVarargs void e(String... s) {}\n"
                                        + "}"),
                        new String[] {},
                        "Allowed.a()",
                        "Allowed.b()",
                        "Allowed.c()",
                        "Allowed.d()",
                        "Allowed.e(String...)"));
        return t;
    }

    private static List<RuleCase> frameworkRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "framework members",
                        files(
                                "src/main/java/p/Entity.java",
                                "package p; @Entity class Entity {\n"
                                        + "  int hidden; int getHidden() { return hidden; }\n"
                                        + "  void act() {}\n"
                                        + "}"),
                        new String[] {"Entity.hidden", "Entity.getHidden()", "Entity.act()"}));
        t.add(
                rule(
                        "framework nested type",
                        files(
                                "src/main/java/p/Props.java",
                                "package p; @ConfigurationProperties(\"x\") class Props {\n"
                                        + "  record Inner(String a) { Inner { } void act() {} }\n"
                                        + "}"),
                        new String[] {"Props.Inner", "Props.Inner.act()"}));
        t.add(
                rule(
                        "framework config member type",
                        files(
                                "src/main/java/p/ConfigProps.java",
                                "package p; @ConfigurationProperties(\"x\") record"
                                        + " ConfigProps(java.util.List<Item> items) {}",
                                "src/main/java/p/Item.java",
                                "package p; record Item(String name) { public Item { } void"
                                        + " parked() {} }"),
                        new String[] {"Item.<init>(String)", "Item.parked()"}));
        t.add(
                rule(
                        "framework MapStruct",
                        files(
                                "src/main/java/p/Mapping.java",
                                "package p; @Mapper interface Mapping { void map(); }"),
                        new String[] {"Mapping"}));
        t.add(
                rule(
                        "framework JSON record",
                        files(
                                "src/main/java/p/JsonDto.java",
                                "package p; @JsonIgnoreProperties(ignoreUnknown = true) record"
                                        + " JsonDto(int x) {}"),
                        new String[] {"JsonDto"}));
        return t;
    }

    private static List<RuleCase> overrideAndLifetimeRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "override and implementation",
                        files(
                                "src/main/java/p/I.java",
                                "package p; interface I { void go(); }",
                                "src/main/java/p/Impl.java",
                                "package p; class Impl implements I { public void go() {} void"
                                        + " helper() {} }",
                                "src/main/java/p/Use.java",
                                "package p; class Use { Impl ref; }"),
                        new String[] {"Impl.go()", "I.go()"},
                        "Impl.helper()"));
        t.add(
                rule(
                        "library override",
                        java(
                                "Job",
                                "class Job implements Runnable { public void run() {} void side()"
                                        + " {} }"),
                        new String[] {"Job.run()"},
                        "Job.side()"));
        t.add(
                rule(
                        "main",
                        java(
                                "App",
                                "class App { public static void main(String[] a) {} void parked()"
                                        + " {} }"),
                        new String[] {"App.main(String[])"},
                        "App.parked()"));
        t.add(
                rule(
                        "enum constants",
                        java("Mode", "enum Mode { A, B; void parked() {} }"),
                        new String[] {"Mode.A", "Mode.B"},
                        "Mode.parked()"));
        t.add(
                rule(
                        "record components",
                        java("Pt", "record Pt(int x, int y) { void parked() {} }"),
                        new String[] {"Pt.x", "Pt.y"},
                        "Pt.parked()"));
        return t;
    }

    private static List<RuleCase> serialisedAndRouteRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "serialised accessors and fields",
                        java(
                                "Ser",
                                "class Ser implements Serializable {\n"
                                        + "  int value;\n"
                                        + "  int getValue() { return value; }\n"
                                        + "  void setValue(int v) { value = v; }\n"
                                        + "  void parked() {}\n"
                                        + "}"),
                        new String[] {"Ser.value", "Ser.getValue()", "Ser.setValue(int)"},
                        "Ser.parked()"));
        t.add(
                rule(
                        "route request and response",
                        files(
                                "src/main/java/p/Ctl.java",
                                "package p;\n"
                                    + "import org.springframework.web.bind.annotation.*;\n"
                                    + "@RestController class Ctl {\n"
                                    + "  @GetMapping(\"/x\") Resp get(Body b) { return null; }\n"
                                    + "}",
                                "src/main/java/p/Body.java",
                                "package p; class Body { int code; int getCode() { return code; }"
                                        + " void parked() {} }",
                                "src/main/java/p/Resp.java",
                                "package p; class Resp { int size; int getSize() { return size; }"
                                        + " void parked() {} }"),
                        new String[] {"Body.code", "Body.getCode()", "Resp.size", "Resp.getSize()"},
                        "Body.parked()",
                        "Resp.parked()"));
        t.add(
                rule(
                        "private no-arg constructor",
                        java("Priv", "class Priv { private Priv() {} void parked() {} }"),
                        new String[] {"Priv.<init>()"},
                        "Priv.parked()"));
        t.add(
                rule(
                        "utility constructor",
                        files(
                                "src/main/java/p/Util.java",
                                "package p; class Util { private Util(int x) {} static int f() {"
                                        + " return 1; } }",
                                "src/main/java/p/Use.java",
                                "package p; class Use { int n = Util.f(); }"),
                        new String[] {"Util.<init>(int)"}));
        return t;
    }

    private static List<RuleCase> genericRouteRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "generic base controller response",
                        files(
                                "src/main/java/p/BaseController.java",
                                "package p;\n"
                                        + "import"
                                        + " org.springframework.web.bind.annotation.*;\n"
                                        + "abstract class BaseController<T, ID> {\n"
                                        + "  @GetMapping public java.util.List<T> list() {"
                                        + " return null; }\n"
                                        + "}",
                                "src/main/java/p/ProductController.java",
                                "package p;\n"
                                        + "import"
                                        + " org.springframework.web.bind.annotation.*;\n"
                                        + "@RestController @RequestMapping(\"/api/products\")\n"
                                        + "class ProductController extends"
                                        + " BaseController<Product, Long> {}",
                                "src/main/java/p/Product.java",
                                "package p; class Product {\n"
                                        + "  String name;\n"
                                        + "  String getName() { return name; }\n"
                                        + "  void setName(String n) { name = n; }\n"
                                        + "  void parked() {}\n"
                                        + "}",
                                "src/main/java/p/Use.java",
                                "package p; @Entity class Use { Product ref; }"),
                        new String[] {
                            "Product.name", "Product.getName()", "Product.setName(String)"
                        },
                        "Product.parked()"));
        return t;
    }

    private static List<RuleCase> routeNestedTypeRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "route types hold other route types",
                        files(
                                "src/main/java/p/Ctl.java",
                                "package p;\n"
                                        + "import org.springframework.web.bind.annotation.*;\n"
                                        + "@RestController class Ctl {\n"
                                        + "  @GetMapping(\"/x\") OrderDto get() { return null; }\n"
                                        + "}",
                                "src/main/java/p/OrderDto.java",
                                "package p; class OrderDto { AddressDto address;"
                                        + " AddressDto getAddress() { return address; } }",
                                "src/main/java/p/AddressDto.java",
                                "package p; class AddressDto { CountryDto country; String city;"
                                        + " String getCity() { return city; }"
                                        + " void setCity(String c) { city = c; }"
                                        + " CountryDto getCountry() { return country; }"
                                        + " void parked() {} }",
                                "src/main/java/p/CountryDto.java",
                                "package p; class CountryDto { AddressDto address; String code;"
                                        + " String getCode() { return code; }"
                                        + " void setCode(String c) { code = c; }"
                                        + " void parked() {} }"),
                        new String[] {
                            "AddressDto.city",
                            "AddressDto.getCity()",
                            "AddressDto.setCity(String)",
                            "AddressDto.getCountry()",
                            "CountryDto.address",
                            "CountryDto.code",
                            "CountryDto.getCode()",
                            "CountryDto.setCode(String)"
                        },
                        "AddressDto.parked()",
                        "CountryDto.parked()"));
        return t;
    }

    private static List<RuleCase> interfaceRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "serialVersionUID",
                        java(
                                "Uid",
                                "class Uid implements Serializable {\n"
                                        + "  private static final long serialVersionUID = 1L;\n"
                                        + "  void parked() {}\n"
                                        + "}"),
                        new String[] {"serialVersionUID"},
                        "Uid.parked()"));
        t.add(
                rule(
                        "interface methods made elsewhere",
                        java(
                                "Projection",
                                "interface Projection { String getName();"
                                        + " static void parked() {} }"),
                        new String[] {"Projection.getName()"},
                        "Projection.parked()"));
        t.add(
                rule(
                        "a type with a main method",
                        files(
                                "src/main/java/p/App.java",
                                "package p; class App { public static void main(String[] a) {}"
                                        + " void parked() {} }"),
                        new String[] {"  App\n", "App.main(String[])"},
                        "App.parked()"));
        t.add(
                rule(
                        "what a mapper reads",
                        files(
                                "src/main/java/p/Mapping.java",
                                "package p; @Mapper interface Mapping { Object map(Source s); }",
                                "src/main/java/p/Source.java",
                                "package p; class Source { String getName() { return null; } }"),
                        new String[] {"Source.getName()"}));
        return t;
    }

    private static List<RuleCase> generatedAndUnresolvedRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "generated code",
                        files(
                                "build/generated/src/main/java/p/Gen.java",
                                "package p; class Gen { void parked() {} }"),
                        new String[] {"Gen"}));
        t.add(
                rule(
                        "unresolved call name",
                        files(
                                "src/main/java/p/Target.java",
                                "package p; class Target { void mystery() {} void parked() {} }",
                                "src/main/java/p/Caller.java",
                                "package p; class Caller { void f(Object o) { o.mystery(); } }",
                                "src/main/java/p/Use.java",
                                "package p; class Use { Target ref; }"),
                        new String[] {"Target.mystery()"},
                        "Target.parked()"));
        return t;
    }

    private static List<RuleCase> textNameRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "method reference name",
                        files(
                                "src/main/java/p/Target.java",
                                "package p; class Target { void run() {} void parked() {} }",
                                "src/main/java/p/Other.java",
                                "package p; class Other { void run() {} }",
                                "src/main/java/p/Caller.java",
                                "package p; class Caller { Runnable r = new Other()::run; }",
                                "src/main/java/p/Use.java",
                                "package p; class Use { Target ref; }"),
                        new String[] {"Target.run()"},
                        "Target.parked()"));
        t.add(
                rule(
                        "string literal name",
                        files(
                                "src/main/java/p/Target.java",
                                "package p; class Target { void secret() {} void parked() {} }",
                                "src/main/java/p/Caller.java",
                                "package p; class Caller { String s = \"call secret soon\"; }",
                                "src/main/java/p/Use.java",
                                "package p; class Use { Target ref; }"),
                        new String[] {"Target.secret()"},
                        "Target.parked()"));
        t.add(
                rule(
                        "template name",
                        files(
                                "src/main/java/p/Target.java",
                                "package p; class Target { void secret() {} void parked() {} }",
                                "src/main/java/p/Use.java",
                                "package p; class Use { Target ref; }",
                                "web/package.json",
                                "{\"name\":\"w\"}",
                                "web/src/page.ts",
                                "export const s = `secret`;"),
                        new String[] {"Target.secret()"},
                        "Target.parked()"));
        return t;
    }

    private static List<RuleCase> resourceRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "xml yml properties html sql resources",
                        files(
                                "src/main/java/p/Target.java",
                                "package p; class Target {\n"
                                        + "  void inXml() {} void inYml() {} void inProps() {}\n"
                                        + "  void inHtml() {} void inSql() {} void inScript() {}\n"
                                        + "  void parked() {}\n"
                                        + "}",
                                "src/main/java/p/Use.java",
                                "package p; class Use { Target ref; }",
                                "src/main/resources/map.xml",
                                "<x>inXml</x>",
                                "src/main/resources/app.yml",
                                "name: inYml",
                                "src/main/resources/app.properties",
                                "key=inProps",
                                "src/main/resources/tpl.html",
                                "<p>inHtml</p>",
                                "src/main/resources/schema.sql",
                                "select inSql;",
                                "bin/secret-tool",
                                "#!/bin/sh\necho inScript"),
                        new String[] {
                            "Target.inXml()",
                            "Target.inYml()",
                            "Target.inProps()",
                            "Target.inHtml()",
                            "Target.inSql()",
                            "Target.inScript()"
                        },
                        "Target.parked()"));
        t.add(
                rule(
                        "META-INF resource name",
                        files(
                                "src/main/java/p/ClassInFactories.java",
                                "package p; class ClassInFactories { void parked() {} }",
                                "src/main/resources/META-INF/spring.factories",
                                "x=p.ClassInFactories"),
                        new String[] {"ClassInFactories"}));
        t.add(
                rule(
                        "package-info and test-like path",
                        files(
                                "src/main/java/p/package-info.java",
                                "@Deprecated package p;",
                                "presets/PresetTest.java",
                                "package p; class PresetTest { void parked() {} }"),
                        new String[] {"package-info", "PresetTest"}));
        return t;
    }

    private static List<RuleCase> typeAndConstructorRules() {
        List<RuleCase> t = new ArrayList<>();
        t.add(
                rule(
                        "unused type hides its members",
                        files(
                                "src/main/java/p/Lone.java",
                                "package p; class Lone { int field; void member() {} }"),
                        new String[] {"Lone.field", "Lone.member()"},
                        "p/Lone.java:1  Lone"));
        t.add(
                rule(
                        "constructor overload with a function argument",
                        files(
                                "src/main/java/p/P.java",
                                "package p; class P { P(String s) {} P(Runnable r) {} }",
                                "src/main/java/p/Main.java",
                                "package p; @Entity class Main { void init() { P p = new P(\"x\");"
                                        + " } }",
                                "src/test/java/p/PTest.java",
                                "package p; class PTest { void init() { P p = new P(() ->"
                                        + " System.out.println()); } }"),
                        new String[] {"P.<init>(Runnable)"}));
        return t;
    }

    @Test
    void eachRuleHolds(@TempDir Path root) throws Exception {
        int n = 0;
        for (RuleCase c : table()) {
            n++;
            Path dir = root.resolve("case" + n);
            for (Map.Entry<String, String> e : c.files().entrySet()) {
                Fixtures.write(dir, e.getKey(), e.getValue());
            }
            Grammar g = new Grammar(SourceIndex.build(dir, 1));
            String out = g.answer("unused");
            for (String absent : c.absent()) {
                assertFalse(out.contains(absent), c.rule() + ": unexpected " + absent + "\n" + out);
            }
            for (String present : c.present()) {
                assertTrue(out.contains(present), c.rule() + ": missing " + present + "\n" + out);
            }
        }
        assertTrue(n >= 20, "rule table is too small: " + n);
    }
}
