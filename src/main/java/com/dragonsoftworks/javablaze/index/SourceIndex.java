/*
 * Spike: fast by-name first tier.
 * NOTICE: resolution logic ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. Java extraction (java.js), name matching (name-matcher.js Java parts) and
 * import resolution (import-resolver.js Java parts) re-implemented in Java.
 */
package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Bind;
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
import com.dragonsoftworks.javablaze.packs.spring.SpringFunctional;
import com.dragonsoftworks.javablaze.packs.spring.SpringMounts;
import com.dragonsoftworks.javablaze.packs.spring.SpringRules;
import com.dragonsoftworks.javablaze.packs.support.GeneratedSources;
import com.dragonsoftworks.javablaze.packs.support.Names;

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
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.LocalDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedSingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.RecordComponent;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListMap;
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
    int failures;

    /** Files not indexed: relative path to exception class name, sorted by path. */
    final Map<String, String> notIndexed = new ConcurrentSkipListMap<>();

    private SourceIndex(Path root) {
        this.root = root.toString();
        this.rootPath = root;
        this.freshness = new Freshness(root);
    }

    /** Parses every listed file on {@code threads} threads and assembles the index. */
    public static SourceIndex build(Path root, int threads)
            throws IOException, InterruptedException {
        Sources.Listing listing = Sources.list(root);
        SourceIndex index = new SourceIndex(root);
        index.freshness.recordDirs(listing);
        for (String rel : listing.configs()) {
            index.configFiles.add(rel);
            index.freshness.record(rel, false);
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Parsed>> futures = new ArrayList<>();
        for (String rel : listing.sources()) {
            futures.add(pool.submit(() -> index.parseListed(rel)));
        }
        List<Parsed> parsed = new ArrayList<>();
        List<Parsed> generated = new ArrayList<>();
        for (Future<Parsed> f : futures) {
            try {
                Parsed p = f.get();
                if (p == null) {
                    index.failures++;
                } else if (Sources.isGenerated(p.file().path)) {
                    generated.add(p);
                } else {
                    parsed.add(p);
                }
            } catch (ExecutionException e) {
                index.failures++;
            }
        }
        pool.shutdown();
        index.assemble(parsed, generated);
        return index;
    }

    private Parsed parseListed(String rel) {
        try {
            // stat before the read: a change during the read shows at the next check
            byte[] bytes = freshness.record(rel, true);
            // a parser that met a syntax error skips the bodies of later files: one per file
            String text =
                    StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return extract(parser(), rel, text);
        } catch (RuntimeException | IOException e) {
            notIndexed.put(rel, e.getClass().getSimpleName());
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
        if (!spring) {
            return;
        }
        List<SpringRules.Result> results = inherit(project);
        for (SpringRules.Result r : results) {
            routes.addAll(r.routes);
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
        Map<String, SpringRules.TypeFacts> ctx =
                SpringRules.context(
                        parsed.stream().map(Parsed::spring).filter(Objects::nonNull)::iterator);
        List<SpringRules.Result> out = new ArrayList<>();
        for (Parsed p : parsed) {
            SpringRules.Result first = p.spring();
            if (first != null && first.inheritCandidate) {
                first = reread(p.file(), ctx, first);
            }
            if (first != null) {
                out.add(first);
            }
        }
        return out;
    }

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
            int[] ends =
                    result.lineSeparatorPositions == null
                            ? new int[0]
                            : result.lineSeparatorPositions;
            return SpringRules.extract(
                    cu,
                    f.path.replace('\\', '/'),
                    chars,
                    pos -> Util.getLineNumber(pos, ends, 0, ends.length - 1),
                    ctx);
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
        Map<String, String> settings = new HashMap<>();
        settings.put(CompilerOptions.OPTION_Source, "21");
        settings.put(CompilerOptions.OPTION_Compliance, "21");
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
    static Parsed extract(Parser parser, String path, String source) {
        char[] chars = source.toCharArray();
        CompilationUnit unit = new CompilationUnit(chars, path, "UTF-8");
        CompilationResult result = new CompilationResult(unit, 0, 1, 100);
        CompilationUnitDeclaration cu = parser.parse(unit, result);
        FFile file = new FFile(path);
        file.test = Sources.isTest(path);
        if (cu.currentPackage != null) {
            file.pkg = join(cu.currentPackage.tokens);
        }
        if (cu.imports != null) {
            for (ImportReference imp : cu.imports) {
                String name = join(imp.tokens);
                boolean star = (imp.bits & ASTNode.OnDemand) != 0;
                if (imp.isStatic()) {
                    if (star) {
                        file.staticOwners.add(last(name));
                    } else {
                        String owner = name.substring(0, Math.max(0, name.lastIndexOf('.')));
                        file.staticMembers.put(last(name), last(owner));
                    }
                } else if (star) {
                    file.demand.add(name);
                } else {
                    file.single.put(last(name), name);
                }
            }
        }
        Extractor ex =
                new Extractor(
                        file,
                        result.lineSeparatorPositions == null
                                ? new int[0]
                                : result.lineSeparatorPositions,
                        chars);
        cu.traverse(ex, cu.scope);
        String slashed = path.replace('\\', '/');
        return new Parsed(
                file, ex.sites, ex.uses, SpringRules.extract(cu, slashed, chars, ex::line));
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

    public static String last(String dotted) {
        return dotted.substring(dotted.lastIndexOf('.') + 1);
    }

    private static final Set<String> LOMBOK_ALL = Set.of("Data", "Value");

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

        Extractor(FFile file, int[] lineEnds, char[] src) {
            this.file = file;
            this.lineEnds = lineEnds;
            this.src = src;
        }

        int line(int pos) {
            return Util.getLineNumber(pos, lineEnds, 0, lineEnds.length - 1);
        }

        Ctx ctx() {
            return ctxStack.get(ctxStack.size() - 1);
        }

        boolean enterType(TypeDeclaration td) {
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
            t.annotations.addAll(annotationNames(td.annotations));
            t.configPrefix = configPrefix(td);
            consts.putAll(SpringRules.stringConsts(td, src));
            typeBinds(t, td);
            t.beanName = SpringRules.writtenName(td.annotations, SpringRules.BEAN_NAMERS, src);
            if (td.fields != null) {
                for (FieldDeclaration f : td.fields) {
                    if (f.type != null && f.name != null) {
                        t.fields.put(
                                new String(f.name),
                                f.type.dimensions() > 0 ? null : Names.typeName(f.type));
                        bind(t, f);
                        String wire =
                                SpringRules.writtenName(
                                        f.annotations, SpringRules.WIRE_NAMERS, src);
                        if (wire != null) {
                            t.wires.put(new String(f.name), wire);
                        }
                    }
                }
            }
            typeStack.add(t);
            file.types.add(t);
            ctxStack.add(new Ctx(file, t, null));
            // codegraph makes no member nodes for an annotation type
            if (td.methods != null && !t.isAnnotation) {
                for (AbstractMethodDeclaration md : td.methods) {
                    if (md.isClinit() || md.isDefaultConstructor()) {
                        continue;
                    }
                    FMethod m = new FMethod();
                    m.owner = t;
                    m.name =
                            md instanceof ConstructorDeclaration
                                    ? "<init>"
                                    : new String(md.selector);
                    if (md instanceof MethodDeclaration mdd) {
                        m.ret =
                                mdd.returnType == null || mdd.returnType.dimensions() > 0
                                        ? null
                                        : Names.typeName(mdd.returnType);
                    }
                    if (md.arguments != null) {
                        for (Argument a : md.arguments) {
                            m.params.add(
                                    Names.typeName(a.type)
                                            + (a.type.dimensions() > 0 && !a.isVarArgs()
                                                    ? "[]"
                                                    : ""));
                        }
                        m.varargs = md.arguments[md.arguments.length - 1].isVarArgs();
                    }
                    m.isStatic = md.isStatic();
                    m.isPrivate =
                            (md.modifiers
                                            & org.eclipse.jdt.internal.compiler.classfmt
                                                    .ClassFileConstants.AccPrivate)
                                    != 0;
                    m.line = line(md.sourceStart);
                    m.annotations.addAll(annotationNames(md.annotations));
                    m.listens.addAll(SpringRules.listenedClasses(md.annotations));
                    if (md instanceof MethodDeclaration) {
                        methodBinds(t, md, m.name);
                    }
                    m.mount = m.params.isEmpty() ? SpringFunctional.returnedLiteralCall(md) : null;
                    m.ctx = new Ctx(file, t, m);
                    t.methods.add(m);
                    METHOD_OF.put(md, m);
                }
            }
            lombok(td, t);
            return true;
        }

        private String configPrefix(TypeDeclaration td) {
            if (td.annotations != null) {
                for (Annotation a : td.annotations) {
                    String prefix = SpringRules.configPrefix(a, src);
                    if (prefix != null) {
                        return prefix;
                    }
                }
            }
            return null;
        }

        /** A field is bound by its own @Value key, else by the type's prefix and its kebab name. */
        /** Keys a type's conditions read, bound to the type's own name. */
        private void typeBinds(FType t, TypeDeclaration td) {
            if (td.annotations != null) {
                for (Annotation a : td.annotations) {
                    for (String key : SpringRules.valueKeys(a, src, consts)) {
                        t.binds.add(new Bind(t.simple, key, line(a.sourceStart)));
                    }
                }
            }
        }

        /** Keys a method's annotations read (schedules), bound to the method's name. */
        private void methodBinds(FType t, AbstractMethodDeclaration md, String name) {
            if (md.annotations != null) {
                for (Annotation a : md.annotations) {
                    String simple = Names.typeName(a.type);
                    if ("Scheduled".equals(simple)
                            && !SpringRules.backgroundAnnotation(file, simple)) {
                        continue;
                    }
                    for (String key : SpringRules.valueKeys(a, src, consts)) {
                        t.binds.add(new Bind(name, key, line(a.sourceStart)));
                    }
                }
            }
        }

        private void bind(FType t, FieldDeclaration f) {
            String name = new String(f.name);
            int line = line(f.sourceStart);
            if (f.annotations != null) {
                for (Annotation a : f.annotations) {
                    List<String> keys = SpringRules.valueKeys(a, src, consts);
                    if (!keys.isEmpty()) {
                        t.binds.add(new Bind(name, keys.get(0), line));
                        return;
                    }
                }
            }
            if (t.configPrefix != null && !f.isStatic()) {
                t.binds.add(new Bind(name, t.configPrefix + "." + kebab(name), line));
            }
        }

        private static String kebab(String camel) {
            StringBuilder b = new StringBuilder();
            for (char c : camel.toCharArray()) {
                if (Character.isUpperCase(c)) {
                    b.append('-').append(Character.toLowerCase(c));
                } else {
                    b.append(c);
                }
            }
            return b.toString();
        }

        final Map<AbstractMethodDeclaration, FMethod> METHOD_OF = new IdentityHashMap<>();

        void lombok(TypeDeclaration td, FType t) {
            boolean all = t.annotations.stream().anyMatch(LOMBOK_ALL::contains);
            boolean getter = all || t.annotations.contains("Getter");
            boolean setter = t.annotations.contains("Data") || t.annotations.contains("Setter");
            Set<String> taken = new HashSet<>();
            for (FMethod m : t.methods) {
                taken.add(m.name + "/" + m.params.size());
            }
            // codegraph's record members and Lombok class-level methods (NodeWalker emits the
            // nodes)
            if (td.recordComponents != null) {
                for (RecordComponent rc : td.recordComponents) {
                    String name = new String(rc.name);
                    String ty =
                            rc.type == null || rc.type.dimensions() > 0
                                    ? null
                                    : Names.typeName(rc.type);
                    t.fields.putIfAbsent(name, ty);
                    FMethod acc = synth(t, name, List.of(), ty, line(rc.sourceStart), taken);
                    if (acc != null) {
                        acc.recordAccessor = true;
                    }
                }
            }
            int nameLine = line(td.sourceStart);
            boolean value = t.annotations.contains("Value");
            boolean data = t.annotations.contains("Data");
            if (t.annotations.contains("Builder") || t.annotations.contains("SuperBuilder")) {
                synth(t, "builder", List.of(), null, nameLine, taken);
            }
            if (data || value || t.annotations.contains("ToString")) {
                synth(t, "toString", List.of(), "String", nameLine, taken);
            }
            if (data || value || t.annotations.contains("EqualsAndHashCode")) {
                synth(t, "equals", List.of("Object"), "boolean", nameLine, taken);
                synth(t, "hashCode", List.of(), "int", nameLine, taken);
            }
            if (td.fields == null) {
                return;
            }
            for (FieldDeclaration f : td.fields) {
                if (f.type == null || f.name == null || f.isStatic()) {
                    continue;
                }
                Set<String> fa = new LinkedHashSet<>(annotationNames(f.annotations));
                String name = new String(f.name);
                String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
                boolean bool = "boolean".equals(Names.typeName(f.type)) && f.type.dimensions() == 0;
                boolean fin =
                        (f.modifiers
                                        & org.eclipse.jdt.internal.compiler.classfmt
                                                .ClassFileConstants.AccFinal)
                                != 0;
                if (getter || fa.contains("Getter")) {
                    // regex: tests a field name for the boolean getter prefix, not code text
                    String g = bool ? (name.matches("is[A-Z].*") ? name : "is" + cap) : "get" + cap;
                    synth(t, g, List.of(), Names.typeName(f.type), line(f.sourceStart), taken);
                }
                if ((setter || fa.contains("Setter")) && !fin) {
                    // regex: tests a field name for the boolean getter prefix, not code text
                    String base = bool && name.matches("is[A-Z].*") ? name.substring(2) : cap;
                    synth(
                            t,
                            "set" + base,
                            List.of(Names.typeName(f.type)),
                            null,
                            line(f.sourceStart),
                            taken);
                }
            }
        }

        FMethod synth(
                FType t,
                String name,
                List<String> params,
                String ret,
                int line,
                Set<String> taken) {
            if (!taken.add(name + "/" + params.size())) {
                return null;
            }
            FMethod m = new FMethod();
            m.owner = t;
            m.name = name;
            m.params.addAll(params);
            m.ret = ret;
            m.lombok = true;
            m.line = line;
            m.ctx = new Ctx(file, t, m);
            t.methods.add(m);
            return m;
        }

        static List<String> annotationNames(Annotation[] anns) {
            List<String> out = new ArrayList<>();
            if (anns != null) {
                for (Annotation a : anns) {
                    out.add(Names.typeName(a.type));
                }
            }
            return out;
        }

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
                    c.locals.put(
                            new String(a.name),
                            a.type.dimensions() > 0
                                    ? new Unknown()
                                    : new Named(Names.typeName(a.type)));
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

        void local(String name, TExpr type) {
            Map<String, TExpr> locals = ctx().locals;
            TExpr old = locals.putIfAbsent(name, type);
            if (old != null && !old.equals(type)) {
                locals.put(name, new Unknown());
            }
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
            local(new String(ld.name), te);
            return true;
        }

        @Override
        public boolean visit(Argument a, BlockScope s) {
            if (a.type == null) {
                local(new String(a.name), new Unknown());
            } else if (a.type.dimensions() == 0) {
                local(new String(a.name), new Named(Names.typeName(a.type)));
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
            if (e instanceof SuperReference) {
                return new Super();
            }
            if (e instanceof ThisReference tr) {
                return tr.isImplicitThis() ? new Implicit() : new This();
            }
            if (e instanceof SingleNameReference n) {
                return new Name(new String(n.token));
            }
            if (e instanceof QualifiedNameReference q) {
                List<String> ids = new ArrayList<>();
                for (char[] t : q.tokens) {
                    ids.add(new String(t));
                }
                return new QName(ids);
            }
            if (e instanceof FieldReference f) {
                return new FieldOf(expr(f.receiver), new String(f.token));
            }
            if (e instanceof MessageSend ms) {
                return new CallOf(site(ms));
            }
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

    public FType typeByFqn(String fqn) {
        return typesByFqn.get(fqn);
    }

    public Set<String> packages() {
        return packages;
    }

    public List<String> configFiles() {
        return configFiles;
    }

    /** Files not indexed: relative path to exception class name, sorted by path. */
    public Map<String, String> notIndexed() {
        return notIndexed;
    }

    /** Whether the project uses Spring. */
    public boolean usesSpring() {
        return spring;
    }

    /** Files that failed to parse or read. */
    public int failures() {
        return failures;
    }
}
