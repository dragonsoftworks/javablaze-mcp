import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.verbs.Grammar;
import com.sun.source.tree.*;
import com.sun.source.util.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

import javax.lang.model.element.*;
import javax.lang.model.type.*;
import javax.lang.model.util.*;
import javax.tools.*;

/**
 * Scores javablaze on one checkout against javac, which resolves every name with the full class
 * path.
 *
 * <p>java -cp javablaze-mcp.jar corpus/audit/Audit.java ROOT CLASSPATH_FILE [misses per group]
 * [group]
 *
 * <p>A use counts by the declaration around it, so several uses in one method are one row. Only
 * files git tracks are scored. Precision: rows javac confirms. Recall: uses javac knows that have a
 * row.
 */
public final class Audit {
    record Decl(String file, int line, int end, String name, Element element) {}

    record Use(String file, int line) {}

    static final Map<String, NavigableMap<Integer, List<Decl>>> spans = new HashMap<>();
    static final Map<Element, Decl> decls = new LinkedHashMap<>();
    static final Map<Element, Set<Use>> uses = new HashMap<>();
    static final Map<Element, Set<Element>> callees = new HashMap<>();
    static final Map<Element, Integer> typeStart = new HashMap<>();

    /** The first and last line of a declaration, its Javadoc and annotations included. */
    static final Map<Element, String> wholes = new HashMap<>();

    static Types types;
    static Elements elements;
    static Path root;
    static Grammar grammar;
    static int show;
    static String only;
    static final List<String> summary = new ArrayList<>();

    /**
     * Hits, wrong rows and missed uses of one group, and how many questions had a perfect answer.
     */
    static final class Score {
        final String name;
        int hit, wrong, missed, asked, perfect;
        final List<String> misses = new ArrayList<>();

        Score(String name) {
            this.name = name;
        }

        void add(String question, Set<String> want, Set<String> allowed, Set<String> got) {
            asked++;
            Set<String> bad = new TreeSet<>(got);
            bad.removeAll(allowed);
            bad.removeAll(want);
            Set<String> gone = new TreeSet<>(want);
            gone.removeAll(got);
            hit += want.size() - gone.size();
            wrong += bad.size();
            missed += gone.size();
            if (bad.isEmpty() && gone.isEmpty()) {
                perfect++;
            } else {
                bad.forEach(b -> misses.add("  WRONG  " + question + "  ->  " + b));
                gone.forEach(g -> misses.add("  MISSED " + question + "  ->  " + g));
            }
        }

        void print() {
            if (asked == 0 || (only != null && !name.startsWith(only))) {
                return;
            }
            double p = hit + wrong == 0 ? 100 : 100.0 * hit / (hit + wrong);
            double r = hit + missed == 0 ? 100 : 100.0 * hit / (hit + missed);
            System.out.printf(
                    "%-24s precision %5.1f  recall %5.1f  perfect answers %5.1f%% of %d%n",
                    name, p, r, 100.0 * perfect / asked, asked);
            Collections.shuffle(misses, new Random(7));
            misses.stream().limit(show).forEach(System.out::println);
        }
    }

    public static void main(String[] args) throws Exception {
        root = Path.of(args[0]).toRealPath();
        show = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        only = args.length > 3 ? args[3] : null;
        List<String> files = tracked(root);
        truth(root, files, Files.readString(Path.of(args[1])).strip());
        long t = System.nanoTime();
        grammar = new Grammar(SourceIndex.build(root, 4));
        System.out.printf(
                "%s: %d files, index %d ms%n",
                root.getFileName(), files.size(), (System.nanoTime() - t) / 1_000_000);
        Set<String> known = new HashSet<>(files);
        methods(known);
        fields(known);
        typesUsed(known);
        calls();
        source();
        config(known);
        search();
        entryPoints(known);
    }

    static List<String> tracked(Path root) throws IOException {
        Process p = new ProcessBuilder("git", "-C", root.toString(), "ls-files", "*.java").start();
        try (var in = p.inputReader()) {
            return in.lines()
                    .filter(f ->
                            !f.endsWith("-info.java")
                                    && !f.startsWith("testdata/")
                                    && Files.exists(root.resolve(f)))
                    .toList();
        }
    }

    // ---- truth

    static void truth(Path root, List<String> files, String classpath) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        StandardJavaFileManager fm = javac.getStandardFileManager(null, null, null);
        boolean lombok = classpath.contains("/lombok/");
        DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
        List<String> options =
                new ArrayList<>(
                        List.of(
                                "-classpath",
                                classpath,
                                "-Xmaxerrs",
                                "100000",
                                "-parameters",
                                "-XDshould-stop.ifError=FLOW",
                                lombok ? "-proc:full" : "-proc:none"));
        JavacTask task =
                (JavacTask)
                        javac.getTask(
                                null,
                                fm,
                                problems,
                                options,
                                null,
                                fm.getJavaFileObjectsFromPaths(
                                        files.stream().map(root::resolve).toList()));
        types = task.getTypes();
        elements = task.getElements();
        List<CompilationUnitTree> units = new ArrayList<>();
        task.parse().forEach(units::add);
        task.analyze();
        long errors =
                problems.getDiagnostics().stream()
                        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                        .count();
        System.out.println("javac errors: " + errors);
        problems.getDiagnostics().stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                .limit(show > 0 ? 5 : 0)
                .forEach(d ->
                        System.out.println("  " + d.toString().lines().findFirst().orElse("")));
        Trees trees = Trees.instance(task);
        for (CompilationUnitTree cu : units) {
            new Declare(trees, cu, root.relativize(Path.of(cu.getSourceFile().toUri())).toString())
                    .scan(cu, null);
        }
        for (CompilationUnitTree cu : units) {
            new Collect(trees, cu, root.relativize(Path.of(cu.getSourceFile().toUri())).toString())
                    .scan(cu, null);
        }
    }

    static String display(TypeElement t) {
        return t.getEnclosingElement() instanceof TypeElement o
                ? display(o) + "." + t.getSimpleName()
                : t.getSimpleName().toString();
    }

    static boolean named(Element e) {
        for (Element x = e;
                x != null && x.getKind() != ElementKind.PACKAGE;
                x = x.getEnclosingElement()) {
            if (x instanceof TypeElement t
                    && t.getNestingKind() != NestingKind.TOP_LEVEL
                    && t.getNestingKind() != NestingKind.MEMBER) {
                return false;
            }
        }
        return true;
    }

    /** Every named declaration with its lines. */
    static final class Declare extends TreePathScanner<Void, Void> {
        final Trees trees;
        final CompilationUnitTree cu;
        final String file;
        final CharSequence text;

        Declare(Trees trees, CompilationUnitTree cu, String file) throws IOException {
            this.trees = trees;
            this.cu = cu;
            this.file = file;
            this.text = cu.getSourceFile().getCharContent(true);
        }

        int line(long pos) {
            return (int) cu.getLineMap().getLineNumber(pos);
        }

        /**
         * The line of the declared name: the first time it stands as a word after the modifiers.
         */
        int nameLine(Tree tree, ModifiersTree mods, String name) {
            SourcePositions sp = trees.getSourcePositions();
            long from = Math.max(sp.getStartPosition(cu, tree), sp.getEndPosition(cu, mods));
            Matcher m =
                    Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])")
                            .matcher(text);
            return line(m.find((int) Math.max(0, from)) ? m.start() : from);
        }

        void add(Tree tree, ModifiersTree mods, String word, String name, boolean span) {
            Element e = trees.getElement(getCurrentPath());
            long start = trees.getSourcePositions().getStartPosition(cu, tree);
            long end = trees.getSourcePositions().getEndPosition(cu, tree);
            if (e == null || start < 0 || end < 0 || !named(e)) {
                return;
            }
            Decl d = new Decl(file, nameLine(tree, mods, word), line(end), name, e);
            decls.putIfAbsent(e, d);
            long first =
                    trees.getDocComment(getCurrentPath()) == null
                            ? start
                            : text.toString().lastIndexOf("/**", (int) start);
            int top = line(first);
            String[] rows = text.toString().split("\n", -1);
            // line comments right above belong to it
            while (top > 1 && rows[top - 2].strip().startsWith("//")) {
                top--;
            }
            wholes.putIfAbsent(e, top + "-" + line(end));
            if (span) {
                spans.computeIfAbsent(file, k -> new TreeMap<>())
                        .computeIfAbsent(line(start), k -> new ArrayList<>())
                        .add(d);
            }
        }

        @Override
        public Void visitClass(ClassTree c, Void v) {
            if (trees.getElement(getCurrentPath()) instanceof TypeElement t
                    && !c.getSimpleName().isEmpty()) {
                add(c, c.getModifiers(), c.getSimpleName().toString(), display(t), true);
            }
            return super.visitClass(c, v);
        }

        @Override
        public Void visitMethod(MethodTree m, Void v) {
            if (trees.getElement(getCurrentPath()) instanceof ExecutableElement x
                    && !generated(trees, cu, getCurrentPath(), m)) {
                TypeElement o = (TypeElement) x.getEnclosingElement();
                String word =
                        x.getKind() == ElementKind.CONSTRUCTOR
                                ? o.getSimpleName().toString()
                                : x.getSimpleName().toString();
                add(m, m.getModifiers(), word, display(o) + "." + x.getSimpleName(), true);
            }
            return super.visitMethod(m, v);
        }

        @Override
        public Void visitVariable(VariableTree f, Void v) {
            Element e = trees.getElement(getCurrentPath());
            if (e != null
                    && (e.getKind().isField())
                    && e.getEnclosingElement() instanceof TypeElement o) {
                add(
                        f,
                        f.getModifiers(),
                        f.getName().toString(),
                        display(o) + "." + f.getName(),
                        false);
            }
            return super.visitVariable(f, v);
        }
    }

    /**
     * A default constructor or record member that javac adds has the position of its class or no
     * end.
     */
    static boolean generated(Trees trees, CompilationUnitTree cu, TreePath path, MethodTree m) {
        Element e = trees.getElement(path);
        if (e == null || elements.getOrigin(e) != Elements.Origin.EXPLICIT) {
            return true;
        }
        SourcePositions sp = trees.getSourcePositions();
        long start = sp.getStartPosition(cu, m);
        long end = sp.getEndPosition(cu, m);
        if (start < 0 || end < 0) {
            return true;
        }
        // Lombok gives its members the place of the annotation or the field
        String name =
                m.getName().contentEquals("<init>")
                        ? e.getEnclosingElement().getSimpleName().toString()
                        : m.getName().toString();
        try {
            String own =
                    cu.getSourceFile()
                            .getCharContent(true)
                            .subSequence((int) start, (int) end)
                            .toString();
            return !Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "\\s*[({]")
                            .matcher(own)
                            .find()
                    || Pattern.compile(
                                    "(?<![\\w$])(class|record|enum|interface)\\s+"
                                            + Pattern.quote(name)
                                            + "(?![\\w$])")
                            .matcher(own)
                            .find();
        } catch (IOException x) {
            return true;
        }
    }

    /** The field a Lombok getter, setter or wither stands for. */
    static boolean accessorOf(ExecutableElement m, Element field) {
        String n = m.getSimpleName().toString();
        String f = field.getSimpleName().toString();
        String bare =
                f.startsWith("is") && f.length() > 2 && Character.isUpperCase(f.charAt(2))
                        ? f.substring(2)
                        : f;
        return !decls.containsKey(m)
                && (n.equals(f)
                        || Stream.of("get", "is", "set", "with")
                                .anyMatch(p ->
                                        n.equalsIgnoreCase(p + f) || n.equalsIgnoreCase(p + bare)));
    }

    /** Every resolved use. */
    static final class Collect extends TreePathScanner<Void, Void> {
        final Trees trees;
        final CompilationUnitTree cu;
        final String file;
        final CharSequence text;

        Collect(Trees trees, CompilationUnitTree cu, String file) throws IOException {
            this.trees = trees;
            this.cu = cu;
            this.file = file;
            this.text = cu.getSourceFile().getCharContent(true);
        }

        void use(Element e, Tree at) {
            long end = trees.getSourcePositions().getEndPosition(cu, at);
            long start = trees.getSourcePositions().getStartPosition(cu, at);
            if (e == null || start < 0 || end < 0) {
                return;
            }
            // the name closes an identifier or a member select
            long pos =
                    at instanceof MemberSelectTree || at instanceof MemberReferenceTree
                            ? Math.max(start, end - 1)
                            : start;
            uses.computeIfAbsent(e, k -> new LinkedHashSet<>())
                    .add(new Use(file, (int) cu.getLineMap().getLineNumber(pos)));
            if (e instanceof ExecutableElement) {
                for (TreePath p = getCurrentPath(); p != null; p = p.getParentPath()) {
                    if (p.getLeaf() instanceof MethodTree) {
                        Element by = trees.getElement(p);
                        if (by != null && named(by)) {
                            callees.computeIfAbsent(by, k -> new LinkedHashSet<>()).add(e);
                            break;
                        }
                    }
                }
            }
        }

        @Override
        public Void visitImport(ImportTree i, Void v) {
            return null;
        }

        @Override
        public Void visitPackage(PackageTree p, Void v) {
            return null;
        }

        @Override
        public Void visitMethod(MethodTree m, Void v) {
            return generated(trees, cu, getCurrentPath(), m) ? null : super.visitMethod(m, v);
        }

        @Override
        public Void visitIdentifier(IdentifierTree i, Void v) {
            Element e = trees.getElement(getCurrentPath());
            long start = trees.getSourcePositions().getStartPosition(cu, i);
            // an implicit super() and an inferred type have no text of their own
            boolean written =
                    start >= 0 && text.toString().startsWith(i.getName().toString(), (int) start);
            if (written && e != null && relevant(e)) {
                use(e, i);
            }
            return super.visitIdentifier(i, v);
        }

        static boolean relevant(Element e) {
            return e instanceof TypeElement
                    || e instanceof ExecutableElement
                    || e.getKind().isField();
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree s, Void v) {
            Element e = trees.getElement(getCurrentPath());
            if (e != null && relevant(e)) {
                use(e, s);
            }
            return super.visitMemberSelect(s, v);
        }

        @Override
        public Void visitMemberReference(MemberReferenceTree r, Void v) {
            use(trees.getElement(getCurrentPath()), r);
            return super.visitMemberReference(r, v);
        }

        @Override
        public Void visitNewClass(NewClassTree n, Void v) {
            Element e = trees.getElement(getCurrentPath());
            if (n.getClassBody() != null
                    && e instanceof ExecutableElement x
                    && !named(x)
                    && ((TypeElement) x.getEnclosingElement()).getSuperclass()
                            instanceof DeclaredType d) {
                // an anonymous class calls the constructor of its superclass
                int argc = n.getArguments().size();
                e =
                        ElementFilter.constructorsIn(d.asElement().getEnclosedElements()).stream()
                                .filter(c -> c.getParameters().size() == argc)
                                .findFirst()
                                .orElse(null);
            }
            use(e, n);
            return super.visitNewClass(n, v);
        }
    }

    // ---- comparing

    /** The innermost declaration of a file that spans the line: how a use and a row are matched. */
    static String around(String file, int line) {
        Decl best = null;
        for (List<Decl> ds :
                spans.getOrDefault(file, new TreeMap<>())
                        .headMap(line, true)
                        .descendingMap()
                        .values()) {
            for (Decl d : ds) {
                if (d.end >= line && (best == null || d.end <= best.end)) {
                    best = d;
                }
            }
            if (best != null) {
                break;
            }
        }
        return best == null ? file + " (file)" : file + "#" + best.name + ":" + best.line;
    }

    static Set<String> keys(Collection<Use> list) {
        return list.stream()
                .map(u -> around(u.file, u.line))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    static Set<Use> usesOf(Element e) {
        return uses.getOrDefault(e, Set.of());
    }

    record Row(String file, int line, String text) {}

    static final Pattern ROW = Pattern.compile("^  (\\S+):(\\d+)  (.*)$");

    static List<Row> ask(String question) {
        List<Row> rows = new ArrayList<>();
        for (int page = 1; page < 60; page++) {
            String reply = grammar.answer(question + (page > 1 ? " page " + page : ""));
            for (String l : reply.split("\n")) {
                Matcher m = ROW.matcher(l);
                if (m.matches()) {
                    rows.add(new Row(m.group(1), Integer.parseInt(m.group(2)), m.group(3)));
                }
            }
            if (!reply.contains("more (page")) {
                break;
            }
        }
        return rows;
    }

    static Set<String> rowKeys(String question, Set<String> known) {
        return ask(question).stream()
                .filter(r -> known.contains(r.file))
                .map(r -> around(r.file, r.line))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** One question in n, by the hash of its text, so that a run stays short and repeatable. */
    static boolean sampled(String question, int total, int most) {
        return total <= most || Math.floorMod(question.hashCode() * 31, total) < most;
    }

    static final Map<Element, Set<ExecutableElement>> related = new HashMap<>();

    /** Methods that override m or that m overrides. */
    static Set<ExecutableElement> related(ExecutableElement m) {
        return Set.copyOf(related.getOrDefault(m, Set.of()));
    }

    static void relate() {
        for (Element e : decls.keySet()) {
            if (e instanceof ExecutableElement m && m.getKind() == ElementKind.METHOD) {
                link(m, (TypeElement) m.getEnclosingElement(), m.getEnclosingElement().asType());
            } else if (e.getKind() == ElementKind.RECORD) {
                // the accessors nobody wrote
                ElementFilter.methodsIn(e.getEnclosedElements()).stream()
                        .filter(m -> !decls.containsKey(m))
                        .forEach(m -> link(m, (TypeElement) e, e.asType()));
            }
        }
    }

    static void link(ExecutableElement m, TypeElement owner, TypeMirror t) {
        for (TypeMirror s : types.directSupertypes(t)) {
            for (ExecutableElement up :
                    ElementFilter.methodsIn(types.asElement(s).getEnclosedElements())) {
                if (up.getSimpleName().equals(m.getSimpleName())
                        && elements.overrides(m, up, owner)) {
                    related.computeIfAbsent(m, k -> new LinkedHashSet<>()).add(up);
                    related.computeIfAbsent(up, k -> new LinkedHashSet<>()).add(m);
                }
            }
            link(m, owner, s);
        }
    }

    static String params(ExecutableElement m) {
        return m.getParameters().stream()
                .map(p -> simple(p.asType()))
                .collect(Collectors.joining(","));
    }

    static String simple(TypeMirror t) {
        return switch (t.getKind()) {
            case ARRAY -> simple(((ArrayType) t).getComponentType()) + "[]";
            case DECLARED, ERROR -> ((DeclaredType) t).asElement().getSimpleName().toString();
            default -> t.toString().replaceAll("@\\S+ ", "");
        };
    }

    /** Declarations by the name people ask for; a name that stands for several is asked once. */
    static Map<String, List<Element>> byName(java.util.function.Predicate<Element> wanted) {
        Map<String, List<Element>> out = new TreeMap<>();
        decls.forEach((e, d) -> {
            if (wanted.test(e)) {
                out.computeIfAbsent(d.name, k -> new ArrayList<>()).add(e);
            }
        });
        return out;
    }

    static boolean testCode(Element e) {
        return decls.get(e).file.contains("src/test/");
    }

    static void methods(Set<String> known) {
        relate();
        Score plain = new Score("used_by method");
        Score ctor = new Score("used_by constructor");
        Score overload = new Score("used_by overload");
        var names = byName(e -> e instanceof ExecutableElement && !testCode(e));
        // a record's own accessors and constructors nobody wrote are asked by the type's name
        names.forEach((name, all) -> {
            boolean isCtor = name.endsWith("<init>");
            if (!sampled(name, names.size(), 2500)) {
                return;
            }
            Set<Use> want = new LinkedHashSet<>();
            Set<Use> allowed = new LinkedHashSet<>();
            for (Element e : all) {
                want.addAll(usesOf(e));
                related((ExecutableElement) e).forEach(r -> allowed.addAll(usesOf(r)));
                // a field of the same name is asked by the same words
                e.getEnclosingElement().getEnclosedElements().stream()
                        .filter(f ->
                                f.getKind().isField()
                                        && f.getSimpleName().equals(e.getSimpleName()))
                        .forEach(f -> allowed.addAll(usesOf(f)));
            }
            allowed.addAll(namesakes(name));
            if (isCtor) {
                // the constructor a record's header writes
                all.forEach(e ->
                        ElementFilter.constructorsIn(e.getEnclosingElement().getEnclosedElements())
                                .forEach(c -> allowed.addAll(usesOf(c))));
            }
            String q = "used_by " + name;
            (isCtor ? ctor : plain).add(q, keys(want), keys(allowed), rowKeys(q, known));
            if (all.size() > 1) {
                for (Element e : all) {
                    ExecutableElement x = (ExecutableElement) e;
                    if (all.stream()
                                    .filter(o -> params((ExecutableElement) o).equals(params(x)))
                                    .count()
                            > 1) {
                        continue;
                    }
                    Set<Use> wide = new LinkedHashSet<>();
                    related(x).forEach(r -> wide.addAll(usesOf(r)));
                    wide.addAll(namesakes(name));
                    String oq = "used_by " + name + "(" + params(x) + ")";
                    overload.add(oq, keys(usesOf(x)), keys(wide), rowKeys(oq, known));
                }
            }
        });
        // records without a written constructor
        var records = byName(e -> e.getKind() == ElementKind.RECORD && !testCode(e));
        Score recordCtor = new Score("used_by record <init>");
        records.forEach((name, all) -> {
            if (all.size() == 1 && sampled(name, records.size(), 1000)) {
                Set<Use> want = new LinkedHashSet<>();
                ElementFilter.constructorsIn(all.get(0).getEnclosedElements())
                        .forEach(c -> want.addAll(usesOf(c)));
                String q = "used_by " + name + ".<init>";
                recordCtor.add(q, keys(want), keys(namesakes(name + ".<init>")), rowKeys(q, known));
            }
        });
        plain.print();
        overload.print();
        ctor.print();
        recordCtor.print();
    }

    /**
     * The uses of what a longer name ending in this one stands for: the tools answer for each, and
     * say so.
     */
    static Set<Use> namesakes(String name) {
        Set<Use> out = new LinkedHashSet<>();
        decls.forEach((e, d) -> {
            if (d.name.endsWith("." + name)) {
                out.addAll(usesOf(e));
            } else if (name.endsWith(".<init>")
                    && e instanceof TypeElement
                    && ("." + d.name).endsWith("." + name.substring(0, name.length() - 7))) {
                ElementFilter.constructorsIn(e.getEnclosedElements())
                        .forEach(c -> out.addAll(usesOf(c)));
            }
        });
        return out;
    }

    static List<Element> accessorsField(Element e) {
        if (e.getEnclosingElement().getKind() == ElementKind.RECORD) {
            return e.getEnclosingElement().getEnclosedElements().stream()
                    .filter(f ->
                            f.getKind() == ElementKind.FIELD
                                    && f.getSimpleName().equals(e.getSimpleName()))
                    .map(f -> (Element) f)
                    .toList();
        }
        return List.of();
    }

    static void fields(Set<String> known) {
        Score field = new Score("used_by field");
        Score component = new Score("used_by record component");
        Score constant = new Score("used_by constant");
        var names = byName(e -> e.getKind().isField() && !testCode(e));
        names.forEach((name, all) -> {
            if (!sampled(name, names.size(), 2500)) {
                return;
            }
            Set<Use> want = new LinkedHashSet<>();
            Element first = all.get(0);
            boolean record =
                    first.getEnclosingElement().getKind() == ElementKind.RECORD
                            && !first.getModifiers().contains(Modifier.STATIC);
            Set<Use> allowed = new LinkedHashSet<>();
            for (Element e : all) {
                want.addAll(usesOf(e));
                for (ExecutableElement m :
                        ElementFilter.methodsIn(e.getEnclosingElement().getEnclosedElements())) {
                    if (!record && accessorOf(m, e)) {
                        want.addAll(usesOf(m));
                        related(m).forEach(r -> allowed.addAll(usesOf(r)));
                    } else if (m.getSimpleName().equals(e.getSimpleName())) {
                        (record ? want : allowed).addAll(usesOf(m));
                        related(m).forEach(r -> allowed.addAll(usesOf(r)));
                    }
                }
            }
            // the setter of a Lombok builder: documented as a use of the field
            for (Element e : all) {
                for (TypeElement b :
                        ElementFilter.typesIn(e.getEnclosingElement().getEnclosedElements())) {
                    if (b.getSimpleName()
                            .contentEquals(e.getEnclosingElement().getSimpleName() + "Builder")) {
                        ElementFilter.methodsIn(b.getEnclosedElements()).stream()
                                .filter(m ->
                                        m.getSimpleName().equals(e.getSimpleName())
                                                && m.getParameters().size() == 1)
                                .forEach(m -> want.addAll(usesOf(m)));
                    }
                }
            }
            allowed.addAll(namesakes(name));
            Set<String> fine = keys(allowed);
            if (record) {
                for (Element c :
                        ElementFilter.constructorsIn(
                                first.getEnclosingElement().getEnclosedElements())) {
                    if (decls.containsKey(c)) {
                        fine.add(around(decls.get(c).file, decls.get(c).line));
                    }
                }
            }
            String q = "used_by " + name;
            Score s =
                    record
                            ? component
                            : first.getModifiers().contains(Modifier.STATIC) ? constant : field;
            s.add(q, keys(want), fine, rowKeys(q, known));
        });
        component.print();
        field.print();
        constant.print();
    }

    static void typesUsed(Set<String> known) {
        Score s = new Score("used_by type");
        var names = byName(e -> e instanceof TypeElement && !testCode(e));
        names.forEach((name, all) -> {
            if (!sampled(name, names.size(), 1500)) {
                return;
            }
            Set<Use> want = new LinkedHashSet<>();
            Set<Use> allowed = new LinkedHashSet<>();
            for (Element e : all) {
                want.addAll(usesOf(e));
                for (Element m : e.getEnclosedElements()) {
                    if (!(m instanceof TypeElement)) {
                        allowed.addAll(usesOf(m));
                    }
                    if (m instanceof ExecutableElement x) {
                        related(x).forEach(r -> allowed.addAll(usesOf(r)));
                    }
                }
            }
            allowed.addAll(namesakes(name));
            // a type's own lines are no users of it
            Set<String> wanted = keys(want);
            Set<String> own = new HashSet<>();
            for (Element e : all) {
                Decl d = decls.get(e);
                wanted.stream()
                        .filter(k ->
                                k.startsWith(d.file + "#" + d.name + ".")
                                        || k.startsWith(d.file + "#" + d.name + ":"))
                        .forEach(own::add);
            }
            wanted.removeAll(own);
            Set<String> fine = keys(allowed);
            fine.addAll(own);
            String q = "used_by " + name;
            s.add(q, wanted, fine, rowKeys(q, known));
        });
        s.print();
    }

    static void calls() {
        Score s = new Score("calls depth 1");
        Score deep = new Score("calls default depth");
        var names = byName(e -> e instanceof ExecutableElement && !testCode(e));
        names.forEach((name, all) -> {
            if (!sampled(name, names.size(), 2000)) {
                return;
            }
            Set<Element> level = new LinkedHashSet<>();
            all.forEach(e -> level.addAll(callees.getOrDefault(e, Set.of())));
            Set<String> impls = new HashSet<>();
            all.forEach(e -> related((ExecutableElement) e).forEach(r -> impls.add(callee(r))));
            Set<String> want = calleeNames(level);
            s.add("calls " + name + " depth 1", want, impls, called("calls " + name + " depth 1"));
            Set<Element> seen = new LinkedHashSet<>(level);
            Set<Element> now = level;
            for (int i = 2; i <= 3; i++) {
                Set<Element> next = new LinkedHashSet<>();
                now.forEach(e ->
                        callees.getOrDefault(e, Set.of()).stream()
                                .filter(seen::add)
                                .forEach(next::add));
                now = next;
            }
            deep.add("calls " + name, calleeNames(seen), impls, called("calls " + name));
        });
        s.print();
        deep.print();
    }

    /** Callees whose type stands in the sources. */
    static Set<String> calleeNames(Collection<Element> list) {
        return list.stream()
                .filter(e -> decls.containsKey(e.getEnclosingElement()))
                .map(Audit::callee)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    static String callee(Element e) {
        return display((TypeElement) e.getEnclosingElement())
                + "."
                + e.getSimpleName()
                + "/"
                + ((ExecutableElement) e).getParameters().size();
    }

    static final Pattern CALLED = Pattern.compile("([\\w$.]+\\.(?:<init>|[\\w$]+))\\(([^()]*)\\)");

    static Set<String> called(String question) {
        Set<String> out = new TreeSet<>();
        for (Row r : ask(question)) {
            Matcher m = CALLED.matcher(r.text);
            while (m.find()) {
                String p = m.group(2).strip();
                out.add(m.group(1) + "/" + (p.isEmpty() ? 0 : p.split(",").length));
            }
        }
        return out;
    }

    static String lineOf(String file, int line) {
        try {
            return text(file, line);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String text(String file, int line) throws IOException {
        return Files.readAllLines(root.resolve(file)).get(line - 1);
    }

    /** Whether a {@code file:line} place is a line that starts with an annotation. */
    static boolean annotation(String place) {
        try {
            int colon = place.lastIndexOf(':');
            return text(place.substring(0, colon), Integer.parseInt(place.substring(colon + 1)))
                    .strip()
                    .startsWith("@");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The lines {@code source} shows of a method, a constructor or a field. */
    static void source() {
        Score all = new Score("source");
        Pattern header = Pattern.compile("^(\\S+\\.java:\\d+-\\d+)  ");
        for (String kind : List.of("method", "constructor", "field")) {
            byName(e ->
                            !(e instanceof TypeElement)
                                    && !testCode(e)
                                    && !decls.get(e).name.contains("Builder.")
                                    && kind.equals(kindOf(e)))
                    .forEach((name, es) -> {
                        Set<String> want = new TreeSet<>();
                        es.forEach(e -> want.add(decls.get(e).file + ":" + wholes.get(e)));
                        Set<String> got = new TreeSet<>();
                        grammar.answer("source " + name)
                                .lines()
                                .map(header::matcher)
                                .filter(Matcher::find)
                                .forEach(m -> got.add(m.group(1)));
                        Set<String> fine = new HashSet<>();
                        // a method and a field can share a name, and so can types of two packages
                        decls.forEach((e, d) -> {
                            if (("." + d.name).endsWith("." + name)) {
                                fine.add(d.file + ":" + wholes.get(e));
                            }
                        });
                        all.add("source " + name, want, fine, got);
                    });
        }
        all.print();
    }

    static String kindOf(Element e) {
        return e.getKind().isField()
                ? "field"
                : e.getKind() == ElementKind.CONSTRUCTOR ? "constructor" : "method";
    }

    /**
     * Users of a config key: the fields, conditions and parameters bound to it, and the uses of
     * those fields.
     */
    static void config(Set<String> known) {
        Map<String, Set<String>> want = new TreeMap<>();
        Map<String, Set<String>> fine = new TreeMap<>();
        Pattern holder = Pattern.compile("\\$\\{([^:}]+)");
        decls.forEach((e, d) -> {
            if (testCode(e)) {
                return;
            }
            List<AnnotationMirror> marks = new ArrayList<>(e.getAnnotationMirrors());
            if (e instanceof ExecutableElement m) {
                m.getParameters().forEach(p -> marks.addAll(p.getAnnotationMirrors()));
            }
            for (AnnotationMirror a : marks) {
                String n =
                        ((TypeElement) a.getAnnotationType().asElement())
                                .getSimpleName()
                                .toString();
                Map<String, String> at = new HashMap<>();
                a.getElementValues()
                        .forEach((k, v) ->
                                at.put(
                                        k.getSimpleName().toString(),
                                        v.getValue() instanceof List<?> l && !l.isEmpty()
                                                ? String.valueOf(
                                                        ((AnnotationValue) l.get(0)).getValue())
                                                : String.valueOf(v.getValue())));
                if (n.equals("ConfigurationProperties") && e instanceof TypeElement t) {
                    bind(
                            t,
                            at.getOrDefault("prefix", at.getOrDefault("value", "")),
                            List.of(t),
                            want,
                            fine);
                } else if (n.equals("ConditionalOnProperty")) {
                    String prefix = at.containsKey("prefix") ? at.get("prefix") + "." : "";
                    want.computeIfAbsent(
                                    prefix + at.getOrDefault("name", at.get("value")),
                                    k -> new TreeSet<>())
                            .add(around(d.file, d.line));
                } else if (n.equals("Value") || n.equals("Scheduled")) {
                    at.values()
                            .forEach(v -> {
                                Matcher m = holder.matcher(v);
                                if (m.find()) {
                                    reach(e, m.group(1), want, fine);
                                }
                            });
                }
            }
        });
        Score s = new Score("used_by config key");
        want.forEach((key, w) ->
                s.add(
                        "used_by " + key,
                        w,
                        fine.getOrDefault(key, Set.of()),
                        rowKeys("used_by " + key, known)));
        s.print();
    }

    static void bind(
            TypeElement t,
            String prefix,
            List<TypeElement> path,
            Map<String, Set<String>> want,
            Map<String, Set<String>> fine) {
        for (Element f : t.getEnclosedElements()) {
            if (f.getKind() != ElementKind.FIELD
                    || f.getModifiers().contains(Modifier.STATIC)
                    || !decls.containsKey(f)) {
                continue;
            }
            String key =
                    prefix
                            + "."
                            + f.getSimpleName()
                                    .toString()
                                    .replaceAll("([A-Z])", "-$1")
                                    .toLowerCase(Locale.ROOT);
            reach(f, key, want, fine);
            TypeMirror of = f.asType();
            if (of instanceof DeclaredType l
                    && l.getTypeArguments().size() == 1
                    && l.asElement().toString().startsWith("java.util.")) {
                of = l.getTypeArguments().get(0);
            }
            if (of instanceof DeclaredType x
                    && x.asElement() instanceof TypeElement inner
                    && decls.containsKey(inner)
                    && inner.getKind() != ElementKind.ENUM
                    && !path.contains(inner)) {
                List<TypeElement> on = new ArrayList<>(path);
                on.add(inner);
                bind(inner, key, on, want, fine);
            }
        }
    }

    static void reach(
            Element e, String key, Map<String, Set<String>> want, Map<String, Set<String>> fine) {
        Set<String> w = want.computeIfAbsent(key, k -> new TreeSet<>());
        w.add(around(decls.get(e).file, decls.get(e).line));
        if (!e.getKind().isField()) {
            return;
        }
        w.addAll(keys(usesOf(e)));
        for (ExecutableElement m :
                ElementFilter.methodsIn(e.getEnclosingElement().getEnclosedElements())) {
            if (accessorOf(m, e)
                    || m.getSimpleName().equals(e.getSimpleName()) && m.getParameters().isEmpty()) {
                w.addAll(keys(usesOf(m)));
            }
        }
        for (Element c :
                ElementFilter.constructorsIn(e.getEnclosingElement().getEnclosedElements())) {
            if (decls.containsKey(c)) {
                fine.computeIfAbsent(key, k -> new TreeSet<>())
                        .add(around(decls.get(c).file, decls.get(c).line));
            }
        }
    }

    static void search() {
        Score type = new Score("search type");
        Score member = new Score("search member");
        var types = byName(e -> e instanceof TypeElement && !testCode(e));
        Map<String, Set<String>> bySimple = new TreeMap<>();
        types.forEach((n, all) ->
                all.forEach(e ->
                        bySimple.computeIfAbsent(e.getSimpleName().toString(), k -> new TreeSet<>())
                                .add(place(e))));
        bySimple.forEach((name, want) -> {
            Set<String> got = new TreeSet<>();
            for (Row r : ask("search " + name)) {
                if (r.text.matches(
                        "(?:[\\w$]+\\.)*" + Pattern.quote(name) + "(?: \\(\\d+ members?\\))?")) {
                    got.add(r.file + ":" + r.line);
                }
            }
            // a member of the same name is a fair row
            Set<String> fine = new HashSet<>();
            decls.forEach((e, d) -> {
                if (e.getSimpleName().contentEquals(name)) {
                    fine.add(d.file + ":" + d.line);
                }
            });
            type.add("search " + name, want, fine, got);
        });
        types.forEach((name, all) -> {
            if (all.size() > 1 || name.contains(".")) {
                return;
            }
            Set<String> want = new TreeSet<>();
            for (Element m : all.get(0).getEnclosedElements()) {
                // javac puts Lombok's log at its first use
                boolean log =
                        m.getSimpleName().contentEquals("log")
                                && decls.containsKey(m)
                                && !lineOf(decls.get(m).file, decls.get(m).line).contains("Logger");
                if (!(m instanceof TypeElement) && decls.containsKey(m) && !log) {
                    want.add(place(m));
                }
            }
            String q = "search " + name + ".*";
            Set<String> got =
                    ask(q).stream()
                            .filter(r -> r.text.startsWith(name + "."))
                            .map(r -> r.file + ":" + r.line)
                            .collect(Collectors.toCollection(TreeSet::new));
            Set<String> fine = new HashSet<>();
            String file = decls.get(all.get(0)).file;
            decls.values().stream()
                    .filter(d -> d.file.equals(file))
                    .forEach(d -> fine.add(d.file + ":" + d.line));
            // Lombok's own members sit on an annotation line; web code of the same name is scored
            // by the web judge
            got.stream()
                    .filter(r -> !r.contains(".java:") || r.startsWith(file + ":") && annotation(r))
                    .forEach(fine::add);
            member.add(q, want, fine, got);
        });
        type.print();
        member.print();
    }

    static String place(Element e) {
        Decl d = decls.get(e);
        return d.file + ":" + d.line;
    }

    // ---- entry points

    static final String WEB = "org.springframework.web.bind.annotation.";

    static void entryPoints(Set<String> known) {
        Score routes = new Score("entry_points routes");
        Score jobs = new Score("entry_points jobs");
        Set<String> wantRoutes = new TreeSet<>();
        Set<String> wantJobs = new TreeSet<>();
        decls.forEach((e, d) -> {
            if (!(e instanceof ExecutableElement m) || testCode(e)) {
                return;
            }
            for (AnnotationMirror a : m.getAnnotationMirrors()) {
                String n =
                        ((TypeElement) a.getAnnotationType().asElement())
                                .getQualifiedName()
                                .toString();
                if (n.startsWith(WEB) && n.endsWith("Mapping") && !n.endsWith("ExchangeMapping")) {
                    String verb =
                            n.endsWith(".RequestMapping")
                                    ? verb(a)
                                    : n.substring(WEB.length(), n.length() - 7)
                                            .toUpperCase(Locale.ROOT);
                    for (String base : served(m)) {
                        for (String p : pathsOf(a)) {
                            wantRoutes.add(verb + " " + join(base, p) + " -> " + d.name);
                        }
                    }
                } else if (n.endsWith(".Scheduled")
                        || n.endsWith("EventListener")
                        || n.endsWith("ApplicationModuleListener")
                        || n.endsWith(".PreDestroy")
                        || n.endsWith(".PostConstruct")) {
                    wantJobs.add(n.substring(n.lastIndexOf('.') + 1) + " -> " + d.name);
                }
            }
        });
        Set<String> gotRoutes = new TreeSet<>();
        Set<String> gotJobs = new TreeSet<>();
        for (Row r : ask("entry_points routes")) {
            if (known.contains(r.file)) {
                gotRoutes.add(r.text.replaceAll("\\(.*", "").replaceAll("  \\[.*", ""));
            }
        }
        for (String g : List.of("listeners", "scheduled")) {
            for (Row r : ask("entry_points " + g)) {
                if (!known.contains(r.file)) {
                    continue;
                }
                gotJobs.add(r.text.replaceAll("\\(.*", ""));
            }
        }
        if (!wantRoutes.isEmpty() || !gotRoutes.isEmpty()) {
            compare(routes, "entry_points routes", wantRoutes, gotRoutes);
        }
        if (!wantJobs.isEmpty() || !gotJobs.isEmpty()) {
            compare(jobs, "entry_points jobs", wantJobs, gotJobs);
        }
        routes.print();
        jobs.print();
    }

    static void compare(Score s, String question, Set<String> want, Set<String> got) {
        Set<String> all = new TreeSet<>(want);
        all.addAll(got);
        for (String one : all) {
            s.add(
                    question,
                    want.contains(one) ? Set.of(one) : Set.of(),
                    Set.of(),
                    got.contains(one) ? Set.of(one) : Set.of());
        }
    }

    static String verb(AnnotationMirror a) {
        for (var v : a.getElementValues().entrySet()) {
            if (v.getKey().getSimpleName().contentEquals("method")) {
                return v.getValue().toString().replaceAll("[{}]", "").replaceAll("[\\w.]*\\.", "");
            }
        }
        return "ANY";
    }

    /**
     * The class-level paths a mapped method is served under: of its class, or of each concrete
     * class that inherits it.
     */
    static List<String> served(ExecutableElement m) {
        TypeElement owner = (TypeElement) m.getEnclosingElement();
        List<String> out = new ArrayList<>();
        if (owner.getModifiers().contains(Modifier.ABSTRACT)
                && owner.getKind() == ElementKind.CLASS) {
            decls.keySet()
                    .forEach(e -> {
                        if (e instanceof TypeElement t
                                && t.getKind() == ElementKind.CLASS
                                && !t.getModifiers().contains(Modifier.ABSTRACT)
                                && !testCode(t)
                                && types.isSubtype(
                                        types.erasure(t.asType()), types.erasure(owner.asType()))
                                && elements.getAllMembers(t).contains(m)) {
                            TypeElement c = t;
                            while (c != null
                                    && c.getAnnotationMirrors().stream()
                                            .noneMatch(a ->
                                                    a.getAnnotationType()
                                                            .asElement()
                                                            .getSimpleName()
                                                            .contentEquals("RequestMapping"))) {
                                c = (TypeElement) types.asElement(c.getSuperclass());
                            }
                            out.addAll(c == null ? List.of("") : paths(c));
                        }
                    });
        }
        return out.isEmpty() ? paths(owner) : out;
    }

    static List<String> paths(Element owner) {
        for (AnnotationMirror a : owner.getAnnotationMirrors()) {
            if (a.getAnnotationType().asElement().getSimpleName().contentEquals("RequestMapping")) {
                return pathsOf(a);
            }
        }
        return List.of("");
    }

    static List<String> pathsOf(AnnotationMirror a) {
        for (var v : a.getElementValues().entrySet()) {
            String k = v.getKey().getSimpleName().toString();
            if ((k.equals("value") || k.equals("path"))
                    && v.getValue().getValue() instanceof List<?> l
                    && !l.isEmpty()) {
                return l.stream()
                        .map(x -> String.valueOf(((AnnotationValue) x).getValue()))
                        .toList();
            }
        }
        return List.of("");
    }

    static String join(String base, String path) {
        String full = "/" + base + "/" + path;
        full = full.replaceAll("/+", "/");
        return full.length() > 1 && full.endsWith("/")
                ? full.substring(0, full.length() - 1)
                : full;
    }
}
