package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reads one call of a test as a request, by a table of rules per library. */
record RequestRules(Map<Site, List<ArgExpr>> args, TestConsts consts) {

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
                    new Rule(Set.of("exchange"), ITSELF, RequestRules::exchangeVerb));

    @Nullable Raw read(Site s) {
        FMethod method = s.ctx != null ? s.ctx.method : null;
        if (method == null || method.owner == null) {
            return null;
        }
        for (Rule rule : RULES) {
            if (!rule.methods().contains(s.name)) {
                continue;
            }
            Site at = rule.at().of(this, s);
            if (at == null || at.argc < 1) {
                continue;
            }
            ArgExpr verb = rule.verb().of(this, at, method);
            if (verb != null) {
                return new Raw(method, arg(at, 0), verb, s.line);
            }
        }
        return null;
    }

    private static ArgExpr named(Site s) {
        return new ArgExpr.Lit(s.name.toUpperCase(Locale.ROOT));
    }

    private @Nullable ArgExpr exchangeVerb(Site s, FMethod method) {
        if (s.argc < 2) {
            return null;
        }
        ArgExpr verb = arg(s, 1);
        return TestValues.plausibleVerb(verb, method, consts) ? verb : null;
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
