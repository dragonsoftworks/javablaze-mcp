package audit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/** What javac knows of the sources: declarations, their uses, calls and overrides. */
final class Truth {

    static final String INIT = "<init>";

    /**
     * A named declaration: the line of its name, its last line, and as {@code whole} its lines with
     * Javadoc and annotations.
     */
    record Decl(String file, int line, int end, String name, String whole) {

        String place() {
            return file + ":" + line;
        }

        /** Whether a shorter name, cut at a dot, can stand for this one. */
        boolean endsIn(String shorter) {
            return ("." + name).endsWith("." + shorter);
        }
    }

    /** A place a declaration is used. */
    record Use(String file, int line) {}

    private final Types types;
    private final Elements elements;
    private final Map<String, NavigableMap<Integer, List<Decl>>> spans = new HashMap<>();
    private final Map<Element, Decl> decls = new LinkedHashMap<>();
    private final Map<Element, Set<Use>> uses = new HashMap<>();
    private final Map<Element, Set<Element>> callees = new HashMap<>();
    private final Map<Element, Set<ExecutableElement>> related = new HashMap<>();

    Truth(Types types, Elements elements) {
        this.types = Objects.requireNonNull(types);
        this.elements = Objects.requireNonNull(elements);
    }

    // ---- filled by the scanners

    void declare(Element e, Decl d) {
        decls.putIfAbsent(e, d);
    }

    void span(int first, Decl d) {
        spans.computeIfAbsent(d.file(), k -> new TreeMap<>())
                .computeIfAbsent(first, k -> new ArrayList<>())
                .add(d);
    }

    void use(Element e, Use at) {
        uses.computeIfAbsent(e, k -> new LinkedHashSet<>()).add(at);
    }

    void call(Element caller, Element called) {
        callees.computeIfAbsent(caller, k -> new LinkedHashSet<>()).add(called);
    }

    /** Links each method with those it overrides. */
    void relate() {
        for (Element e : decls.keySet()) {
            if (e instanceof ExecutableElement m && m.getKind() == ElementKind.METHOD) {
                link(m, owner(m), owner(m).asType());
            } else if (e instanceof TypeElement t && t.getKind() == ElementKind.RECORD) {
                // the accessors nobody wrote
                ElementFilter.methodsIn(t.getEnclosedElements()).stream()
                        .filter(m -> !decls.containsKey(m))
                        .forEach(m -> link(m, t, t.asType()));
            }
        }
    }

    private void link(ExecutableElement m, TypeElement owner, TypeMirror t) {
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

    // ---- elements

    /** The type that declares a member. */
    static TypeElement owner(Element member) {
        if (member.getEnclosingElement() instanceof TypeElement t) {
            return t;
        }
        throw new IllegalArgumentException(member + " is no member of a type");
    }

    static String display(TypeElement t) {
        return t.getEnclosingElement() instanceof TypeElement o
                ? display(o) + "." + t.getSimpleName()
                : t.getSimpleName().toString();
    }

    /** False for a local or anonymous type and all it holds. */
    static boolean named(Element e) {
        Element x = e;
        while (x != null && x.getKind() != ElementKind.PACKAGE) {
            if (x instanceof TypeElement t
                    && t.getNestingKind() != NestingKind.TOP_LEVEL
                    && t.getNestingKind() != NestingKind.MEMBER) {
                return false;
            }
            x = x.getEnclosingElement();
        }
        return true;
    }

    /** Whether nobody wrote a method and it stands for a field: a Lombok getter, setter, wither. */
    boolean accessorOf(ExecutableElement m, Element field) {
        String name = m.getSimpleName().toString();
        String f = field.getSimpleName().toString();
        boolean is = f.startsWith("is") && f.length() > 2 && Character.isUpperCase(f.charAt(2));
        String bare = is ? f.substring(2) : f;
        return !decls.containsKey(m)
                && (name.equals(f)
                        || Stream.of("get", "is", "set", "with")
                                .anyMatch(p ->
                                        name.equalsIgnoreCase(p + f)
                                                || name.equalsIgnoreCase(p + bare)));
    }

    Types types() {
        return types;
    }

    Elements elements() {
        return elements;
    }

    // ---- questions

    Map<Element, Decl> decls() {
        return decls;
    }

    Decl decl(Element e) {
        return decls.get(e);
    }

    boolean declared(Element e) {
        return decls.containsKey(e);
    }

    boolean testCode(Element e) {
        return decls.get(e).file().contains("src/test/");
    }

    /**
     * Declarations outside tests by the name people ask for; a name that stands for several is
     * asked once.
     */
    <T extends Element> Map<String, List<T>> byName(Class<T> type, Predicate<T> wanted) {
        Map<String, List<T>> out = new TreeMap<>();
        decls.forEach((e, d) -> {
            if (type.isInstance(e) && !testCode(e) && wanted.test(type.cast(e))) {
                out.computeIfAbsent(d.name(), k -> new ArrayList<>()).add(type.cast(e));
            }
        });
        return out;
    }

    Set<Use> usesOf(Element e) {
        return uses.getOrDefault(e, Set.of());
    }

    Set<Use> usesOf(Collection<? extends Element> all) {
        Set<Use> out = new LinkedHashSet<>();
        all.forEach(e -> out.addAll(usesOf(e)));
        return out;
    }

    /** Methods that override m or that m overrides. */
    Set<ExecutableElement> related(ExecutableElement m) {
        return related.getOrDefault(m, Set.of());
    }

    Set<Element> callees(Element e) {
        return callees.getOrDefault(e, Set.of());
    }

    /**
     * The uses of what a longer name ending in this one stands for: the tools answer for each, and
     * say so.
     */
    Set<Use> namesakes(String name) {
        Set<Use> out = new LinkedHashSet<>();
        String made = name.endsWith("." + INIT) ? name.substring(0, name.lastIndexOf('.')) : null;
        decls.forEach((e, d) -> {
            if (d.name().endsWith("." + name)) {
                out.addAll(usesOf(e));
            } else if (made != null && e instanceof TypeElement && d.endsIn(made)) {
                out.addAll(usesOf(ElementFilter.constructorsIn(e.getEnclosedElements())));
            }
        });
        return out;
    }

    /** The innermost declaration of a file that spans the line: how a use and a row are matched. */
    String around(String file, int line) {
        for (List<Decl> starting :
                spans.getOrDefault(file, new TreeMap<>())
                        .headMap(line, true)
                        .descendingMap()
                        .values()) {
            Decl best = null;
            for (Decl d : starting) {
                if (d.end() >= line && (best == null || d.end() <= best.end())) {
                    best = d;
                }
            }
            if (best != null) {
                return file + "#" + best.name() + ":" + best.line();
            }
        }
        return file + " (file)";
    }

    String around(Decl d) {
        return around(d.file(), d.line());
    }

    Set<String> keys(Collection<Use> list) {
        return list.stream()
                .map(u -> around(u.file(), u.line()))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
