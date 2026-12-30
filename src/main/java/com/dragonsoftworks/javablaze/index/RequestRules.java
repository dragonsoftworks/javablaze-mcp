package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.TestValues.Piece;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Reads one call of a test as a request, by a table of rules per library. */
record RequestRules(
        Map<Site, List<ArgExpr>> args,
        TestConsts consts,
        ReceiverTyping typing,
        Predicate<Site> helper) {

    /** The name RestAssured's base path is kept under among the constants of a class. */
    static final String BASE_PATH = "RestAssured.basePath";

    private static final String ASSURED = "RestAssured";

    private static final Set<String> CHAIN_STARTS = Set.of("given", "when", "with", "expect");

    /** A request as written: the method that holds it, its path, its verb and its line. */
    record Raw(FMethod method, ArgExpr path, ArgExpr verb, int line) {}

    /** The call that writes the request, whose first argument is the path; null when none. */
    private interface Written {
        @Nullable Site of(RequestRules rules, Site site);
    }

    /** The verb of that call; null when it is not a request. */
    private interface Verb {
        @Nullable ArgExpr of(RequestRules rules, Site site, FMethod method);
    }

    private record Rule(Set<String> methods, Written at, Verb verb) {}

    private static final Set<String> BUILDER_VERBS =
            Set.of("get", "post", "put", "patch", "delete", "head", "options", "trace");

    private static final Set<String> ASSURED_VERBS =
            Set.of("get", "post", "put", "patch", "delete", "head", "options");

    private static final Set<String> TEMPLATES = Set.of("TestRestTemplate", "RestTemplate");

    private static final Written ITSELF = (r, s) -> s;

    private static final List<Rule> RULES =
            List.of(
                    // MockMvcTester, WebTestClient, RestTestClient, RestClient
                    new Rule(Set.of("uri"), ITSELF, (r, s, m) -> r.chainVerb(s.recv)),
                    // MockMvc
                    new Rule(Set.of("perform"), RequestRules::builderArg, (r, s, m) -> named(s)),
                    // TestRestTemplate, RestTemplate
                    new Rule(
                            Set.of("getForObject", "getForEntity"),
                            ITSELF,
                            (r, s, m) -> new ArgExpr.Lit("GET")),
                    new Rule(
                            Set.of("postForEntity", "postForObject"),
                            ITSELF,
                            (r, s, m) -> new ArgExpr.Lit("POST")),
                    new Rule(
                            Set.of("patchForObject"),
                            ITSELF,
                            (r, s, m) -> new ArgExpr.Lit("PATCH")),
                    new Rule(Set.of("put", "delete"), ITSELF, (r, s, m) -> r.templateVerb(s)),
                    new Rule(Set.of("exchange"), ITSELF, RequestRules::exchangeVerb),
                    // RestAssured
                    new Rule(ASSURED_VERBS, ITSELF, (r, s, m) -> r.assuredVerb(s)));

    @Nullable Raw read(Site s) {
        FMethod method = s.ctx != null ? s.ctx.method : null;
        if (method == null || method.owner == null) {
            return null;
        }
        for (Rule rule : RULES) {
            Raw raw = rule.methods().contains(s.name) ? apply(rule, s, method) : null;
            if (raw != null) {
                return raw;
            }
        }
        return null;
    }

    private @Nullable Raw apply(Rule rule, Site s, FMethod method) {
        Site at = rule.at().of(this, s);
        if (at == null || (at.argc < 1 && rule.methods() != ASSURED_VERBS)) {
            return null;
        }
        ArgExpr verb = rule.verb().of(this, at, method);
        if (verb == null) {
            return null;
        }
        ArgExpr path = at.argc < 1 ? new ArgExpr.Lit("") : arg(at, 0);
        if (rule.methods() == ASSURED_VERBS) {
            path = based(at, method, path);
        }
        return new Raw(method, path, verb, s.line);
    }

    private static ArgExpr named(Site s) {
        return new ArgExpr.Lit(s.name.toUpperCase(Locale.ROOT));
    }

    /** A map or a cache has these names too: only a receiver typed as a template counts. */
    private @Nullable ArgExpr templateVerb(Site s) {
        return typing.receiverTypeNames(s).stream().anyMatch(TEMPLATES::contains) ? named(s) : null;
    }

    private @Nullable ArgExpr exchangeVerb(Site s, FMethod method) {
        if (s.argc < 2) {
            return null;
        }
        ArgExpr verb = arg(s, 1);
        return TestValues.plausibleVerb(verb, method, consts) ? verb : null;
    }

    /** RestAssured's verbs, in a file that imports it, on a receiver that is RestAssured's. */
    private @Nullable ArgExpr assuredVerb(Site s) {
        if (!s.ctx.file.restAssured) {
            return null;
        }
        boolean assured =
                s.recv instanceof TExpr.Implicit
                        ? staticallyImported(s) && !helper.test(s)
                        : fromAssured(s);
        return assured ? named(s) : null;
    }

    private static boolean staticallyImported(Site s) {
        return s.ctx.file.staticOwners(s.name).stream()
                .anyMatch(owner -> ASSURED.equals(Names.simple(owner)));
    }

    /** Whether the receiver chain starts a request, names RestAssured or is a specification. */
    private boolean fromAssured(Site s) {
        if (s.recv instanceof TExpr.CallOf call) {
            return CHAIN_STARTS.contains(call.site().name) || fromAssured(call.site());
        }
        return s.recv instanceof TExpr.Name n && ASSURED.equals(n.id())
                || typing.receiverTypeNames(s).contains("RequestSpecification");
    }

    /** The path behind the chain's {@code basePath(..)}, else the one the class sets. */
    private ArgExpr based(Site s, FMethod method, ArgExpr path) {
        String base = basePath(s, method);
        String head = head(path, s, method);
        if (base == null || head.contains("://")) {
            return path;
        }
        String trimmed = base.replaceAll("^/+|/+$", "");
        if (trimmed.isEmpty()) {
            return path;
        }
        String slash = head.isEmpty() || head.startsWith("/") ? "" : "/";
        return new ArgExpr.Plus(new ArgExpr.Lit("/" + trimmed + slash), path);
    }

    private @Nullable String basePath(Site s, FMethod method) {
        for (TExpr e = s.recv; e instanceof TExpr.CallOf call; e = call.site().recv) {
            Site link = call.site();
            if ("basePath".equals(link.name) && link.argc == 1) {
                return head(arg(link, 0), link, method);
            }
        }
        String root = rootName(s.recv);
        if (root != null) {
            TestConsts.Found local = consts.local(method, "#" + root);
            if (local.there()) {
                return local.value();
            }
            TestConsts.Found field = consts.simple(s.ctx.type, "#" + root);
            if (field.there()) {
                return field.value();
            }
        }
        return consts.simple(s.ctx.type, BASE_PATH).value();
    }

    private static @Nullable String rootName(TExpr e) {
        TExpr current = e;
        while (current instanceof TExpr.CallOf call) {
            current = call.site().recv;
        }
        if (current instanceof TExpr.Name n) {
            return n.id();
        }
        if (current instanceof TExpr.FieldOf f) {
            return f.field();
        }
        return null;
    }

    /** The text the expression starts with; empty when it is not known. */
    private String head(ArgExpr e, Site s, FMethod method) {
        List<Piece> parts = TestValues.value(e, s.ctx.type, method, consts);
        return !parts.isEmpty() && parts.get(0) instanceof TestValues.Text t ? t.value() : "";
    }

    private @Nullable ArgExpr chainVerb(TExpr recv) {
        if (!(recv instanceof TExpr.CallOf call)) {
            return null;
        }
        Site site = call.site();
        if (BUILDER_VERBS.contains(site.name)) {
            return named(site);
        }
        if ("method".equals(site.name) && site.argc >= 1) {
            return arg(site, 0);
        }
        return chainVerb(site.recv);
    }

    private @Nullable Site builderArg(Site s) {
        if (s.args.isEmpty() || !(s.args.get(0) instanceof TExpr.CallOf call)) {
            return null;
        }
        return builderCall(call.site());
    }

    private @Nullable Site builderCall(Site site) {
        if (BUILDER_VERBS.contains(site.name)) {
            return site;
        }
        return site.recv instanceof TExpr.CallOf call ? builderCall(call.site()) : null;
    }

    private ArgExpr arg(Site s, int i) {
        List<ArgExpr> list = args.get(s);
        return list != null && i < list.size() ? list.get(i) : new ArgExpr.Unknown();
    }
}
