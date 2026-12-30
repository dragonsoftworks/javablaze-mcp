/*
 * Spike: fast by-name first tier.
 * NOTICE: resolution logic ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. Java extraction (java.js), name matching (name-matcher.js Java parts) and
 * import resolution (import-resolver.js Java parts) re-implemented in Java.
 */
package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.web.PathRefs;
import com.dragonsoftworks.javablaze.index.web.RepoFiles;
import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.index.web.WebIndex;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.PathRef;
import com.dragonsoftworks.javablaze.model.web.WebDecl;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.Lombok;
import com.dragonsoftworks.javablaze.rules.spring.SpringMounts;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.GeneratedSources;
import com.dragonsoftworks.javablaze.rules.support.InheritedRoutes;

import org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.parser.Parser;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.eclipse.jdt.internal.compiler.problem.ProblemReporter;
import org.eclipse.jdt.internal.compiler.util.Util;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/** In-memory by-name index: syntax-only JDT compiler parse, no bindings, nothing written. */
public final class SourceIndex implements Corpus {

    /** One parsed file with what is held beside it until the index is assembled. */
    record Parsed(
            FFile file,
            List<Site> sites,
            List<TypeUse> uses,
            List<MemberUse> memberUses,
            SpringRules.Result spring,
            Map<Site, List<ArgExpr>> args,
            Map<FType, Map<String, ArgExpr>> consts,
            Map<FMethod, Map<String, ArgExpr>> locals,
            List<WrittenUses.Written> written,
            Map<FMethod, ArgExpr> returns) {}

    final List<Route> routes = new ArrayList<>();
    private final Map<FMethod, List<FMethod.Run>> resolvedRuns = new IdentityHashMap<>();
    private final Map<FType, String> resolvedChannels = new IdentityHashMap<>();
    boolean spring;

    public final String root;
    private final Path rootPath;
    private final Syntax syntax;
    private final Snapshot snapshot;

    final List<FFile> files = new ArrayList<>();

    /** Application and bootstrap config files outside test folders, relative to the root. */
    private final List<String> configFiles;

    final Map<String, List<FType>> typesBySimple = new HashMap<>();
    final Map<String, List<FType>> typesByFqn = new HashMap<>();
    final Map<String, List<FMethod>> methodsByName = new HashMap<>();
    final Map<String, List<Site>> sitesByName = new HashMap<>();
    final Map<String, List<Site>> testSitesByName = new HashMap<>();
    final Map<String, List<MemberUse>> memberUsesByName = new HashMap<>();
    final Map<String, List<MemberUse>> testMemberUses = new HashMap<>();
    final Map<String, List<TypeUse>> typeUses = new HashMap<>();
    final Map<String, List<TypeUse>> testTypeUses = new HashMap<>();

    /** Types of test files: seen only when resolving inside a test file, never as targets. */
    private final Map<String, List<FType>> testTypesBySimple = new HashMap<>();

    private final Map<String, List<FType>> testTypesByFqn = new HashMap<>();

    /** The endpoint interpreter every file is read with. */
    private final Endpoint endpoint;

    /** Whether a path relative to the root names a file or folder, read or not. */
    public boolean onDisk(String path) {
        if (path.isBlank() || path.indexOf('\0') >= 0) {
            return false;
        }
        Path file = rootPath.resolve(path).normalize();
        return file.startsWith(rootPath) && !file.equals(rootPath) && Files.exists(file);
    }

    /** Whether a path relative to the root is a file that stands under it, links followed. */
    public boolean fileInside(String path) {
        if (!onDisk(path)) {
            return false;
        }
        try {
            Path file = rootPath.resolve(path).toRealPath();
            return file.startsWith(rootPath.toRealPath()) && Files.isRegularFile(file);
        } catch (IOException e) {
            return false;
        }
    }

    private SourceIndex(Path root, Endpoint endpoint, Syntax syntax, Snapshot snapshot) {
        this.endpoint = endpoint;
        this.syntax = syntax;
        this.root = root.toString();
        this.rootPath = root;
        this.snapshot = snapshot;
        this.configFiles = snapshot.listing.configs();
    }

    /** Parses every listed file on {@code threads} threads and assembles the index. */
    public static SourceIndex build(Path root, int threads)
            throws IOException, InterruptedException {
        return build(root, threads, Endpoint.ALL, Syntax.standard());
    }

    /** As above, with the interpreter given and the default web parser. */
    public static SourceIndex build(Path root, int threads, Endpoint endpoint)
            throws IOException, InterruptedException {
        return build(root, threads, endpoint, Syntax.standard());
    }

    /**
     * As above, reading endpoints and web files with the given parts (a test passes failing ones).
     */
    public static SourceIndex build(Path root, int threads, Endpoint endpoint, Syntax syntax)
            throws IOException, InterruptedException {
        return new Reader(root, endpoint, syntax, null).index(threads);
    }

    /**
     * The index of the tree as it is now, taking over what has not changed since the snapshot of an
     * earlier index of the same root.
     */
    public static SourceIndex update(Path root, int threads, Snapshot earlier)
            throws IOException, InterruptedException {
        return new Reader(root, Endpoint.ALL, earlier.web.syntax(), earlier).index(threads);
    }

    /** What this index read, for the next one of the same root. */
    public Snapshot snapshot() {
        return snapshot;
    }

    /** Reads a tree into a snapshot, over an earlier one of the same root when there is one. */
    private record Reader(Path root, Endpoint endpoint, Syntax syntax, @Nullable Snapshot earlier) {

        SourceIndex index(int threads) throws IOException, InterruptedException {
            Sources.Listing listing = Sources.list(root);
            Freshness freshness = new Freshness(root, listing.folders());
            try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
                Map<String, Future<Optional<Parsed>>> reads = new LinkedHashMap<>();
                for (String rel : listing.sources()) {
                    reads.put(rel, pool.submit(() -> java(rel, freshness)));
                }
                listing.configs().forEach(rel -> kept(rel, freshness));
                WebFacts web = web(listing, freshness);
                Map<String, Parsed> parsed = new LinkedHashMap<>();
                for (Map.Entry<String, Future<Optional<Parsed>>> read : reads.entrySet()) {
                    result(read.getKey(), read.getValue())
                            .ifPresent(p -> parsed.put(read.getKey(), p));
                }
                Snapshot now = new Snapshot(listing, freshness, parsed, web);
                SourceIndex index = new SourceIndex(root, endpoint, syntax, now);
                index.assemble(parsed.values(), pool);
                return index;
            }
        }

        /** Whether a file stands as it was; one that does not is recorded as it is now. */
        private boolean kept(String rel, Freshness freshness) {
            if (earlier != null && freshness.keep(rel, earlier.freshness)) {
                return true;
            }
            try {
                freshness.read(rel);
            } catch (IOException e) {
                // recorded as unreadable: it counts as changed once it can be read
                return false;
            }
            return false;
        }

        /**
         * The web facts: the earlier ones when no web file and no setting has changed; else a new
         * set over the files whose text stood, with the changed and gone ones dropped.
         */
        private WebFacts web(Sources.Listing listing, Freshness freshness) {
            List<String> files =
                    Stream.concat(listing.web().stream(), listing.webTests().stream()).toList();
            List<String> changed = new ArrayList<>();
            for (String rel : files) {
                if (!kept(rel, freshness)) {
                    changed.add(rel);
                }
            }
            boolean settings = false;
            for (String rel : listing.settings()) {
                if (!kept(rel, freshness)) {
                    settings = true;
                }
            }
            if (earlier != null && changed.isEmpty() && !settings && earlier.sameWeb(listing)) {
                return earlier.web;
            }
            if (earlier != null) {
                syntax.keep(files, changed);
            }
            return new WebFacts(syntax, root, listing.web(), listing.webTests());
        }

        private Optional<Parsed> java(String rel, Freshness freshness) {
            if (earlier != null
                    && earlier.parsed.containsKey(rel)
                    && freshness.keep(rel, earlier.freshness)) {
                return Optional.of(earlier.parsed.get(rel));
            }
            try {
                byte[] bytes = freshness.read(rel);
                // a parser that met a syntax error skips the bodies of later files: one per file
                return Optional.of(
                        Extractor.extract(parser(), rel, RepoFiles.decode(bytes), endpoint));
            } catch (IOException e) {
                // unreadable or not UTF-8: left out, the other files still count. The parser
                // recovers from broken source itself, so anything else it or we throw is a bug
                return Optional.empty();
            }
        }
    }

    /**
     * What a file parsed to; a failure names the file, as a silent gap would look like an answer.
     */
    private static <T> T result(String rel, Future<T> read) throws InterruptedException {
        try {
            return read.get();
        } catch (ExecutionException e) {
            throw new IllegalStateException("reading " + rel + " failed: " + e.getCause(), e);
        }
    }

    /**
     * The query matches of a listed web file, parsed now (the natives load here, on the first one);
     * empty when the file is not listed or cannot be read.
     */
    public List<Map<String, WebNode>> web(String rel, String pattern) {
        if (!webFiles().contains(rel)) {
            return List.of();
        }
        try {
            String text = RepoFiles.decode(Files.readAllBytes(rootPath.resolve(rel)));
            return syntax.query(rel, text, pattern);
        } catch (IOException e) {
            return List.of();
        }
    }

    /** The web requests and screens, read on the first ask for them. */
    public WebIndex web() {
        return snapshot.web.index();
    }

    /** The web type declarations and schema consts, found once on the first ask. */
    public List<WebDecl> webDecls() {
        return snapshot.web.decls();
    }

    /**
     * The declarations linked to a name declared once: the schema an alias {@code type X =
     * z.infer<typeof S>} names, and the aliases of a schema. A linked name declared twice is left
     * out.
     */
    public List<WebDecl> webLinks(String name) {
        List<WebDecl> all = webDecls();
        List<WebDecl> same = all.stream().filter(d -> d.name().equals(name)).toList();
        if (same.size() != 1) {
            return List.of();
        }
        String schema = same.get(0).of();
        return all.stream()
                .filter(o -> !o.name().equals(name))
                .filter(o -> o.name().equals(schema) || name.equals(o.of()))
                .filter(o -> all.stream().filter(x -> x.name().equals(o.name())).count() == 1)
                .toList();
    }

    /** The names of the web code and what uses them. */
    public Symbols symbols() {
        return snapshot.web.symbols();
    }

    private List<PathRef> pathRefs;

    /** The web string literals that equal a Java route path, found once on the first ask. */
    public synchronized List<PathRef> pathRefs() {
        if (pathRefs == null) {
            pathRefs = PathRefs.find(syntax, rootPath, webFiles(), routes(), web().requests());
        }
        return pathRefs;
    }

    /** The web files listed, relative to the root. */
    public List<String> webFiles() {
        return snapshot.web.files();
    }

    /** The spec files listed, relative to the root. */
    public List<String> webTestFiles() {
        return snapshot.listing.webTests();
    }

    private void assemble(Collection<Parsed> read, ExecutorService pool)
            throws InterruptedException {
        List<Parsed> parsed = new ArrayList<>();
        List<Parsed> generated = new ArrayList<>();
        for (Parsed p : read) {
            (Sources.isGenerated(p.file().path, p.file().pkg) ? generated : parsed).add(p);
        }
        Set<String> memberNames = new HashSet<>();
        for (Parsed p : parsed) {
            p.file().types.forEach(t -> t.members.forEach(m -> memberNames.add(m.name())));
        }
        Set<String> typeNames = new HashSet<>();
        parsed.forEach(p -> p.file().types.forEach(t -> typeNames.add(t.simple)));
        for (Parsed p : parsed) {
            add(p, memberNames);
            keepTypeUses(p, typeNames, p.file().test ? testTypeUses : typeUses);
        }
        MapStructExpressions.inherit(this, parsed, memberNames);
        RecordPatterns.index(this, parsed);
        new WrittenUses(this, memberNames).add(parsed);
        inheritLombokBuilders(parsed);
        readRoutes(parsed, generated, pool);
    }

    /** Gives each {@code @SuperBuilder} subclass the builder methods of its superclasses. */
    private void inheritLombokBuilders(List<Parsed> parsed) {
        List<FFile> files = parsed.stream().map(Parsed::file).toList();
        TypeScope scope = new TypeScope(this);
        Lombok.inheritSuperBuilders(files, scope::ancestry);
        methodsByName.clear();
        for (FFile f : files) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    methodsByName.computeIfAbsent(m.name, k -> new ArrayList<>()).add(m);
                }
            }
        }
    }

    private void readRoutes(List<Parsed> parsed, List<Parsed> generated, ExecutorService pool)
            throws InterruptedException {
        // test sources add call sites only: their routes are never entries
        List<Parsed> project = parsed.stream().filter(p -> !p.file().test).toList();
        spring =
                SpringRules.buildFileMentionsSpring(rootPath)
                        || project.stream()
                                .anyMatch(p -> p.spring() != null && p.spring().springMarker);
        List<SpringRules.Result> results = inherit(project, pool);
        for (SpringRules.Result r : results) {
            // a functional route is Spring's: it counts only in a Spring project
            r.routes.stream().filter(x -> spring || !x.functional()).forEach(routes::add);
        }
        collectDetails(project, results);
        Map<String, SpringRules.TypeFacts> facts = SpringRules.context(results);
        InheritedRoutes.apply(
                this, name -> facts.containsKey(name) ? facts.get(name).prefix() : null);
        if (spring) {
            Map<FFile, List<Route>> generatedRoutes = new IdentityHashMap<>();
            for (Parsed g : generated) {
                generatedRoutes.put(g.file(), g.spring() == null ? List.of() : g.spring().routes);
            }
            GeneratedSources.apply(
                    this, generated.stream().map(Parsed::file).toList(), generatedRoutes::get);
            SpringMounts.apply(this);
        }
        RoutePlaceholders.apply(this);
    }

    /** A second read of the mapped files that have a project supertype, with what it hands down. */
    private List<SpringRules.Result> inherit(List<Parsed> parsed, ExecutorService pool)
            throws InterruptedException {
        List<SpringRules.Result> results = new ArrayList<>();
        for (Parsed p : parsed) {
            results.add(p.spring());
        }
        // a constant built from another file's constant resolves a round later; a cycle stops
        Map<String, SpringRules.TypeFacts> ctx = Map.of();
        for (int round = 0; round < MAX_CONST_ROUNDS; round++) {
            Map<String, SpringRules.TypeFacts> next =
                    SpringRules.context(results.stream().filter(Objects::nonNull)::iterator);
            if (next.equals(ctx)) {
                break;
            }
            ctx = next;
            round(parsed, results, next, pool);
        }
        return results.stream().filter(Objects::nonNull).toList();
    }

    /** Reads the files that need the context once more, side by side: a round changes no input. */
    private void round(
            List<Parsed> parsed,
            List<SpringRules.Result> results,
            Map<String, SpringRules.TypeFacts> ctx,
            ExecutorService pool)
            throws InterruptedException {
        Map<Integer, Future<SpringRules.Result>> reads = new LinkedHashMap<>();
        for (int i = 0; i < parsed.size(); i++) {
            SpringRules.Result r = results.get(i);
            if (r != null && SpringRules.needsReread(r, ctx)) {
                FFile file = parsed.get(i).file();
                reads.put(i, pool.submit(() -> reread(file, ctx, r)));
            }
        }
        for (Map.Entry<Integer, Future<SpringRules.Result>> read : reads.entrySet()) {
            int at = read.getKey();
            results.set(at, result(parsed.get(at).file().path, read.getValue()));
        }
    }

    /**
     * Bounds the constant rounds: a cycle never changes another round, a chain converges earlier.
     */
    private static final int MAX_CONST_ROUNDS = 16;

    private SpringRules.Result reread(
            FFile f, Map<String, SpringRules.TypeFacts> ctx, SpringRules.Result first) {
        try {
            String source = RepoFiles.decode(Files.readAllBytes(rootPath.resolve(f.path)));
            Extractor.Unit unit = Extractor.parse(parser(), f.path, source);
            int[] ends = unit.lineEnds();
            return SpringRules.extract(
                    unit.tree(),
                    f,
                    f.path.replace('\\', '/'),
                    unit.chars(),
                    pos -> Util.getLineNumber(pos, ends, 0, ends.length - 1),
                    ctx,
                    endpoint);
        } catch (IOException e) {
            // the first read stands: no inherited routes is unknown, not wrong
            return first;
        }
    }

    /** The listener and background annotations of a method, with project constants resolved. */
    public List<FMethod.Run> runsOf(FMethod m) {
        return resolvedRuns.containsKey(m) ? resolvedRuns.get(m) : m.runs;
    }

    /** The broker listener detail of a type, with project constants resolved. */
    public String channelOf(FType t) {
        return resolvedChannels.containsKey(t) ? resolvedChannels.get(t) : t.channel;
    }

    private void collectDetails(List<Parsed> project, List<SpringRules.Result> results) {
        for (int i = 0; i < project.size() && i < results.size(); i++) {
            collectFile(project.get(i).file(), results.get(i));
        }
    }

    private void collectFile(FFile file, SpringRules.Result r) {
        if (r == null) {
            return;
        }
        for (FType t : file.types) {
            collectType(t, r);
        }
    }

    private void collectType(FType t, SpringRules.Result r) {
        String owner = t.display();
        if (r.channels.containsKey(owner)) {
            resolvedChannels.put(t, r.channels.get(owner));
        }
        for (FMethod m : t.methods) {
            List<FMethod.Run> runs = r.runs.get(SpringRules.detailKey(owner, m.name, m.line));
            if (runs != null) {
                resolvedRuns.put(m, runs);
            }
        }
    }

    /** Whether the tree differs from this index; see {@link Freshness#changed}. */
    public boolean changed() throws IOException {
        return snapshot.freshness.changed();
    }

    static Parser parser() {
        // source 22+ reads the unnamed variable `_`; older levels drop the whole class
        Map<String, String> settings = new HashMap<>();
        settings.put(CompilerOptions.OPTION_Source, "24");
        settings.put(CompilerOptions.OPTION_Compliance, "24");
        CompilerOptions options = new CompilerOptions(settings);
        ProblemReporter reporter =
                new ProblemReporter(
                        DefaultErrorHandlingPolicies.proceedWithAllProblems(),
                        options,
                        new DefaultProblemFactory());
        return new Parser(reporter, false);
    }

    /** Adds a file; a written name is kept only when some type declares a member of that name. */
    private void add(Parsed p, Set<String> memberNames) {
        FFile file = p.file();
        if (file.test) {
            for (Site s : RecordPatterns.written(p.sites())) {
                testSitesByName.computeIfAbsent(s.name, k -> new ArrayList<>()).add(s);
            }
            keepUses(p, memberNames, testMemberUses);
            for (FType t : file.types) {
                testTypesBySimple.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
                testTypesByFqn.computeIfAbsent(t.fqn, k -> new ArrayList<>()).add(t);
            }
            return;
        }
        files.add(file);
        for (FType t : file.types) {
            typesBySimple.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
            typesByFqn.computeIfAbsent(t.fqn, k -> new ArrayList<>()).add(t);
            for (FMethod m : t.methods) {
                methodsByName.computeIfAbsent(m.name, k -> new ArrayList<>()).add(m);
            }
        }
        for (Site s : RecordPatterns.written(p.sites())) {
            sitesByName.computeIfAbsent(s.name, k -> new ArrayList<>()).add(s);
        }
        keepUses(p, memberNames, memberUsesByName);
    }

    /** A name in value position is a type use only when some type has that name. */
    private static void keepTypeUses(
            Parsed p, Set<String> typeNames, Map<String, List<TypeUse>> into) {
        for (TypeUse u : p.uses()) {
            if (!u.expression() || typeNames.contains(u.simple())) {
                into.computeIfAbsent(u.simple(), k -> new ArrayList<>()).add(u);
            }
        }
    }

    private static void keepUses(
            Parsed p, Set<String> memberNames, Map<String, List<MemberUse>> into) {
        for (MemberUse u : p.memberUses()) {
            if (memberNames.contains(u.name())) {
                into.computeIfAbsent(u.name(), k -> new ArrayList<>()).add(u);
            }
        }
    }

    @Override
    public List<FType> types(String simple) {
        return typesBySimple.getOrDefault(simple, List.of());
    }

    /** The types of test files with that name; answered only where test code is asked for. */
    public List<FType> testTypes(String simple) {
        return testTypesBySimple.getOrDefault(simple, List.of());
    }

    /** Every type of test files. */
    public Stream<FType> testTypes() {
        return testTypesBySimple.values().stream().flatMap(List::stream);
    }

    /** The types of that name; a test file sees those of test files too. */
    List<FType> types(String simple, FFile from) {
        List<FType> test = from.test ? testTypesBySimple.get(simple) : null;
        if (test == null) {
            return types(simple);
        }
        List<FType> all = new ArrayList<>(types(simple));
        all.addAll(test);
        return all;
    }

    /** The copy of that full name a file means; null when two are equally near. */
    @Nullable FType type(String fqn, FFile from) {
        List<FType> all = new ArrayList<>(typesByFqn.getOrDefault(fqn, List.of()));
        if (from.test) {
            all.addAll(testTypesByFqn.getOrDefault(fqn, List.of()));
        }
        return nearest(all, from);
    }

    /**
     * The only candidate, else the one in the file's source root, else the one whose path shares
     * the longest run of leading folders with it; null when two are equally near.
     */
    static @Nullable FType nearest(List<FType> all, FFile from) {
        FType best = null;
        int most = -1;
        for (FType t : all) {
            int near = nearness(t.file, from);
            if (near == most) {
                best = null;
            } else if (near > most) {
                best = t;
                most = near;
            }
        }
        return best;
    }

    private static int nearness(FFile a, FFile b) {
        if (sourceRoot(a).equals(sourceRoot(b))) {
            return Integer.MAX_VALUE;
        }
        String[] one = a.path.split("/");
        String[] two = b.path.split("/");
        int same = 0;
        while (same < Math.min(one.length, two.length) && one[same].equals(two[same])) {
            same++;
        }
        return same;
    }

    /** A file's path without its package folders and file name. */
    private static String sourceRoot(FFile f) {
        String folder = f.path.substring(0, f.path.lastIndexOf('/') + 1);
        String pkg = f.pkg.replace('.', '/') + "/";
        return folder.endsWith("/" + pkg)
                ? folder.substring(0, folder.length() - pkg.length())
                : folder;
    }

    @Override
    public List<FFile> files() {
        return files;
    }

    @Override
    public List<FType> allTypes() {
        return typesBySimple.values().stream().flatMap(List::stream).toList();
    }

    @Override
    public List<TypeUse> typeUses(String simple) {
        return typeUses.getOrDefault(simple, List.of());
    }

    /** The same in test code. */
    public List<TypeUse> testTypeUses(String simple) {
        return testTypeUses.getOrDefault(simple, List.of());
    }

    @Override
    public List<Route> routes() {
        return routes;
    }

    public List<FMethod> methods(String name) {
        return methodsByName.getOrDefault(name, List.of());
    }

    /** Call sites in project code with this method name. */
    public List<Site> sites(String name) {
        return sitesByName.getOrDefault(name, List.of());
    }

    /** Every call site in test code. */
    public Stream<Site> allTestSites() {
        return testSitesByName.values().stream().flatMap(List::stream);
    }

    /** Every call site in project code. */
    public Stream<Site> allSites() {
        return sitesByName.values().stream().flatMap(List::stream);
    }

    /** Written names equal to a member name in project code, owner not yet resolved. */
    public List<MemberUse> memberUses(String name) {
        return memberUsesByName.getOrDefault(name, List.of());
    }

    /** The same in test code. */
    public List<MemberUse> testMemberUses(String name) {
        return testMemberUses.getOrDefault(name, List.of());
    }

    /** Call sites in test code with this method name. */
    public List<Site> testSites(String name) {
        return testSitesByName.getOrDefault(name, List.of());
    }

    public List<String> configFiles() {
        return configFiles;
    }
}
