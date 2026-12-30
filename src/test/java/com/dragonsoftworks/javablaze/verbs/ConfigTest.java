package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ConfigTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Props.java",
                "package p; @lombok.Data @ConfigurationProperties(prefix = \"halo\") public class"
                        + " Props { private String workDir; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use { Props props; String r() { return props.getWorkDir(); } }");
        Fixtures.write(
                root,
                "p/Plain.java",
                "package p; class Plain { @Value(\"${halo.cache:x}\") String c; String getC() {"
                        + " return c; } }");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "spring:\n"
                        + "  url: file:///${halo.work-dir}/db\n"
                        + "halo:\n"
                        + "  work-dir: ${user.home}/.halo\n");
        Fixtures.write(
                root, "src/main/resources/application-dev.properties", "halo.work-dir=/tmp/dev\n");
        Fixtures.write(root, "src/test/resources/application.yaml", "halo:\n  work-dir: test\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aGetterListsItsUsers(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by Props.getWorkDir"));
        assertTrue(out.contains("p/Use.java:1  Use.r()"), out);
    }

    @Test
    void searchListsTheFieldAndTheFileLinesOfAKey(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("search halo.work-dir"));
        assertTrue(out.startsWith("config ("), out);
        assertTrue(out.contains("Props.workDir"), out);
        assertTrue(
                out.contains("src/main/resources/application-dev.properties:1  halo.work-dir"),
                out);
        assertTrue(out.contains("src/main/resources/application.yaml:2"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:4"), out);
        assertTrue(!out.contains("src/test"), out);
    }

    @Test
    void aConfigKeyListsItsAccessorsUsersAndFileLines(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = FlatRows.of(ask.answer("used_by halo.work-dir"));
        assertTrue(out.contains("p/Use.java:1  Use.r()"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:4"), out);
        assertTrue(
                FlatRows.of(ask.answer("used_by halo.workDir")).contains("p/Use.java:1  Use.r()"));
        assertTrue(
                FlatRows.of(ask.answer("search halo.cache")).contains("Plain.c"),
                "value key binds the field");
        assertTrue(FlatRows.of(ask.answer("used_by no.such.key")).startsWith("Not found"));
    }

    @Test
    void aYamlListIndexKeyMatchesOnlyItsOwnEntry(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Rules.java",
                "package p;\n"
                        + "@ConfigurationProperties(prefix = \"app\")\n"
                        + "record Rules(Features features) {\n"
                        + "  record Features(java.util.List<Rule> rules) {}\n"
                        + "  record Rule(String code, String label) {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "app:\n"
                        + "  features:\n"
                        + "    rules:\n"
                        + "      - code: A\n"
                        + "        label: first\n"
                        + "      - code: B\n"
                        + "        label: second\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String zero = FlatRows.of(g.answer("used_by app.features.rules[0].code"));
        assertTrue(zero.contains("application.yaml:4"), zero);
        assertFalse(zero.contains("application.yaml:6"), zero);
        String one = FlatRows.of(g.answer("used_by app.features.rules[1].code"));
        assertTrue(one.contains("application.yaml:6"), one);
        assertFalse(one.contains("application.yaml:4"), one);
        String base = FlatRows.of(g.answer("used_by app.features.rules.code"));
        assertTrue(base.contains("Rules.Rule.code"), base);
        assertTrue(base.contains("application.yaml:4"), base);
        assertTrue(base.contains("application.yaml:6"), base);
        String search = FlatRows.of(g.answer("search app.features.*"));
        assertTrue(search.contains("app.features.rules.code -> Rules.Rule.code"), search);
        assertTrue(search.contains("application.yaml:4  app.features.rules[0].code"), search);
        assertTrue(search.contains("application.yaml:6  app.features.rules[1].code"), search);
    }

    @Test
    void aMavenFilteredYamlLineKeepsTheOtherKeys(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Plain.java",
                "package p; class Plain { @Value(\"${app.name}\") String n; String getN() { return"
                        + " n; } }");
        Fixtures.write(
                root,
                "src/main/resources/application.yml",
                "version: @project.version@\napp:\n  name: demo\n");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by app.name"));
        assertTrue(out.contains("src/main/resources/application.yml:3"), out);
    }

    @Test
    void aBomCommentAndContinuedPropertiesLineAreRead(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/resources/application.properties",
                "\uFEFFapp.name=first \\\n"
                        + "  second\n"
                        + "# comment\n"
                        + "! another comment\n"
                        + "#---\n"
                        + "app.url=http://${app.host}/x\n"
                        + "app.literal=one\\\\\n"
                        + "app.after=two\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String name = FlatRows.of(g.answer("used_by app.name"));
        assertTrue(name.contains("application.properties:1  app.name"), name);
        assertFalse(name.contains("application.properties:2"), name);
        assertTrue(FlatRows.of(g.answer("used_by app.host")).contains("application.properties:6"));
        assertTrue(
                FlatRows.of(g.answer("used_by app.literal")).contains("application.properties:7"));
        assertTrue(FlatRows.of(g.answer("used_by app.after")).contains("application.properties:8"));
    }

    @Test
    void yamlProfilesListsQuotedKeysAndMergesAreRead(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                """
                # profile defaults
                base: &base
                  host: localhost
                  port: 8080
                "app.name": quoted
                app:
                  <<: *base
                  list:
                    - one
                    - two
                  block: |
                    line one
                    line two
                  empty:
                ---
                spring:
                  profiles:
                    active: dev
                app:
                  name: dev
                ---
                ~
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String name = FlatRows.of(g.answer("used_by app.name"));
        assertTrue(name.contains("application.yaml:5  app.name"), name);
        assertTrue(name.contains("application.yaml:20  app.name"), name);
        String host = FlatRows.of(g.answer("used_by app.host"));
        assertTrue(host.contains("application.yaml:3  app.host"), host);
        assertFalse(host.contains("application.yaml:7"), host);
        assertTrue(
                FlatRows.of(g.answer("used_by app.port")).contains("application.yaml:4  app.port"));
        String zero = FlatRows.of(g.answer("used_by app.list[0]"));
        assertTrue(zero.contains("application.yaml:9  app.list[0]"), zero);
        assertFalse(zero.contains("application.yaml:10"), zero);
        assertTrue(FlatRows.of(g.answer("used_by app.list[1]")).contains("application.yaml:10"));
        assertTrue(FlatRows.of(g.answer("used_by app.block")).contains("application.yaml:11"));
        assertTrue(FlatRows.of(g.answer("used_by app.empty")).contains("application.yaml:14"));
        assertTrue(
                FlatRows.of(g.answer("used_by spring.profiles.active"))
                        .contains("application.yaml:18  spring.profiles.active"));
    }

    @Test
    void aFallbackYamlKeepsItsOrdinaryKeys(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/resources/application.yml",
                """
                version: @project.version@
                # comment

                app:
                  name: "hello # ${app.fromQuoted}"
                  plain: world # ${app.fromComment}
                  broken: "unclosed ${app.fromBroken}
                  deeper: demo
                    ignored: ${app.fromDeep}
                  desc: |
                    first: skipped
                    second: skipped
                  folded: >
                    folded: skipped
                  list:
                    - one
                    - two
                  next: kept
                \tignored: x
                ---
                app:
                  later: value
                ...
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(FlatRows.of(g.answer("used_by app.fromQuoted")).contains("application.yml:5"));
        assertTrue(
                FlatRows.of(g.answer("used_by app.fromComment"))
                        .startsWith("Not found: app.fromComment"));
        assertTrue(
                FlatRows.of(g.answer("used_by app.fromBroken"))
                        .startsWith("Not found: app.fromBroken"));
        assertTrue(
                FlatRows.of(g.answer("used_by app.fromDeep"))
                        .startsWith("Not found: app.fromDeep"));
        assertTrue(FlatRows.of(g.answer("used_by ignored")).startsWith("Not found: ignored"));
        assertTrue(FlatRows.of(g.answer("used_by app.name")).contains("application.yml:5"));
        assertTrue(FlatRows.of(g.answer("used_by app.plain")).contains("application.yml:6"));
        assertTrue(FlatRows.of(g.answer("used_by app.first")).startsWith("Not found: app.first"));
        assertTrue(FlatRows.of(g.answer("used_by app.folded")).startsWith("Not found: app.folded"));
        assertTrue(FlatRows.of(g.answer("used_by app.next")).contains("application.yml:18"));
        assertTrue(FlatRows.of(g.answer("used_by app.later")).contains("application.yml:22"));
    }

    private static Grammar nested(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Mail.java",
                "package p;\n"
                        + "@ConfigurationProperties(value = \"app.mail\", ignoreUnknownFields ="
                        + " false)\n"
                        + "record Mail(\n"
                        + "  String provider,\n"
                        + "  Bulk bulk,\n"
                        + "  java.util.List<Bulk> more) {\n"
                        + "  static final int MAX = 3;\n"
                        + "  record Bulk(int batchSize) {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Smtp.java",
                "package p;\n"
                        + "@ConditionalOnProperty(name = \"app.mail.provider\", havingValue ="
                        + " \"smtp\")\n"
                        + "class Smtp {\n"
                        + "  int size(Mail m) { return m.bulk().batchSize(); }\n"
                        + "  Smtp(@Value(\"${app.mail.host}\") String host) {}\n"
                        + "}\n");
        Fixtures.write(
                root, "src/main/resources/application.yaml", "app:\n  mail:\n    provider: smtp\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aKeyReachesRecordsNestedTypesConditionsAndParameters(@TempDir Path root) throws Exception {
        Grammar g = nested(root);
        String provider = FlatRows.of(g.answer("used_by app.mail.provider"));
        assertTrue(provider.contains("p/Mail.java:4  Mail.provider\n"), provider);
        assertTrue(provider.contains("  Smtp\n"), provider);
        String size = FlatRows.of(g.answer("used_by app.mail.bulk.batch-size"));
        assertTrue(size.contains("Mail.Bulk.batchSize"), size);
        assertTrue(size.contains("Smtp.size(Mail)"), size);
        assertTrue(
                FlatRows.of(g.answer("used_by app.mail.more[0].batch-size"))
                        .contains("Mail.Bulk.batchSize"));
        assertTrue(FlatRows.of(g.answer("used_by app.mail.host")).contains("Smtp.<init>"));
        assertTrue(FlatRows.of(g.answer("used_by app.mail.max")).startsWith("Not found"));
    }

    @Test
    void aMapValueTypeBindsItsFieldsUnderAnyMapKey(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/ShopProperties.java",
                "package p;\n"
                        + "@ConfigurationProperties(prefix = \"shop\")\n"
                        + "record ShopProperties(java.util.Map<String, ClientRule> clients) {\n"
                        + "  record ClientRule(int timeoutSeconds) {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/AppSettings.java",
                "package p;\n"
                        + "@ConfigurationProperties(prefix = \"acme\")\n"
                        + "record AppSettings(java.util.Map<String, Tenant> tenants) {\n"
                        + "  record Tenant(int maxUsers) {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "shop:\n"
                        + "  clients:\n"
                        + "    billing:\n"
                        + "      timeout-seconds: 3\n"
                        + "acme:\n"
                        + "  tenants:\n"
                        + "    gold:\n"
                        + "      max-users: 5\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String timeout = FlatRows.of(g.answer("used_by shop.clients.billing.timeout-seconds"));
        assertTrue(timeout.contains("ClientRule.timeoutSeconds"), timeout);
        String max = FlatRows.of(g.answer("used_by acme.tenants.gold.max-users"));
        assertTrue(max.contains("Tenant.maxUsers"), max);
    }

    @Test
    void aMapFieldBindsAnyKeyWhateverItsValueType(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/PlatformProps.java",
                "package p;\n"
                        + "@ConfigurationProperties(prefix = \"acme.platform\")\n"
                        + "record PlatformProps("
                        + " java.util.Map<String, String> labels,"
                        + " java.util.Map<String, java.util.List<String>> tags,"
                        + " java.util.Map<String, Integer> limits) {}\n");
        Fixtures.write(
                root,
                "p/BrokerProps.java",
                "package p;\n"
                    + "@ConfigurationProperties(prefix = \"acme.broker\")\n"
                    + "class BrokerProps {\n"
                    + "  private java.util.Map<String, String> headers;\n"
                    + "  public java.util.Map<String, String> getHeaders() { return headers; }\n"
                    + "  public void setHeaders(java.util.Map<String, String> headers) {"
                    + " this.headers = headers; }\n"
                    + "}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yml",
                "acme:\n"
                        + "  platform:\n"
                        + "    labels:\n"
                        + "      env: prod\n"
                        + "    tags:\n"
                        + "      pool:\n"
                        + "        - a\n"
                        + "    limits:\n"
                        + "      rate: 10\n"
                        + "  broker:\n"
                        + "    headers:\n"
                        + "      trace-id: abc\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String labels = FlatRows.of(g.answer("used_by acme.platform.labels.env"));
        assertTrue(labels.contains("PlatformProps.labels"), labels);
        assertTrue(labels.contains("application.yml:4"), labels);
        assertTrue(
                FlatRows.of(g.answer("used_by acme.platform.tags.pool"))
                        .contains("PlatformProps.tags"));
        assertTrue(
                FlatRows.of(g.answer("used_by acme.platform.limits.rate"))
                        .contains("PlatformProps.limits"));
        String headers = FlatRows.of(g.answer("used_by acme.broker.headers.trace-id"));
        assertTrue(headers.contains("BrokerProps.headers"), headers);
        assertTrue(headers.contains("application.yml:12"), headers);
    }

    @Test
    void aBeanMethodConfigurationPrefixBindsItsReturnTypeFields(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/GatewayConfig.java",
                "package p;\n"
                        + "class GatewayConfig {\n"
                        + "  @Bean\n"
                        + "  @ConfigurationProperties(prefix = \"acme.gateway\")\n"
                        + "  public GatewayProps gatewayProps() { return new GatewayProps(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/GatewayProps.java",
                "package p;\n"
                        + "class GatewayProps {\n"
                        + "  private int connectTimeoutMs;\n"
                        + "  private Retry retry;\n"
                        + "  public int getConnectTimeoutMs() { return connectTimeoutMs; }\n"
                        + "  public void setConnectTimeoutMs(int v) { connectTimeoutMs = v; }\n"
                        + "  public Retry getRetry() { return retry; }\n"
                        + "  public void setRetry(Retry v) { retry = v; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Retry.java",
                "package p;\n"
                        + "class Retry {\n"
                        + "  private int maxAttempts;\n"
                        + "  public int getMaxAttempts() { return maxAttempts; }\n"
                        + "  public void setMaxAttempts(int v) { maxAttempts = v; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yml",
                "acme:\n"
                        + "  gateway:\n"
                        + "    connect-timeout-ms: 1500\n"
                        + "    retry:\n"
                        + "      max-attempts: 3\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String timeout = FlatRows.of(g.answer("used_by acme.gateway.connect-timeout-ms"));
        assertTrue(timeout.contains("GatewayProps.connectTimeoutMs"), timeout);
        assertTrue(timeout.contains("application.yml:3"), timeout);
        String attempts = FlatRows.of(g.answer("used_by acme.gateway.retry.max-attempts"));
        assertTrue(attempts.contains("Retry.maxAttempts"), attempts);
        assertTrue(attempts.contains("application.yml:5"), attempts);
    }

    @Test
    void aValueFindsEveryPlaceholderInItsText(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Conf.java",
                "package p;\n"
                        + "import org.springframework.beans.factory.annotation.Value;\n"
                        + "class Conf {\n"
                        + "  @Value(\"#{'${app.x-y}'.split(',')}\") java.util.List<String> xs;\n"
                        + "  @Value(\"http://${app.host}/x\") String url;\n"
                        + "  @Value(\"${app.port:8080}\") int port;\n"
                        + "  @Value(\"${app.scheme}://${app.name}\") String site;\n"
                        + "}\n");
        Fixtures.write(
                root, "src/main/resources/application.properties", "app.x-y=a,b\napp.host=h\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(FlatRows.of(g.answer("used_by app.x-y")).contains("Conf.xs"));
        assertTrue(FlatRows.of(g.answer("used_by app.host")).contains("Conf.url"));
        assertTrue(FlatRows.of(g.answer("used_by app.port")).contains("Conf.port"));
        assertTrue(FlatRows.of(g.answer("used_by app.scheme")).contains("Conf.site"));
        assertTrue(FlatRows.of(g.answer("used_by app.name")).contains("Conf.site"));
    }

    @Test
    void aGlobFindsKeysAndAWrongKeyNamesNearOnes(@TempDir Path root) throws Exception {
        Grammar g = nested(root);
        String found = FlatRows.of(g.answer("search app.mail.p*"));
        assertTrue(found.contains("app.mail.provider -> Mail.provider"), found);
        assertTrue(found.contains("application.yaml:3  app.mail.provider"), found);
        String near = FlatRows.of(g.answer("used_by app.mail.providers"));
        assertTrue(
                near.contains(
                        "did you mean  src/main/resources/application.yaml:3  app.mail.provider"),
                near);
    }

    @Test
    void aMappingPathPlaceholderTakesTheMainConfigValueOrTheDefault(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/ItemController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                @RequestMapping("${acme.api.base:/api}")
                class ItemController {
                  @GetMapping("/ping") void ping() {}
                  @GetMapping("${other.path}") void other() {}
                }
                """);
        Fixtures.write(
                root,
                "src/main/java/shop/FallbackController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                @RequestMapping("${missing.base:/fallback}")
                class FallbackController {
                  @GetMapping("/x") void x() {}
                }
                """);
        Fixtures.write(
                root, "src/main/resources/application.yml", "acme:\n  api:\n    base: /api/v3\n");
        Fixtures.write(
                root,
                "src/main/resources/application-dev.yml",
                "acme:\n  api:\n    base: /wrong\n");
        Fixtures.write(
                root,
                "src/test/java/shop/ItemTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.servlet.MockMvc;
                class ItemTest {
                  MockMvc mvc;
                  @Test void pings() { mvc.perform(get("/api/v3/ping")); }
                }
                """);
        Fixtures.write(
                root,
                "web/package.json",
                "{\"name\": \"w\", \"dependencies\": {\"react\": \"18.0.0\"}}");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "export function ping() { return fetch('/api/v3/ping'); }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String entries = g.answer("entry_points");
        assertTrue(entries.contains("GET /api/v3/ping -> ItemController.ping"), entries);
        assertTrue(entries.contains("GET /fallback/x -> FallbackController.x"), entries);
        assertTrue(entries.contains("GET /api/v3/${other.path} -> ItemController.other"), entries);
        assertFalse(entries.contains("${acme.api.base"), entries);
        assertFalse(entries.contains("/wrong/ping"), entries);
        String route = g.answer("used_by GET /api/v3/ping");
        assertTrue(route.contains("ItemController.ping"), route);
        String tests = g.answer("tests GET /api/v3/ping");
        assertTrue(tests.contains("src/test/java/shop/ItemTest.java:6  pings"), tests);
        assertTrue(route.contains("web/src/api.ts:1"), route);
        String key = FlatRows.of(g.answer("used_by acme.api.base"));
        assertTrue(key.contains("ItemController"), key);
    }

    @Test
    void aMappingPathPlaceholderTakesTheValueOfItsOwnModule(@TempDir Path root) throws Exception {
        for (String m : new String[] {"billing", "stock"}) {
            Fixtures.write(
                    root,
                    m + "/src/main/java/" + m + "/Api.java",
                    "package "
                            + m
                            + ";\n"
                            + "import org.springframework.web.bind.annotation.*;\n"
                            + "@RestController @RequestMapping(\"${api.base:/none}\")\n"
                            + "class Api { @GetMapping(\"/x\") void "
                            + m
                            + "() {} }\n");
            Fixtures.write(
                    root,
                    m + "/src/main/resources/application.properties",
                    "api.base=/" + m + "\n");
        }
        Fixtures.write(
                root,
                "shared/src/main/java/shared/Api.java",
                "package shared;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController @RequestMapping(\"${api.base:/none}\")\n"
                        + "class Api { @GetMapping(\"/x\") void shared() {} }\n");
        String entries = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(entries.contains("GET /billing/x -> Api.billing"), entries);
        assertTrue(entries.contains("GET /stock/x -> Api.stock"), entries);
        assertTrue(entries.contains("GET /none/x -> Api.shared"), entries);
    }
}
