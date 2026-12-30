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

    /** The path and verb a request call writes, and whether RestAssured's base path applies. */
    private record Req(ArgExpr path, ArgExpr verb, boolean based) {
        Req(ArgExpr path, ArgExpr verb) {
            this(path, verb, false);
        }
    }

    /** Reads the path and verb of one request call; null when it is not a request. */
    private interface Written {
        @Nullable Req of(RequestRules rules, Site site, FMethod method);
    }

    private record Rule(Set<String> methods, Written at) {}

    private static final Set<String> BUILDER_VERBS =
            Set.of("get", "post", "put", "patch", "delete", "head", "options", "trace");

    private static final Set<String> ASSURED_VERBS =
            Set.of("get", "post", "put", "patch", "delete", "head", "options");

    private static final Set<String> TEMPLATES = Set.of("TestRestTemplate", "RestTemplate");

    private static final Set<String> REQUEST_ENTITY_VERBS =
            Set.of("get", "post", "put", "patch", "delete", "head", "options", "trace");

    private static final List<Rule> RULES =
            List.of(
                    // MockMvcTester, WebTestClient, RestTestClient, RestClient
                    new Rule(Set.of("uri"), RequestRules::uri),
                    // MockMvc
                    new Rule(Set.of("perform"), RequestRules::builderRequest),
                    // TestRestTemplate, RestTemplate
                    new Rule(
                            Set.of("getForObject", "getForEntity"),
                            (r, s, m) ->
                                    s.argc < 1
                                            ? null
                                            : new Req(r.arg(s, 0), new ArgExpr.Lit("GET"))),
                    new Rule(
                            Set.of("postForEntity", "postForObject"),
                            (r, s, m) ->
                                    s.argc < 1
                                            ? null
                                            : new Req(r.arg(s, 0), new ArgExpr.Lit("POST"))),
                    new Rule(
                            Set.of("patchForObject"),
                            (r, s, m) ->
                                    s.argc < 1
                                            ? null
                                            : new Req(r.arg(s, 0), new ArgExpr.Lit("PATCH"))),
                    new Rule(Set.of("put", "delete"), RequestRules::templateRequest),
                    new Rule(Set.of("exchange"), RequestRules::exchangeRequest),
                    // RestAssured
                    new Rule(ASSURED_VERBS, RequestRules::assuredRequestVerb),
                    new Rule(Set.of("request"), RequestRules::assuredRequest));

    @Nullable Raw read(Site s) {
        FMethod method = s.ctx != null ? s.ctx.method : null;
        if (method == null || method.owner == null) {
            return null;
        }
        for (Rule rule : RULES) {
            if (!rule.methods().contains(s.name)) {
                continue;
            }
            Req req = rule.at().of(this, s, method);
            if (req != null) {
                ArgExpr path = req.based() ? based(s, method, req.path()) : req.path();
                return new Raw(method, path, req.verb(), s.line);
            }
        }
        return null;
    }

    private static @Nullable Req uri(RequestRules r, Site s, FMethod method) {
        if (s.argc < 1) {
            return null;
        }
        ArgExpr verb = r.chainVerb(s.recv);
        return verb == null ? null : new Req(r.arg(s, 0), verb);
    }

    private static ArgExpr named(Site s) {
        return new ArgExpr.Lit(s.name.toUpperCase(Locale.ROOT));
    }

    /** A map or a cache has these names too: only a receiver typed as a template counts. */
    private @Nullable Req templateRequest(Site s, FMethod method) {
        if (s.argc < 1 || typing.receiverTypeNames(s).stream().noneMatch(TEMPLATES::contains)) {
            return null;
        }
        return new Req(arg(s, 0), named(s));
    }

    /** MockMvc's builder call inside {@code perform}, at its root. */
    private @Nullable Req builderRequest(Site s, FMethod method) {
        if (s.args.isEmpty() || !(s.args.get(0) instanceof TExpr.CallOf call)) {
            return null;
        }
        Site builder = builderCall(call.site());
        return builder == null ? null : builderReq(builder, method);
    }

    private @Nullable Site builderCall(Site site) {
        if (BUILDER_VERBS.contains(site.name)
                || "multipart".equals(site.name)
                || "request".equals(site.name)) {
            return site;
        }
        return site.recv instanceof TExpr.CallOf call ? builderCall(call.site()) : null;
    }

    private @Nullable Req builderReq(Site builder, FMethod method) {
        if (BUILDER_VERBS.contains(builder.name)) {
            return builder.argc < 1 ? null : new Req(arg(builder, 0), named(builder));
        }
        if ("multipart".equals(builder.name)) {
            if (builder.argc >= 2 && TestValues.plausibleVerb(arg(builder, 0), method, consts)) {
                return new Req(arg(builder, 1), arg(builder, 0));
            }
            return builder.argc < 1 ? null : new Req(arg(builder, 0), new ArgExpr.Lit("POST"));
        }
        if ("request".equals(builder.name) && builder.argc >= 2) {
            return new Req(arg(builder, 1), arg(builder, 0));
        }
        return null;
    }

    private @Nullable Req exchangeRequest(Site s, FMethod method) {
        if (s.argc < 1) {
            return null;
        }
        Req entity = requestEntity(arg(s, 0), method);
        if (entity != null) {
            return entity;
        }
        if (s.argc < 2) {
            return null;
        }
        ArgExpr verb = arg(s, 1);
        return TestValues.plausibleVerb(verb, method, consts) ? new Req(arg(s, 0), verb) : null;
    }

    /** The verb and path of a RequestEntity made by its builders or constructor. */
    private @Nullable Req requestEntity(ArgExpr e, FMethod method) {
        if (!(e instanceof ArgExpr.Call call)) {
            return e instanceof ArgExpr.New made ? requestEntityNew(made, method) : null;
        }
        if ("build".equals(call.name()) && call.recv() != null) {
            return requestEntity(call.recv(), method);
        }
        if (REQUEST_ENTITY_VERBS.contains(call.name()) && isRequestEntity(call.recv())) {
            ArgExpr path = call.args().isEmpty() ? new ArgExpr.Unknown() : call.args().get(0);
            return new Req(
                    requestPath(path), new ArgExpr.Lit(call.name().toUpperCase(Locale.ROOT)));
        }
        if ("method".equals(call.name())
                && isRequestEntity(call.recv())
                && call.args().size() >= 2) {
            return new Req(requestPath(call.args().get(1)), call.args().get(0));
        }
        return null;
    }

    private @Nullable Req requestEntityNew(ArgExpr.New made, FMethod method) {
        if (!"RequestEntity".equals(Names.simple(made.type()))) {
            return null;
        }
        List<ArgExpr> args = made.args();
        for (int i = 0; i + 1 < args.size(); i++) {
            if (TestValues.plausibleVerb(args.get(i), method, consts)) {
                return new Req(requestPath(args.get(i + 1)), args.get(i));
            }
        }
        return null;
    }

    private static boolean isRequestEntity(@Nullable ArgExpr recv) {
        if (recv instanceof ArgExpr.Ref r) {
            return "RequestEntity".equals(Names.simple(r.id()));
        }
        if (recv instanceof ArgExpr.Qual q) {
            return !q.ids().isEmpty()
                    && "RequestEntity".equals(Names.simple(q.ids().get(q.ids().size() - 1)));
        }
        return false;
    }

    /** A URI made with {@code URI.create(...)} stands for its argument. */
    private static ArgExpr requestPath(ArgExpr e) {
        if (e instanceof ArgExpr.Call call
                && "create".equals(call.name())
                && call.recv() instanceof ArgExpr.Ref r
                && "URI".equals(Names.simple(r.id()))
                && !call.args().isEmpty()) {
            return call.args().get(0);
        }
        return e;
    }

    /** RestAssured's verbs, in a file that imports it, on a receiver that is RestAssured's. */
    private @Nullable Req assuredRequestVerb(Site s, FMethod method) {
        if (!assured(s)) {
            return null;
        }
        ArgExpr path = s.argc < 1 ? new ArgExpr.Lit("") : arg(s, 0);
        return new Req(path, named(s), true);
    }

    private @Nullable Req assuredRequest(Site s, FMethod method) {
        if (s.argc < 2 || !assured(s)) {
            return null;
        }
        return new Req(arg(s, 1), arg(s, 0), true);
    }

    private boolean assured(Site s) {
        if (!s.ctx.file.restAssured) {
            return false;
        }
        return s.recv instanceof TExpr.Implicit
                ? staticallyImported(s) && !helper.test(s)
                : fromAssured(s);
    }

    private static boolean staticallyImported(Site s) {
        String owner = s.ctx.file.staticMembers.get(s.name);
        return owner != null ? ASSURED.equals(owner) : s.ctx.file.staticOwners.contains(ASSURED);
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

    private ArgExpr arg(Site s, int i) {
        List<ArgExpr> list = args.get(s);
        return list != null && i < list.size() ? list.get(i) : new ArgExpr.Unknown();
    }
}
