/*
 * Spike: fast by-name first tier.
 * NOTICE: resolution logic ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. Java extraction (java.js), name matching (name-matcher.js Java parts) and
 * import resolution (import-resolver.js Java parts) re-implemented in Java.
 */
package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.index.web.WebIndex;
import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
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
import org.eclipse.jdt.internal.compiler.ast.ArrayQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ArrayTypeReference;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.ForStatement;
import org.eclipse.jdt.internal.compiler.ast.ForeachStatement;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.LocalDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedSingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.SwitchStatement;
import org.eclipse.jdt.internal.compiler.ast.TryStatement;
import org.eclipse.jdt.internal.compiler.ast.SuperReference;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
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
            FFile file, List<Site> sites, List<TypeUse> uses, SpringRules.Result spring) {}

    final List<Route> routes = new ArrayList<>();
    boolean spring;

    public final String root;
    private final Path rootPath;
    private final Freshness freshness;
    private final Syntax syntax;

    /** Web files listed: parsed on ask by {@link #web}, never held. */
    private final List<String> webFiles = new ArrayList<>();

    private WebIndex web;

    final List<FFile> files = new ArrayList<>();

    /** Application and bootstrap config files outside test folders, relative to the root. */
    final List<String> configFiles = new ArrayList<>();

    final Map<String, List<FType>> typesBySimple = new HashMap<>();
    final Map<String, FType> typesByFqn = new HashMap<>();
    final Map<String, List<FMethod>> methodsByName = new HashMap<>();
    final Map<String, List<Site>> sitesByName = new HashMap<>();
    final Map<String, List<Site>> testSitesByName = new HashMap<>();
    final Map<String, List<TypeUse>> typeUses = new HashMap<>();
    final Set<String> packages = new TreeSet<>();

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
        for (Parsed p : parsed) {
            add(p);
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

    /** Bounds the constant rounds: a cycle never changes another round, a chain converges earlier. */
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

    private void add(Parsed p) {
        FFile file = p.file();
        if (file.test) {
            for (Site s : p.sites()) {
                testSitesByName.computeIfAbsent(s.name, k -> new ArrayList<>()).add(s);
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
        for (TypeUse u : p.uses()) {
            typeUses.computeIfAbsent(u.simple(), k -> new ArrayList<>()).add(u);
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
            t.isInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
            t.isAnnotation =
                    TypeDeclaration.kind(td.modifiers) == TypeDeclaration.ANNOTATION_TYPE_DECL;
            if (anon && td.allocation != null && td.allocation.type != null) {
                t.supers.add(Names.typeName(td.allocation.type));
            }
            if (td.superclass != null) {
                t.supers.add(Names.typeName(td.superclass));
            }
            if (td.superInterfaces != null) {
                for (TypeReference s : td.superInterfaces) {
                    t.supers.add(Names.typeName(s));
                }
            }
            return t;
        }

        private void addFields(FType t, TypeDeclaration td) {
            if (td.fields == null) {
                return;
            }
            for (FieldDeclaration f : td.fields) {
                if (f.type == null || f.name == null) {
                    continue;
                }
                String name = new String(f.name);
                t.fields.put(name, f.type.dimensions() > 0 ? null : Names.typeName(f.type));
                binder.field(t, f);
                String wire = SpringRules.writtenName(f.annotations, SpringRules.WIRE_NAMERS, src);
                if (wire != null) {
                    t.wires.put(name, wire);
                }
            }
        }

        private void addMethods(FType t, TypeDeclaration td) {
            // an annotation type has no member nodes
            if (td.methods == null || t.isAnnotation) {
                return;
            }
            for (AbstractMethodDeclaration md : td.methods) {
                if (!md.isClinit() && !md.isDefaultConstructor()) {
                    addMethod(t, md);
                }
            }
        }

        private void addMethod(FType t, AbstractMethodDeclaration md) {
            FMethod m = new FMethod();
            m.owner = t;
            m.name = md instanceof ConstructorDeclaration ? "<init>" : new String(md.selector);
            if (md instanceof MethodDeclaration mdd) {
                m.ret = returnType(mdd);
            }
            addParams(m, md);
            m.isStatic = md.isStatic();
            m.line = line(md.sourceStart);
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
            if (md instanceof MethodDeclaration) {
                binder.methodKeys(t, md, m.name);
                m.schedule = SpringRules.schedule(md.annotations, binder.src(), binder.consts());
            }
            m.mount = m.params.isEmpty() ? SpringFunctional.returnedLiteralCall(md) : null;
            m.ctx = new Ctx(file, t, m);
            t.methods.add(m);
            METHOD_OF.put(md, m);
        }

        private static String returnType(MethodDeclaration mdd) {
            return mdd.returnType == null || mdd.returnType.dimensions() > 0
                    ? null
                    : Names.typeName(mdd.returnType);
        }

        private static void addParams(FMethod m, AbstractMethodDeclaration md) {
            if (md.arguments == null) {
                return;
            }
            for (Argument a : md.arguments) {
                boolean array = a.type.dimensions() > 0 && !a.isVarArgs();
                m.params.add(Names.typeName(a.type) + (array ? "[]" : ""));
            }
            m.varargs = md.arguments[md.arguments.length - 1].isVarArgs();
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
                            a.type.dimensions() > 0
                                    ? new Unknown()
                                    : new Named(Names.typeName(a.type)),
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
            return open(l);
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
            return open(f);
        }

        @Override
        public void endVisit(ForeachStatement f, BlockScope s) {
            close();
        }

        @Override
        public boolean visit(SwitchStatement f, BlockScope s) {
            return open(f);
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
                    TExpr ty = a.type == null ? new Unknown() : new Named(Names.typeName(a.type));
                    ctx().declare(new String(a.name), ty, a.sourceStart, t.catchBlocks[i].sourceEnd);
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
            if (ld.type == null || ld.type.dimensions() > 0) {
                te = new Unknown();
            } else if ("var".equals(t)) {
                te = expr(ld.initialization);
            } else {
                te = new Named(t);
            }
            local(new String(ld.name), te, ld.sourceStart);
            return true;
        }

        @Override
        public boolean visit(Argument a, BlockScope s) {
            if (catchArgs.contains(a)) {
                return true;
            }
            if (a.type == null) {
                local(new String(a.name), new Unknown(), a.sourceStart);
            } else if (a.type.dimensions() == 0) {
                local(new String(a.name), new Named(Names.typeName(a.type)), a.sourceStart);
            }
            return true;
        }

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
            if (e instanceof FieldReference f) {
                return new FieldOf(expr(f.receiver), new String(f.token));
            }
            TExpr ref = reference(e);
            return ref != null ? ref : typed(e);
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

        /** The type an expression builds or is written as, else unknown. */
        private static TExpr typed(Expression e) {
            if (e instanceof AllocationExpression a && a.type != null) {
                return new Named(Names.typeName(a.type));
            }
            if (e instanceof CastExpression c && c.type != null) {
                return new Named(Names.typeName(c.type));
            }
            if (e instanceof StringLiteral) {
                return new Named("String");
            }
            if (e instanceof ClassLiteralAccess) {
                return new Named("Class");
            }
            return new Unknown();
        }

        @Override
        public boolean visit(MessageSend ms, BlockScope s) {
            Site site = site(ms);
            site.ctx = ctx();
            // the exact engine's line: where the method name is, not where the expression starts
            site.line = line((int) (ms.nameSourcePosition >>> 32));
            site.name = new String(ms.selector);
            site.argc = ms.arguments == null ? 0 : ms.arguments.length;
            site.recv = expr(ms.receiver);
            if (ms.arguments != null) {
                for (Expression a : ms.arguments) {
                    site.args.add(expr(a));
                }
            }
            sites.add(site);
            return true;
        }

        @Override
        public boolean visit(ReferenceExpression re, BlockScope s) {
            Site site = new Site();
            site.ctx = ctx();
            site.line = line(re.sourceStart);
            site.name = re.isConstructorReference() ? "<init>" : new String(re.selector);
            site.argc = -1;
            site.methodRef = true;
            Expression lhs = re.lhs;
            if (lhs instanceof TypeReference tr) {
                site.recv = new Named(Names.typeName(tr));
            } else {
                site.recv = expr(lhs);
            }
            sites.add(site);
            return true;
        }

        void use(TypeReference tr) {
            if (ctxStack.isEmpty()) {
                return;
            }
            String n = Names.typeName(tr);
            int line = line(tr.sourceStart);
            if (useKeys.add(n + ":" + line)) {
                uses.add(new TypeUse(ctx(), line, n));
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

        @Override
        public boolean visit(FieldDeclaration fd, MethodScope s) {
            return true;
        }
    }

    @Override
    public List<FType> types(String simple) {
        return typesBySimple.getOrDefault(simple, List.of());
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
