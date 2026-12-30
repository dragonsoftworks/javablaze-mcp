package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.RequestRules.Raw;
import com.dragonsoftworks.javablaze.index.TestValues.Piece;
import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.web.Request;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Java tests that request a route of the index: calls of MockMvcTester, MockMvc, WebTestClient,
 * RestTestClient, RestClient, TestRestTemplate and RestAssured, path and verb helpers followed to
 * their test callers, matched against the routes with the rules of {@link Join}.
 */
public final class TestRequests {

    /** A test request: the route it reaches, the test method that holds it and its line. */
    public record TestRequest(Route route, FMethod by, int line) {}

    private static final int MAX_HELPERS = 4;

    private final SourceIndex index;
    private List<TestRequest> all;

    public TestRequests(SourceIndex index) {
        this.index = Objects.requireNonNull(index);
    }

    /** Every test request of the index, built once on the first ask, sorted by file and line. */
    public synchronized List<TestRequest> all() {
        if (all == null) {
            all = build();
        }
        return all;
    }

    private record Draft(
            FType type,
            FFile file,
            FMethod method,
            List<Piece> path,
            List<Piece> verb,
            int line,
            int helpers) {}

    private record Data(
            TestConsts consts,
            Map<Site, List<ArgExpr>> args,
            Map<String, List<Site>> sitesByName,
            List<Site> testSites) {}

    private record Match(Request request, FMethod by, int line) {}

    private List<TestRequest> build() {
        Data data = data();
        List<Raw> raws = new ArrayList<>();
        RequestRules rules =
                new RequestRules(
                        data.args(),
                        data.consts(),
                        new ReceiverTyping(index),
                        s -> s.ctx.type != null && targetOf(s, s.ctx.type) != null);
        for (Site site : data.testSites()) {
            Raw raw = rules.read(site);
            if (raw != null) {
                raws.add(raw);
            }
        }
        List<Draft> drafts = new ArrayList<>();
        for (Raw raw : raws) {
            draft(raw, data, drafts);
        }
        List<TestRequest> out = match(drafts);
        List<TestRequest> sorted = new ArrayList<>(new LinkedHashSet<>(out));
        sorted.sort(
                Comparator.comparing((TestRequest t) -> t.by().owner.file.path)
                        .thenComparingInt(TestRequest::line)
                        .thenComparing(t -> t.by().owner.fqn)
                        .thenComparing(t -> t.by().name)
                        .thenComparingInt(t -> t.by().line)
                        .thenComparing(t -> t.route().verb())
                        .thenComparing(t -> t.route().path())
                        .thenComparing(t -> t.route().file())
                        .thenComparingInt(t -> t.route().line()));
        return List.copyOf(sorted);
    }

    private Data data() {
        Map<FType, Map<String, ArgExpr>> defs = new IdentityHashMap<>();
        Map<FMethod, Map<String, ArgExpr>> locals = new IdentityHashMap<>();
        Map<FMethod, ArgExpr> returns = new IdentityHashMap<>();
        Map<Site, List<ArgExpr>> args = new IdentityHashMap<>();
        List<Site> testSites = new ArrayList<>();
        for (SourceIndex.Parsed p : List.copyOf(index.snapshot().parsed.values())) {
            p.consts().forEach(defs::putIfAbsent);
            p.locals().forEach(locals::putIfAbsent);
            p.returns().forEach(returns::putIfAbsent);
            if (p.file().test) {
                args.putAll(p.args());
                testSites.addAll(p.sites());
            }
        }
        Map<String, List<Site>> sitesByName = new HashMap<>();
        for (Site site : testSites) {
            sitesByName.computeIfAbsent(site.name, k -> new ArrayList<>()).add(site);
        }
        return new Data(new TestConsts(index, defs, locals, returns), args, sitesByName, testSites);
    }

    private void draft(Raw raw, Data data, List<Draft> out) {
        FMethod method = raw.method();
        Draft start =
                new Draft(
                        method.owner,
                        method.owner.file,
                        method,
                        TestValues.value(raw.path(), method.owner, method, data.consts()),
                        TestValues.verb(raw.verb(), method.owner, method, data.consts()),
                        raw.line(),
                        0);
        expand(start, out, data);
    }

    private List<TestRequest> match(List<Draft> drafts) {
        List<Match> matches = new ArrayList<>();
        List<Request> requests = new ArrayList<>();
        int seq = 0;
        for (Draft d : drafts) {
            if (TestValues.hasParam(d.path()) || TestValues.hasParam(d.verb())) {
                continue;
            }
            String verb = TestValues.verbText(d.verb());
            if (verb == null) {
                continue;
            }
            String path = TestValues.pathOf(TestValues.render(d.path()));
            if (Join.normal(path) == null) {
                continue;
            }
            Request request =
                    new Request(
                            verb, path, d.file().path, d.line(), d.method().owner.fqn + "#" + seq);
            seq++;
            requests.add(request);
            matches.add(new Match(request, d.method(), d.line()));
        }
        Map<Request, Match> byRequest = new IdentityHashMap<>();
        for (Match m : matches) {
            byRequest.put(m.request(), m);
        }
        List<TestRequest> out = new ArrayList<>();
        Map<String, String> paths = ModuleConfig.contextPaths(index);
        for (Join.Edge edge :
                Join.joinStrict(
                        requests,
                        index.routes(),
                        route -> paths.getOrDefault(ModuleConfig.module(route.file()), ""))) {
            Match match = byRequest.get(edge.request());
            if (match != null) {
                out.add(new TestRequest(edge.route(), match.by(), match.line()));
            }
        }
        return out;
    }

    private void expand(Draft d, List<Draft> out, Data data) {
        if (!TestValues.hasParam(d.path()) && !TestValues.hasParam(d.verb())) {
            out.add(d);
            return;
        }
        if (d.helpers() >= MAX_HELPERS || d.method() == null) {
            return;
        }
        for (Site call : callers(d.method(), data)) {
            if (!callsTarget(call, d.method())) {
                continue;
            }
            FMethod caller = call.ctx.method;
            List<ArgExpr> callArgs = data.args().get(call);
            Draft next =
                    new Draft(
                            call.ctx.type,
                            call.ctx.file,
                            caller,
                            TestValues.substitute(
                                    d.path(), d.method(), callArgs, caller, data.consts(), false),
                            TestValues.substitute(
                                    d.verb(), d.method(), callArgs, caller, data.consts(), true),
                            call.line,
                            d.helpers() + 1);
            expand(next, out, data);
        }
    }

    private List<Site> callers(FMethod method, Data data) {
        List<Site> out = new ArrayList<>();
        for (Site call : data.sitesByName().getOrDefault(method.name, List.of())) {
            if (!call.methodRef && call.ctx != null && call.ctx.method != null) {
                out.add(call);
            }
        }
        return out;
    }

    private boolean callsTarget(Site call, FMethod target) {
        if (!target.name.equals(call.name) || !target.arityFits(call.argc)) {
            return false;
        }
        FType from = call.ctx.type;
        return from != null && targetOf(call, from) == target;
    }

    private @Nullable FMethod targetOf(Site call, FType from) {
        if (call.recv instanceof TExpr.Super) {
            return findInSupers(from, call.name, call.argc);
        }
        if (call.recv instanceof TExpr.Implicit || call.recv instanceof TExpr.This) {
            return findMethod(from, call.name, call.argc, new HashSet<>());
        }
        if (call.recv instanceof TExpr.Named n) {
            return findMethod(
                    TestConsts.findType(index, n.simple(), from.file),
                    call.name,
                    call.argc,
                    new HashSet<>());
        }
        if (call.recv instanceof TExpr.Name n) {
            return findMethod(
                    TestConsts.findType(index, n.id(), from.file),
                    call.name,
                    call.argc,
                    new HashSet<>());
        }
        return null;
    }

    private @Nullable FMethod findInSupers(FType from, String name, int argc) {
        Set<FType> seen = new HashSet<>();
        seen.add(from);
        return findInSupers(from, name, argc, seen);
    }

    private @Nullable FMethod findInSupers(FType from, String name, int argc, Set<FType> seen) {
        for (String sup : from.supers) {
            FType type = TestConsts.findType(index, sup, from.file);
            FMethod found = findMethod(type, name, argc, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private @Nullable FMethod findMethod(
            @Nullable FType type, String name, int argc, Set<FType> seen) {
        if (type == null || !seen.add(type)) {
            return null;
        }
        for (FMethod m : type.methods) {
            if (m.name.equals(name) && m.arityFits(argc)) {
                return m;
            }
        }
        return findInSupers(type, name, argc, seen);
    }
}
