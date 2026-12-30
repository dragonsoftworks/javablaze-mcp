/*
 * Spike: fast by-name first tier.
 * NOTICE: resolution logic ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. Java extraction (java.js), name matching (name-matcher.js Java parts) and
 * import resolution (import-resolver.js Java parts) re-implemented in Java.
 */
package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.web.Decls;
import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.index.web.PathRefs;
import com.dragonsoftworks.javablaze.index.web.WebIndex;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.web.PathRef;
import com.dragonsoftworks.javablaze.model.web.WebDecl;
import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Applied;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Array;
import com.dragonsoftworks.javablaze.model.TExpr.Either;
import com.dragonsoftworks.javablaze.model.TExpr.Element;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.Lombok;
import com.dragonsoftworks.javablaze.rules.spring.SpringFunctional;
import com.dragonsoftworks.javablaze.rules.spring.SpringMounts;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.GeneratedSources;
import com.dragonsoftworks.javablaze.rules.support.InheritedRoutes;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.CompilationResult;
import org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies;
import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ArrayReference;
import org.eclipse.jdt.internal.compiler.ast.ArrayQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ArrayTypeReference;
import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ConditionalExpression;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.CaseStatement;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.ExplicitConstructorCall;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.ForStatement;
import org.eclipse.jdt.internal.compiler.ast.ForeachStatement;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.LocalDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.NullLiteral;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedSingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.RecordComponent;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.ReturnStatement;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.Statement;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.SuperReference;
import org.eclipse.jdt.internal.compiler.ast.SwitchExpression;
import org.eclipse.jdt.internal.compiler.ast.SwitchStatement;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;
import org.eclipse.jdt.internal.compiler.ast.TryStatement;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;
import org.eclipse.jdt.internal.compiler.lookup.MethodScope;
import org.eclipse.jdt.internal.compiler.parser.Parser;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.eclipse.jdt.internal.compiler.problem.ProblemReporter;
import org.eclipse.jdt.internal.compiler.util.Util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/** In-memory by-name index: syntax-only JDT compiler parse, no bindings, nothing written. */
public final class SourceIndex implements Corpus {

    /** One parsed file with what is held beside it until the index is assembled. */
    private record Parsed(
            FFile file,
            List<Site> sites,
            List<TypeUse> uses,
            List<MemberUse> memberUses,
            SpringRules.Result spring) {}

    final List<Route> routes = new ArrayList<>();
    boolean spring;

    public final String root;
    private final Path rootPath;
    private final Freshness freshness;
    private final Syntax syntax;

    /** Web files listed: parsed on ask by {@link #web}, never held. */
    private final List<String> webFiles = new ArrayList<>();
    private final List<String> webTests = new ArrayList<>();

    private WebIndex web;

    final List<FFile> files = new ArrayList<>();

    /** Application and bootstrap config files outside test folders, relative to the root. */
    final List<String> configFiles = new ArrayList<>();

    final Map<String, List<FType>> typesBySimple = new HashMap<>();
    final Map<String, FType> typesByFqn = new HashMap<>();
    final Map<String, List<FMethod>> methodsByName = new HashMap<>();
    final Map<String, List<Site>> sitesByName = new HashMap<>();
    final Map<String, List<Site>> testSitesByName = new HashMap<>();
    final Map<String, List<MemberUse>> memberUsesByName = new HashMap<>();
    final Map<String, List<MemberUse>> testMemberUses = new HashMap<>();
    final Map<String, List<TypeUse>> typeUses = new HashMap<>();
    final Map<String, List<TypeUse>> testTypeUses = new HashMap<>();
    final Set<String> packages = new TreeSet<>();

    /** Types of test files: seen only when resolving inside a test file, never as targets. */
    private final Map<String, List<FType>> testTypesBySimple = new HashMap<>();

    private final Map<String, FType> testTypesByFqn = new HashMap<>();

    /** The endpoint interpreter every file is read with. */
    private final Endpoint endpoint;

    private SourceIndex(Path root, Endpoint endpoint, Syntax syntax) {
        this.endpoint = endpoint;
        this.syntax = syntax;
        this.root = root.toString();
        this.rootPath = root;
        this.freshness = new Freshness(root);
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
        Sources.Listing listing = Sources.list(root);
        SourceIndex index = new SourceIndex(root, endpoint, syntax);
        index.freshness.recordDirs(listing);
        for (String rel : listing.configs()) {
            index.configFiles.add(rel);
            index.freshness.record(rel, false);
        }
        for (String rel : listing.web()) {
            index.webFiles.add(rel);
            index.freshness.record(rel, false);
        }
        for (String rel : listing.webTests()) {
            index.webTests.add(rel);
            index.freshness.record(rel, false);
        }
        List<Parsed> parsed = new ArrayList<>();
        List<Parsed> generated = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Parsed>> futures = new ArrayList<>();
            for (String rel : listing.sources()) {
                futures.add(pool.submit(() -> index.parseListed(rel)));
            }
            for (Future<Parsed> f : futures) {
                index.sort(f, parsed, generated);
            }
        }
        index.assemble(parsed, generated);
        return index;
    }

    /** Files a parsed result into project or generated; a failed parse is unknown and left out. */
    private void sort(Future<Parsed> f, List<Parsed> parsed, List<Parsed> generated)
            throws InterruptedException {
        Parsed p;
        try {
            p = f.get();
        } catch (ExecutionException e) {
            return;
        }
        if (p == null) {
            return;
        }
        (Sources.isGenerated(p.file().path) ? generated : parsed).add(p);
    }

    /**
     * The query matches of a listed web file, parsed now (the natives load here, on the first one);
     * empty when the file is not listed or cannot be read.
     */
    public List<Map<String, WebNode>> web(String rel, String pattern) {
        if (!webFiles.contains(rel)) {
            return List.of();
        }
        try {
            return syntax.query(rel, Files.readString(rootPath.resolve(rel)), pattern);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** The web facts, read on the first ask for them and kept until the index is rebuilt. */
    public synchronized WebIndex web() {
        if (web == null) {
            web = WebIndex.build(syntax, rootPath, webFiles);
        }
        return web;
    }

    private List<WebDecl> webDecls;

    /** The web type declarations and schema consts, found once on the first ask. */
    public synchronized List<WebDecl> webDecls() {
        if (webDecls == null) {
            webDecls = Decls.find(syntax, rootPath, webFiles);
        }
        return webDecls;
    }

    /**
     * The declarations linked to a name declared once: the schema an alias {@code type X =
     * z.infer<typeof S>} names, and the aliases of a schema. A linked name declared twice is left out.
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

    private Symbols symbols;

    /** The names of the web code and what uses them; files are parsed as questions reach them. */
    public synchronized Symbols symbols() {
        if (symbols == null) {
            symbols = new Symbols(syntax, rootPath, webFiles, webTests);
        }
        return symbols;
    }

    private List<PathRef> pathRefs;

    /** The web string literals that equal a Java route path, found once on the first ask. */
    public synchronized List<PathRef> pathRefs() {
        if (pathRefs == null) {
            pathRefs = PathRefs.find(syntax, rootPath, webFiles, routes(), web().requests());
        }
        return pathRefs;
    }

    /** The web files listed, relative to the root. */
    public List<String> webFiles() {
        return webFiles;
    }

    private Parsed parseListed(String rel) {
        try {
            // stat before the read: a change during the read shows at the next check
            byte[] bytes = freshness.record(rel, true);
            // a parser that met a syntax error skips the bodies of later files: one per file
            String text =
                    StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return extract(parser(), rel, text, endpoint);
        } catch (RuntimeException | IOException e) {
            // an unreadable file is left out; the other files still count
            return null;
        }
    }

    private void assemble(List<Parsed> parsed, List<Parsed> generated) {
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
        // test sources add call sites only: their routes are never entries
        List<Parsed> project = parsed.stream().filter(p -> !p.file().test).toList();
        spring =
                SpringRules.buildFileMentionsSpring(rootPath)
                        || project.stream()
                                .anyMatch(p -> p.spring() != null && p.spring().springMarker);
        List<SpringRules.Result> results = inherit(project);
        for (SpringRules.Result r : results) {
            // a functional route is Spring's: it counts only in a Spring project
            r.routes.stream().filter(x -> spring || !x.functional()).forEach(routes::add);
        }
        Map<String, SpringRules.TypeFacts> facts = SpringRules.context(results);
        InheritedRoutes.apply(
                this,
                name -> {
                    SpringRules.TypeFacts f = facts.get(name);
                    return f == null ? null : f.prefix();
                });
        if (!spring) {
            return;
        }
        Map<FFile, List<Route>> generatedRoutes = new IdentityHashMap<>();
        for (Parsed g : generated) {
            generatedRoutes.put(g.file(), g.spring() == null ? List.of() : g.spring().routes);
        }
        GeneratedSources.apply(
                this, generated.stream().map(Parsed::file).toList(), generatedRoutes::get);
        SpringMounts.apply(this);
    }

    /** A second read of the mapped files that have a project supertype, with what it hands down. */
    private List<SpringRules.Result> inherit(List<Parsed> parsed) {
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
            for (int i = 0; i < parsed.size(); i++) {
                SpringRules.Result r = results.get(i);
                if (r != null && SpringRules.needsReread(r, ctx)) {
                    results.set(i, reread(parsed.get(i).file(), ctx, r));
                }
            }
        }
        return results.stream().filter(Objects::nonNull).toList();
    }

    /**
     * Bounds the constant rounds: a cycle never changes another round, a chain converges earlier.
     */
    private static final int MAX_CONST_ROUNDS = 16;

    private SpringRules.Result reread(
            FFile f, Map<String, SpringRules.TypeFacts> ctx, SpringRules.Result first) {
        try {
            char[] chars =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .decode(ByteBuffer.wrap(Files.readAllBytes(rootPath.resolve(f.path))))
                            .toString()
                            .toCharArray();
            CompilationResult result =
                    new CompilationResult(new CompilationUnit(chars, f.path, "UTF-8"), 0, 1, 100);
            CompilationUnitDeclaration cu =
                    parser().parse(new CompilationUnit(chars, f.path, "UTF-8"), result);
            int[] ends = lineEnds(result);
            return SpringRules.extract(
                    cu,
                    f,
                    f.path.replace('\\', '/'),
                    chars,
                    pos -> Util.getLineNumber(pos, ends, 0, ends.length - 1),
                    ctx,
                    endpoint);
        } catch (RuntimeException | IOException e) {
            // the first read stands: no inherited routes is unknown, not wrong
            return first;
        }
    }

    /** Whether the tree differs from this index; see {@link Freshness#changed}. */
    public boolean changed() throws IOException {
        return freshness.changed();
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
            for (Site s : p.sites()) {
                testSitesByName.computeIfAbsent(s.name, k -> new ArrayList<>()).add(s);
            }
            keepUses(p, memberNames, testMemberUses);
            for (FType t : file.types) {
                testTypesBySimple.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
                testTypesByFqn.put(t.fqn, t);
            }
            return;
        }
        files.add(file);
        if (!file.pkg.isEmpty()) {
            packages.add(file.pkg);
        }
        for (FType t : file.types) {
            typesBySimple.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
            typesByFqn.put(t.fqn, t);
            for (FMethod m : t.methods) {
                methodsByName.computeIfAbsent(m.name, k -> new ArrayList<>()).add(m);
            }
        }
        for (Site s : p.sites()) {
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

    /** Parses one file with the JDT compiler parser (no bindings) and extracts its rows. */
    static Parsed extract(Parser parser, String path, String source, Endpoint endpoint) {
        char[] chars = source.toCharArray();
        CompilationUnit unit = new CompilationUnit(chars, path, "UTF-8");
        CompilationResult result = new CompilationResult(unit, 0, 1, 100);
        CompilationUnitDeclaration cu = parser.parse(unit, result);
        FFile file = new FFile(path);
        file.test = Sources.isTest(path);
        if (cu.currentPackage != null) {
            file.pkg = join(cu.currentPackage.tokens);
        }
        readImports(file, cu.imports);
        Extractor ex = new Extractor(file, lineEnds(result), chars);
        cu.traverse(ex, cu.scope);
        String slashed = path.replace('\\', '/');
        return new Parsed(
                file,
                ex.sites,
                ex.uses,
                ex.memberUses,
                SpringRules.extract(cu, file, slashed, chars, ex::line, Map.of(), endpoint));
    }

    private static int[] lineEnds(CompilationResult result) {
        return result.lineSeparatorPositions == null ? new int[0] : result.lineSeparatorPositions;
    }

    private static void readImports(FFile file, ImportReference[] imports) {
        if (imports == null) {
            return;
        }
        for (ImportReference imp : imports) {
            addImport(file, join(imp.tokens), imp.isStatic(), (imp.bits & ASTNode.OnDemand) != 0);
        }
    }

    private static void addImport(FFile file, String name, boolean isStatic, boolean star) {
        if (!isStatic) {
            if (star) {
                file.demand.add(name);
            } else {
                file.single.put(Names.simple(name), name);
            }
            return;
        }
        if (star) {
            file.staticOwners.add(Names.simple(name));
            return;
        }
        String owner = name.substring(0, Math.max(0, name.lastIndexOf('.')));
        file.staticMembers.put(Names.simple(name), Names.simple(owner));
    }

    static String join(char[][] tokens) {
        StringBuilder b = new StringBuilder();
        for (char[] t : tokens) {
            if (b.length() > 0) {
                b.append('.');
            }
            b.append(t);
        }
        return b.toString();
    }

    private static final class Extractor extends ASTVisitor {
        final FFile file;
        final int[] lineEnds;
        final List<Site> sites = new ArrayList<>();
        final List<TypeUse> uses = new ArrayList<>();
        final List<MemberUse> memberUses = new ArrayList<>();
        final Set<String> useKeys = new HashSet<>();
        final Map<MessageSend, Site> siteOf = new IdentityHashMap<>();
        final List<FType> typeStack = new ArrayList<>();
        final List<Ctx> ctxStack = new ArrayList<>();

        final char[] src;
        final Map<String, String> consts = new HashMap<>();
        final ConfigKeys.Binder binder;

        Extractor(FFile file, int[] lineEnds, char[] src) {
            this.file = file;
            this.lineEnds = lineEnds;
            this.src = src;
            this.binder = new ConfigKeys.Binder(file, src, consts, this::line);
        }

        int line(int pos) {
            return Util.getLineNumber(pos, lineEnds, 0, lineEnds.length - 1);
        }

        Ctx ctx() {
            return ctxStack.get(ctxStack.size() - 1);
        }

        boolean enterType(TypeDeclaration td) {
            FType t = header(td);
            t.annotations.addAll(Names.annotationNames(td.annotations));
            t.isAbstract = (td.modifiers & ClassFileConstants.AccAbstract) != 0;
            t.configPrefix = binder.prefix(td);
            consts.putAll(Literals.consts(td, src));
            binder.typeKeys(t, td);
            t.beanName = SpringRules.writtenName(td.annotations, SpringRules.BEAN_NAMERS, src);
            addFields(t, td);
            typeStack.add(t);
            file.types.add(t);
            ctxStack.add(new Ctx(file, t, null));
            addMethods(t, td);
            Lombok.synthesize(td, t, file, this::line);
            return true;
        }

        /** The type's name, place and supertypes. */
        private FType header(TypeDeclaration td) {
            FType t = new FType();
            FType outer = typeStack.isEmpty() ? null : typeStack.get(typeStack.size() - 1);
            boolean anon = (td.bits & ASTNode.IsAnonymousType) != 0;
            t.simple = anon ? "<anon@" + line(td.sourceStart) + ">" : new String(td.name);
            t.outer = outer;
            t.file = file;
            t.fqn =
                    outer != null
                            ? outer.fqn + "." + t.simple
                            : (file.pkg.isEmpty() ? t.simple : file.pkg + "." + t.simple);
            t.line = line(td.sourceStart);
            t.firstLine = line(td.declarationSourceStart);
            t.lastLine = line(td.declarationSourceEnd);
            t.typeParams.putAll(Names.typeParams(td.typeParameters));
            t.isInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
            t.isAnnotation =
                    TypeDeclaration.kind(td.modifiers) == TypeDeclaration.ANNOTATION_TYPE_DECL;
            t.isEnum = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.ENUM_DECL;
            if (anon && td.allocation != null && td.allocation.type != null) {
                addSuper(t, td.allocation.type);
            }
            if (td.superclass != null) {
                addSuper(t, td.superclass);
            }
            if (td.superInterfaces != null) {
                for (TypeReference s : td.superInterfaces) {
                    addSuper(t, s);
                }
            }
            return t;
        }

        private static void addSuper(FType t, TypeReference ref) {
            t.supers.add(Names.typeName(ref));
            t.superPaths.add(Names.typePath(ref));
        }

        private void addFields(FType t, TypeDeclaration td) {
            if (td.fields == null) {
                return;
            }
            for (FieldDeclaration f : td.fields) {
                if (f.name == null) {
                    continue;
                }
                String name = new String(f.name);
                boolean constant = f.type == null;
                t.addMember(
                        name,
                        constant ? null : Names.written(f.type),
                        line(f.sourceStart),
                        Names.typeArgs(f.type),
                        line(f.declarationSourceStart),
                        line(f.declarationSourceEnd));
                if (constant) {
                    continue;
                }
                if (f.isStatic()) {
                    t.statics.add(name);
                }
                binder.field(t, f);
                String wire = SpringRules.writtenName(f.annotations, SpringRules.WIRE_NAMERS, src);
                if (wire != null) {
                    t.wires.put(name, wire);
                }
            }
        }

        private void addMethods(FType t, TypeDeclaration td) {
            if (td.methods != null) {
                for (AbstractMethodDeclaration md : td.methods) {
                    if (!md.isClinit() && !md.isDefaultConstructor()) {
                        addMethod(t, td, md);
                    }
                }
            }
            int kind = TypeDeclaration.kind(td.modifiers);
            if (kind == TypeDeclaration.RECORD_DECL) {
                List<String> canonical = recordParams(td.recordComponents, null);
                boolean present =
                        t.methods.stream()
                                .anyMatch(m -> m.name.equals("<init>") && m.params.equals(canonical));
                if (!present) {
                    addImplicitConstructor(t, canonical, recordArgs(td.recordComponents));
                }
            } else if (kind == TypeDeclaration.CLASS_DECL
                    && t.simple != null
                    && !t.simple.startsWith("<anon")
                    && t.methods.stream().noneMatch(m -> m.name.equals("<init>"))) {
                addImplicitConstructor(t, List.of(), List.of());
            }
        }

        private static List<String> recordParams(RecordComponent[] components, List<List<String>> args) {
            List<String> out = new ArrayList<>();
            if (components != null) {
                for (RecordComponent rc : components) {
                    if (args != null) {
                        args.add(Names.typeArgs(rc.type));
                    }
                    out.add(recordType(rc));
                }
            }
            return out;
        }

        private static List<List<String>> recordArgs(RecordComponent[] components) {
            List<List<String>> out = new ArrayList<>();
            recordParams(components, out);
            return out;
        }

        private static String recordType(RecordComponent rc) {
            String type = Names.typeName(rc.type);
            if (type == null) {
                return null;
            }
            return rc.type.dimensions() > 0 ? type + "[]" : type;
        }

        private void addImplicitConstructor(
                FType t, List<String> params, List<List<String>> paramArgs) {
            FMethod m = new FMethod();
            m.owner = t;
            m.name = "<init>";
            m.params.addAll(params);
            m.paramArgs.addAll(paramArgs);
            m.line = t.line;
            m.firstLine = t.line;
            m.lastLine = t.line;
            m.implicit = true;
            m.ctx = new Ctx(file, t, m);
            t.methods.add(m);
        }

        private void addMethod(FType t, TypeDeclaration td, AbstractMethodDeclaration md) {
            FMethod m = new FMethod();
            m.owner = t;
            m.name = md instanceof ConstructorDeclaration ? "<init>" : new String(md.selector);
            if (md instanceof MethodDeclaration mdd) {
                m.ret = returnType(mdd);
                m.retArgs = m.ret == null ? List.of() : Names.typeArgs(mdd.returnType);
            }
            addParams(m, md);
            if (md instanceof ConstructorDeclaration
                    && td.recordComponents != null
                    && md.arguments == null) {
                m.params.clear();
                m.paramArgs.clear();
                recordParams(td.recordComponents, m.paramArgs);
                m.params.addAll(recordParams(td.recordComponents, null));
            }
            m.typeParams.putAll(Names.typeParams(md.typeParameters()));
            m.isStatic = md.isStatic();
            m.line = line(md.sourceStart);
            m.firstLine = line(md.declarationSourceStart);
            m.lastLine = line(md.declarationSourceEnd);
            m.annotations.addAll(Names.annotationNames(md.annotations));
            if (md.annotations != null) {
                for (Annotation a : md.annotations) {
                    String name = Names.annotationName(a);
                    if (name != null) {
                        m.annotationLines.putIfAbsent(name, line(a.sourceStart));
                    }
                }
            }
            m.listens.addAll(SpringRules.listenedClasses(md.annotations));
            binder.methodKeys(t, md, m.name);
            if (md instanceof MethodDeclaration) {
                m.schedule = SpringRules.schedule(md.annotations, binder.src(), binder.consts());
            }
            m.mount = m.params.isEmpty() ? SpringFunctional.returnedLiteralCall(md) : null;
            m.ctx = new Ctx(file, t, m);
            t.methods.add(m);
            METHOD_OF.put(md, m);
        }

        private static String returnType(MethodDeclaration mdd) {
            return Names.written(mdd.returnType);
        }

        private void addParams(FMethod m, AbstractMethodDeclaration md) {
            if (md.arguments == null) {
                return;
            }
            for (Argument a : md.arguments) {
                boolean array = a.type.dimensions() > 0 && !a.isVarArgs();
                m.params.add(Names.typeName(a.type) + (array ? "[]" : ""));
                m.paramArgs.add(Names.typeArgs(a.type));
                observed(m, a);
            }
            m.varargs = md.arguments[md.arguments.length - 1].isVarArgs();
        }

        /**
         * A CDI observer marks its parameter, not the method: the method then listens to that type.
         */
        private void observed(FMethod m, Argument a) {
            for (String name : Names.annotationNames(a.annotations)) {
                if (SpringRules.OBSERVES.contains(name)) {
                    m.annotations.add(name);
                    m.annotationLines.putIfAbsent(name, line(a.sourceStart));
                    m.listens.add(Names.typeName(a.type));
                }
            }
        }

        final Map<AbstractMethodDeclaration, FMethod> METHOD_OF = new IdentityHashMap<>();

        void exitType() {
            typeStack.remove(typeStack.size() - 1);
            ctxStack.remove(ctxStack.size() - 1);
        }

        @Override
        public boolean visit(TypeDeclaration td, CompilationUnitScope s) {
            return enterType(td);
        }

        @Override
        public void endVisit(TypeDeclaration td, CompilationUnitScope s) {
            exitType();
        }

        @Override
        public boolean visit(TypeDeclaration td, ClassScope s) {
            return enterType(td);
        }

        @Override
        public void endVisit(TypeDeclaration td, ClassScope s) {
            exitType();
        }

        @Override
        public boolean visit(TypeDeclaration td, BlockScope s) {
            return enterType(td);
        }

        @Override
        public void endVisit(TypeDeclaration td, BlockScope s) {
            exitType();
        }

        boolean enterMethod(AbstractMethodDeclaration md) {
            FMethod m = METHOD_OF.get(md);
            Ctx c = m != null ? m.ctx : new Ctx(file, typeStack.get(typeStack.size() - 1), null);
            if (md.arguments != null) {
                for (Argument a : md.arguments) {
                    c.declare(
                            new String(a.name),
                            declaredOrArray(a.type),
                            0,
                            Integer.MAX_VALUE);
                }
            }
            ctxStack.add(c);
            return true;
        }

        @Override
        public boolean visit(MethodDeclaration md, ClassScope s) {
            return enterMethod(md);
        }

        @Override
        public void endVisit(MethodDeclaration md, ClassScope s) {
            ctxStack.remove(ctxStack.size() - 1);
        }

        @Override
        public boolean visit(ConstructorDeclaration md, ClassScope s) {
            return enterMethod(md);
        }

        @Override
        public void endVisit(ConstructorDeclaration md, ClassScope s) {
            ctxStack.remove(ctxStack.size() - 1);
        }

        /** Ends of the open scopes: a name declared now is visible to the innermost one's end. */
        final List<Integer> scopeEnds = new ArrayList<>();

        final Set<Argument> catchArgs = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<Argument> lambdaArgs = Collections.newSetFromMap(new IdentityHashMap<>());

        /** A lambda written as a call argument, to the call's site and the argument's position. */
        final Map<LambdaExpression, Object[]> lambdaAt = new IdentityHashMap<>();

        /** A method reference written as a call argument, to the call's site and the position. */
        final Map<ReferenceExpression, Object[]> referenceAt = new IdentityHashMap<>();

        void local(String name, TExpr type, int from) {
            int end = scopeEnds.isEmpty() ? Integer.MAX_VALUE : scopeEnds.get(scopeEnds.size() - 1);
            ctx().declare(name, type, from, end);
        }

        boolean open(ASTNode n) {
            scopeEnds.add(n.sourceEnd);
            return true;
        }

        void close() {
            scopeEnds.remove(scopeEnds.size() - 1);
        }

        @Override
        public boolean visit(Block b, BlockScope s) {
            return open(b);
        }

        @Override
        public void endVisit(Block b, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(LambdaExpression l, BlockScope s) {
            boolean opened = open(l);
            Object[] at = lambdaAt.get(l);
            if (at != null && l.arguments() != null) {
                for (int i = 0; i < l.arguments().length; i++) {
                    Argument a = l.arguments()[i];
                    if (a.type == null) {
                        lambdaArgs.add(a);
                        local(
                                new String(a.name),
                                new LambdaParam((Site) at[0], (Integer) at[1], i),
                                a.sourceStart);
                    }
                }
            }
            return opened;
        }

        @Override
        public void endVisit(LambdaExpression l, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(ForStatement f, BlockScope s) {
            return open(f);
        }

        @Override
        public void endVisit(ForStatement f, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(ForeachStatement f, BlockScope s) {
            eachOf.put(f.elementVariable, f.collection);
            return open(f);
        }

        @Override
        public void endVisit(ForeachStatement f, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(SwitchStatement f, BlockScope s) {
            caseNames(f);
            return open(f);
        }

        @Override
        public boolean visit(SwitchExpression f, BlockScope s) {
            caseNames(f);
            return open(f);
        }

        @Override
        public void endVisit(SwitchExpression f, BlockScope s) {
            close();
        }

        /** A bare case label names a member of the selector's type: remember it with that owner. */
        private void caseNames(SwitchStatement f) {
            if (f.statements == null) {
                return;
            }
            for (var st : f.statements) {
                if (st instanceof CaseStatement c && c.constantExpressions != null) {
                    for (Expression e : c.constantExpressions) {
                        if (e instanceof SingleNameReference n) {
                            caseOwner.put(n, f.expression);
                        }
                    }
                }
            }
        }

        @Override
        public void endVisit(SwitchStatement f, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(TryStatement t, BlockScope s) {
            if (t.catchArguments != null) {
                for (int i = 0; i < t.catchArguments.length; i++) {
                    Argument a = t.catchArguments[i];
                    catchArgs.add(a);
                    TExpr ty = a.type == null ? new Unknown() : declared(a.type);
                    ctx().declare(
                                    new String(a.name),
                                    ty,
                                    a.sourceStart,
                                    t.catchBlocks[i].sourceEnd);
                }
            }
            return open(t);
        }

        @Override
        public void endVisit(TryStatement t, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(LocalDeclaration ld, BlockScope s) {
            String t = Names.typeName(ld.type);
            TExpr te;
            if (ld.type == null) {
                te = new Unknown();
            } else if (ld.type.dimensions() > 0) {
                te = declaredOrArray(ld.type);
            } else if ("var".equals(t)) {
                Expression over = eachOf.get(ld);
                te = over == null ? expr(ld.initialization) : new Element(expr(over));
            } else {
                te = declared(ld.type);
            }
            local(new String(ld.name), te, ld.sourceStart);
            return true;
        }

        @Override
        public boolean visit(Argument a, BlockScope s) {
            if (catchArgs.contains(a) || lambdaArgs.contains(a)) {
                return true;
            }
            if (a.type == null) {
                local(new String(a.name), new Unknown(), a.sourceStart);
            } else {
                local(new String(a.name), declaredOrArray(a.type), a.sourceStart);
            }
            return true;
        }

        /** A written type; an array type wraps the element type once per dimension. */
        private static TExpr declaredOrArray(TypeReference tr) {
            TExpr out = declared(tr);
            for (int i = 0; i < tr.dimensions(); i++) {
                out = new Array(out);
            }
            return out;
        }

        /** A written type, with its type arguments when it has any. */
        private static TExpr declared(TypeReference tr) {
            List<String> args = Names.typeArgs(tr);
            String name = Names.typePath(tr);
            return args.isEmpty() ? new Named(name) : new Applied(name, args);
        }

        /** What a for-each goes over, by its variable. */
        private final Map<LocalDeclaration, Expression> eachOf = new IdentityHashMap<>();

        Site site(MessageSend ms) {
            return siteOf.computeIfAbsent(ms, k -> new Site());
        }

        TExpr expr(Expression e) {
            if (e == null) {
                return new Unknown();
            }
            if (e instanceof MessageSend ms) {
                return new CallOf(site(ms));
            }
            if (e instanceof ArrayReference ar) {
                return new Element(expr(ar.receiver));
            }
            if (e instanceof FieldReference f) {
                return new FieldOf(expr(f.receiver), new String(f.token));
            }
            if (e instanceof ReferenceExpression r) {
                return new Function(
                        r.isConstructorReference() && r.lhs instanceof TypeReference made
                                ? declaredOrArray(made)
                                : new CallOf(refSite.computeIfAbsent(r, k -> new Site())));
            }
            if (e instanceof LambdaExpression l) {
                Expression body = result(l);
                return body == null ? new Unknown() : new Function(expr(body));
            }
            if (e instanceof ConditionalExpression c) {
                TExpr a = expr(c.valueIfTrue);
                TExpr b = expr(c.valueIfFalse);
                return c.valueIfTrue instanceof NullLiteral
                        ? b
                        : c.valueIfFalse instanceof NullLiteral ? a : new Either(a, b);
            }
            TExpr ref = reference(e);
            return ref != null ? ref : typed(e);
        }

        private final Map<ReferenceExpression, Site> refSite = new IdentityHashMap<>();

        /** What a lambda gives back: its expression, or that of the one return that ends its block. */
        private static Expression result(LambdaExpression l) {
            if (l.body instanceof Expression e) {
                return e;
            }
            Statement[] in = l.body instanceof Block b ? b.statements : null;
            return in != null && in.length > 0 && in[in.length - 1] instanceof ReturnStatement r ? r.expression : null;
        }

        /** A this, super or name; null when {@code e} is none of them. */
        private static TExpr reference(Expression e) {
            if (e instanceof SuperReference) {
                return new Super();
            }
            if (e instanceof ThisReference tr) {
                return tr.isImplicitThis() ? new Implicit() : new This();
            }
            if (e instanceof SingleNameReference n) {
                return new Name(new String(n.token), n.sourceStart);
            }
            if (e instanceof QualifiedNameReference q) {
                List<String> ids = new ArrayList<>();
                for (char[] t : q.tokens) {
                    ids.add(new String(t));
                }
                return new QName(ids, q.sourceStart);
            }
            return null;
        }

        /** A {@code +} with a string literal among its operands. */
        private static boolean concatenation(Expression e) {
            return e instanceof BinaryExpression b
                    && ((b.bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT)
                            == OperatorIds.PLUS
                    && (b.left instanceof StringLiteral
                            || b.right instanceof StringLiteral
                            || concatenation(b.left));
        }

        /** The type an expression builds or is written as, else unknown. */
        private static TExpr typed(Expression e) {
            if (e instanceof AllocationExpression a && a.type != null) {
                return declaredOrArray(a.type);
            }
            if (e instanceof CastExpression c && c.type != null) {
                return declaredOrArray(c.type);
            }
            if (e instanceof StringLiteral || concatenation(e)) {
                return new Named("String");
            }
            if (e instanceof ClassLiteralAccess c) {
                return new Applied("Class", Collections.singletonList(Names.written(c.type)));
            }
            return new Unknown();
        }

        /** A constructor call {@code new T(...)} is a call site named {@code <init>}. */
        private void allocation(AllocationExpression a) {
            Site site = new Site();
            site.ctx = ctx();
            site.line = line(a.type != null ? a.type.sourceStart : a.sourceStart);
            site.name = "<init>";
            if (a.type != null) {
                site.recv = new Named(Names.typePath(a.type));
            } else {
                // an enum constant with arguments builds its own enum
                site.recv = a.enumConstant != null ? new This() : new Unknown();
            }
            arguments(site, a.arguments);
            sites.add(site);
        }

        @Override
        public boolean visit(AllocationExpression a, BlockScope s) {
            if (!ctxStack.isEmpty()) {
                allocation(a);
            }
            return true;
        }

        /** {@code super(...)} and {@code this(...)} as written call a constructor. */
        @Override
        public boolean visit(ExplicitConstructorCall c, BlockScope s) {
            if (!c.isImplicitSuper()) {
                Site site = new Site();
                site.ctx = ctx();
                site.line = line(c.sourceStart);
                site.name = "<init>";
                site.recv = c.isSuperAccess() ? new Super() : new This();
                arguments(site, c.arguments);
                sites.add(site);
            }
            return true;
        }

        private void arguments(Site site, Expression[] args) {
            site.argc = args == null ? 0 : args.length;
            for (int i = 0; i < site.argc; i++) {
                site.args.add(expr(args[i]));
                if (args[i] instanceof LambdaExpression l) {
                    lambdaAt.put(l, new Object[] {site, i});
                } else if (args[i] instanceof ReferenceExpression r) {
                    referenceAt.put(r, new Object[] {site, i});
                }
            }
        }

        @Override
        public boolean visit(MessageSend ms, BlockScope s) {
            Site site = site(ms);
            site.ctx = ctx();
            // the exact engine's line: where the method name is, not where the expression starts
            site.line = line((int) (ms.nameSourcePosition >>> 32));
            site.name = new String(ms.selector);
            site.recv = expr(ms.receiver);
            arguments(site, ms.arguments);
            sites.add(site);
            return true;
        }

        @Override
        public boolean visit(ReferenceExpression re, BlockScope s) {
            Site site = refSite.computeIfAbsent(re, k -> new Site());
            site.ctx = ctx();
            site.line = line(re.sourceStart);
            site.name = re.isConstructorReference() ? "<init>" : new String(re.selector);
            site.argc = -1;
            site.methodRef = true;
            Expression lhs = re.lhs;
            if (lhs instanceof TypeReference tr) {
                site.recv = new Named(Names.typePath(tr));
            } else {
                site.recv = expr(lhs);
            }
            Object[] at = referenceAt.get(re);
            if (at != null && !re.isConstructorReference()) {
                // what the functional parameter hands the referenced method picks the overload
                site.args.add(new LambdaParam((Site) at[0], (Integer) at[1], 0));
            }
            sites.add(site);
            return true;
        }

        /** A written type, and each qualifier before it that may name an outer type. */
        void use(TypeReference tr) {
            if (ctxStack.isEmpty() || tr.getTypeName() == null) {
                return;
            }
            int line = line(tr.sourceStart);
            StringBuilder path = new StringBuilder();
            for (char[] token : tr.getTypeName()) {
                typeUse(path, new String(token), line, false);
            }
        }

        /** Appends the segment to the path and records it once per line. */
        private void typeUse(StringBuilder path, String simple, int line, boolean expression) {
            if (path.length() > 0) {
                path.append('.');
            }
            path.append(simple);
            if (!simple.isEmpty()
                    && Character.isUpperCase(simple.charAt(0))
                    && useKeys.add(path + ":" + line + ":" + expression)) {
                uses.add(new TypeUse(ctx(), line, simple, path.toString(), expression));
            }
        }

        /** The segments of a name in value position that may be types; a local never starts one. */
        private void namedUse(char[][] tokens, int pos) {
            if (ctxStack.isEmpty() || ctx().localAt(new String(tokens[0]), pos) != null) {
                return;
            }
            StringBuilder path = new StringBuilder();
            for (char[] token : tokens) {
                typeUse(path, new String(token), line(pos), true);
            }
        }

        @Override
        public boolean visit(SingleTypeReference tr, BlockScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(SingleTypeReference tr, ClassScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(QualifiedTypeReference tr, BlockScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(QualifiedTypeReference tr, ClassScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ParameterizedSingleTypeReference tr, BlockScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ParameterizedSingleTypeReference tr, ClassScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ParameterizedQualifiedTypeReference tr, BlockScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ParameterizedQualifiedTypeReference tr, ClassScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ArrayTypeReference tr, BlockScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ArrayTypeReference tr, ClassScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ArrayQualifiedTypeReference tr, BlockScope s) {
            use(tr);
            return true;
        }

        @Override
        public boolean visit(ArrayQualifiedTypeReference tr, ClassScope s) {
            use(tr);
            return true;
        }

        private final Map<SingleNameReference, Expression> caseOwner = new IdentityHashMap<>();

        /** A name that may be a member; a local or parameter is never one. */
        private void memberUse(String name, int pos, TExpr owner, int nameAt) {
            if (ctxStack.isEmpty() || (owner == null && ctx().localAt(name, pos) != null)) {
                return;
            }
            memberUses.add(new MemberUse(ctx(), line(nameAt), name, owner));
        }

        private boolean single(SingleNameReference n) {
            Expression sel = caseOwner.get(n);
            if (sel == null) {
                namedUse(new char[][] {n.token}, n.sourceStart);
            }
            memberUse(
                    new String(n.token),
                    n.sourceStart,
                    sel == null ? null : expr(sel),
                    n.sourceStart);
            return true;
        }

        private boolean qualified(QualifiedNameReference q) {
            namedUse(q.tokens, q.sourceStart);
            List<String> ids = new ArrayList<>();
            for (char[] t : q.tokens) {
                ids.add(new String(t));
            }
            for (int i = 1; i < ids.size(); i++) {
                TExpr owner =
                        i == 1
                                ? new Name(ids.get(0), q.sourceStart)
                                : new QName(List.copyOf(ids.subList(0, i)), q.sourceStart);
                memberUse(ids.get(i), q.sourceStart, owner, (int) (q.sourcePositions[i] >>> 32));
            }
            return true;
        }

        private boolean field(FieldReference f) {
            memberUse(
                    new String(f.token), 0, expr(f.receiver), (int) (f.nameSourcePosition >>> 32));
            return true;
        }

        @Override
        public boolean visit(SingleNameReference n, BlockScope s) {
            return single(n);
        }

        @Override
        public boolean visit(SingleNameReference n, ClassScope s) {
            return single(n);
        }

        @Override
        public boolean visit(QualifiedNameReference q, BlockScope s) {
            return qualified(q);
        }

        @Override
        public boolean visit(QualifiedNameReference q, ClassScope s) {
            return qualified(q);
        }

        @Override
        public boolean visit(FieldReference f, BlockScope s) {
            return field(f);
        }

        @Override
        public boolean visit(FieldReference f, ClassScope s) {
            return field(f);
        }

        @Override
        public boolean visit(FieldDeclaration fd, MethodScope s) {
            return true;
        }
    }

    @Override
    public List<FType> types(String simple) {
        return typesBySimple.getOrDefault(simple, List.of());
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

    FType type(String fqn, FFile from) {
        FType t = typesByFqn.get(fqn);
        return t != null || !from.test ? t : testTypesByFqn.get(fqn);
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

    public Set<String> packages() {
        return packages;
    }

    public List<String> configFiles() {
        return configFiles;
    }
}
