package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.Sources;
import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What {@code unused} leaves out: things a framework, a bean, an override or a supertype reaches.
 */
final class UnusedRules {

    private static final Set<String> ALLOWED_ANNOTATIONS =
            Set.of(
                    "Deprecated",
                    "Override",
                    "SuppressWarnings",
                    "Nullable",
                    "NonNull",
                    "SafeVarargs",
                    "FunctionalInterface");

    private static final Set<String> BEAN_ANNOTATIONS =
            union(
                    SpringRules.BEAN_NAMERS,
                    Set.of(
                            "SpringBootApplication",
                            "SpringBootConfiguration",
                            "ControllerAdvice",
                            "RestControllerAdvice",
                            "Bean",
                            "Mapper"));

    private static final Set<String> IMPLICIT_SUPERS =
            Set.of("Object", "Record", "Enum", "Serializable", "Cloneable");

    /** The methods of Object a class may override, as name and parameter types. */
    private static final Set<String> OBJECT_METHODS =
            Set.of("toString[]", "hashCode[]", "equals[Object]", "clone[]", "finalize[]");

    private static final Set<String> SERIALIZATION_METHODS =
            Set.of(
                    "writeObject[ObjectOutputStream]",
                    "readObject[ObjectInputStream]",
                    "readObjectNoData[]",
                    "readResolve[]",
                    "writeReplace[]");

    private static final Set<String> AGENT_STARTS = Set.of("premain", "agentmain");

    private final Lookup lookup;
    private final Set<FType> framework = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<FType> frameworkMembers = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Library types whose implementations the library creates. */
    private static final Set<String> CREATED_SUPERS =
            Names.words(
                    "ConstraintValidator QuartzJobBean Job AttributeConverter JsonSerializer "
                            + "JsonDeserializer StdSerializer StdDeserializer KeyDeserializer "
                            + "ValueSerializer ValueDeserializer");

    private Set<String> namedByAnnotation;

    private final Map<FType, Boolean> outsideSupers = new IdentityHashMap<>();
    private final Map<FType, Boolean> serialized = new IdentityHashMap<>();

    UnusedRules(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup);
    }

    /** Types a framework reads: annotated ones, and those a config, JSON or mapper type names. */
    void findFrameworkTypes(List<FType> mainTypes) {
        Map<String, List<FType>> bySimple = new HashMap<>();
        for (FType t : mainTypes) {
            bySimple.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
        }
        Deque<FType> queue = new ArrayDeque<>();
        for (FType t : mainTypes) {
            boolean annotated =
                    annotatedOtherThanAllowed(t.annotations, t.annotationLines, null) || bean(t);
            if (annotated) {
                framework.add(t);
                if (readsBoundData(t)) {
                    queue.add(t);
                }
            }
        }
        while (!queue.isEmpty()) {
            FType t = queue.poll();
            for (String name : typeNames(t)) {
                queueNamed(bySimple.getOrDefault(name, List.of()), queue);
            }
        }
    }

    private void queueNamed(List<FType> types, Deque<FType> queue) {
        for (FType u : types) {
            if (frameworkMembers.add(u)) {
                queue.add(u);
            }
        }
    }

    private static Set<String> typeNames(FType t) {
        Set<String> named = new HashSet<>();
        for (FMember f : t.members) {
            UnusedText.identifiers(f.type(), named);
            for (String arg : f.args()) {
                UnusedText.identifiers(arg, named);
            }
        }
        for (FMethod m : t.methods) {
            UnusedText.identifiers(m.ret, named);
            UnusedText.identifiers(m.writtenReturn, named);
            for (String p : m.params) {
                UnusedText.identifiers(p, named);
            }
            for (String p : m.writtenParams) {
                UnusedText.identifiers(p, named);
            }
        }
        return named;
    }

    private static boolean readsBoundData(FType t) {
        return annotationNames(t).stream()
                .anyMatch(a ->
                        "ConfigurationProperties".equals(a)
                                || "Mapper".equals(a)
                                || a.startsWith("Json"));
    }

    private static Set<String> annotationNames(FType t) {
        Set<String> out = new HashSet<>();
        addNames(t.annotations, out);
        addNames(t.annotationLines.keySet(), out);
        return out;
    }

    private boolean memberFramework(FType t) {
        for (FType x = t; x != null; x = x.outer) {
            if (frameworkMembers.contains(x)) {
                return true;
            }
        }
        return false;
    }

    void collectAnnotations(FType t, Set<String> names) {
        addAnnotations(t.annotations, null, null, names);
        addAnnotations(null, t.annotationLines, null, names);
        for (FMember f : t.members) {
            addAnnotations(null, f.annotationLines(), null, names);
        }
        for (FMethod m : t.methods) {
            addAnnotations(m.annotations, m.annotationLines, m.paramAnnotations, names);
        }
    }

    private static void addAnnotations(
            Set<String> set,
            Map<String, Integer> lines,
            List<Map<String, Integer>> params,
            Set<String> out) {
        if (set != null) {
            addNames(set, out);
        }
        if (lines != null) {
            addNames(lines.keySet(), out);
        }
        if (params != null) {
            for (Map<String, Integer> p : params) {
                addNames(p.keySet(), out);
            }
        }
    }

    private static void addNames(Iterable<String> names, Set<String> out) {
        for (String a : names) {
            out.add(Names.simple(a));
        }
    }

    Set<FMethod> overrides(Set<FType> allTypes) {
        Set<FMethod> out = Collections.newSetFromMap(new IdentityHashMap<>());
        for (FType t : allTypes) {
            List<FType> ancestry = lookup.typing.ancestry(t);
            for (FType up : ancestry.subList(1, ancestry.size())) {
                addOverrides(t, up, out);
            }
        }
        return out;
    }

    private static void addOverrides(FType t, FType up, Set<FMethod> out) {
        for (FMethod m : t.methods) {
            if ("<init>".equals(m.name) || m.isStatic) {
                continue;
            }
            for (FMethod parent : up.methods) {
                if (!parent.isStatic && m.overrides(parent)) {
                    out.add(m);
                    out.add(parent);
                }
            }
        }
    }

    Set<FType> sensitiveTypes(List<FType> mainTypes) {
        Set<String> routeTypes = routeTypeNames(mainTypes);
        Set<FType> out = Collections.newSetFromMap(new IdentityHashMap<>());
        for (FType t : mainTypes) {
            if (routeTypes.contains(t.simple) || implementsSerializable(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private Set<String> routeTypeNames(List<FType> mainTypes) {
        Set<String> names = new HashSet<>();
        for (Route r : lookup.index.routes()) {
            FType concrete = concreteController(r);
            for (FMethod m : lookup.handlerMethods(r)) {
                addParamNames(m, typeVars(concrete, m.owner), names);
            }
        }
        Map<String, List<FType>> bySimple = new HashMap<>();
        for (FType t : mainTypes) {
            bySimple.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
        }
        Set<FType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<FType> queue = new ArrayDeque<>();
        for (FType t : mainTypes) {
            if (names.contains(t.simple) && seen.add(t)) {
                queue.add(t);
            }
        }
        while (!queue.isEmpty()) {
            Set<String> named = typeNames(queue.poll());
            names.addAll(named);
            for (String name : named) {
                addUnseen(bySimple.getOrDefault(name, List.of()), seen, queue);
            }
        }
        return names;
    }

    private static void addUnseen(List<FType> types, Set<FType> seen, Deque<FType> queue) {
        for (FType t : types) {
            if (seen.add(t)) {
                queue.add(t);
            }
        }
    }

    private FType concreteController(Route r) {
        String fqn = r.controller();
        if (fqn == null) {
            return null;
        }
        for (FType t : lookup.index.allTypes()) {
            if (t.fqn.equals(fqn)) {
                return t;
            }
        }
        return null;
    }

    private Map<String, String> typeVars(FType concrete, FType owner) {
        Map<String, String> empty = new HashMap<>();
        if (concrete == null || owner == null || concrete == owner) {
            return empty;
        }
        Map<String, String> start = new HashMap<>();
        for (String p : concrete.typeParams.keySet()) {
            start.put(p, p);
        }
        return carry(concrete, owner, start, Collections.newSetFromMap(new IdentityHashMap<>()))
                .orElse(empty);
    }

    private Optional<Map<String, String>> carry(
            FType from, FType want, Map<String, String> vars, Set<FType> seen) {
        if (from == want) {
            return Optional.of(vars);
        }
        if (!seen.add(from) || from.supers.isEmpty()) {
            return Optional.empty();
        }
        List<FType> ancestry = lookup.typing.ancestry(from);
        for (int i = 0; i < from.supers.size(); i++) {
            FType up = superOn(from, i, ancestry);
            if (up == null || seen.contains(up)) {
                continue;
            }
            Map<String, String> next = bind(up, from.superArgs.get(i), vars);
            Optional<Map<String, String>> found = carry(up, want, next, seen);
            if (found.isPresent()) {
                return found;
            }
        }
        seen.remove(from);
        return Optional.empty();
    }

    private static FType superOn(FType from, int at, List<FType> ancestry) {
        String path = from.superPaths.get(at);
        if (path == null) {
            return null;
        }
        String simple = Names.simple(path);
        for (FType up : ancestry) {
            if (up == from || !up.simple.equals(simple)) {
                continue;
            }
            if (path.indexOf('.') < 0 || path.equals(up.fqn) || up.fqn.endsWith("." + path)) {
                return up;
            }
        }
        return null;
    }

    private static Map<String, String> bind(FType up, List<String> args, Map<String, String> vars) {
        Map<String, String> out = new HashMap<>();
        List<String> params = new ArrayList<>(up.typeParams.keySet());
        for (int i = 0; i < params.size(); i++) {
            String actual = i < args.size() ? args.get(i) : params.get(i);
            out.put(params.get(i), substitute(actual, vars));
        }
        return out;
    }

    private static void addParamNames(FMethod m, Map<String, String> vars, Set<String> into) {
        addNames(m.ret, vars, into);
        addNames(m.writtenReturn, vars, into);
        for (String p : m.params) {
            addNames(p, vars, into);
        }
        for (String p : m.writtenParams) {
            addNames(p, vars, into);
        }
    }

    private static void addNames(String type, Map<String, String> vars, Set<String> into) {
        if (type != null) {
            UnusedText.identifiers(substitute(type, vars), into);
        }
    }

    private static String substitute(String text, Map<String, String> vars) {
        if (vars.isEmpty() || text == null) {
            return text;
        }
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (!Character.isJavaIdentifierStart(c)) {
                b.append(c);
                i++;
                continue;
            }
            int end = i + 1;
            while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
                end++;
            }
            String word = text.substring(i, end);
            String known = vars.get(word);
            b.append(known == null ? word : known);
            i = end;
        }
        return b.toString();
    }

    private boolean implementsSerializable(FType t) {
        Boolean cached = serialized.get(t);
        if (cached != null) {
            return cached;
        }
        boolean found =
                anySuper(
                        t,
                        s -> {
                            String simple = Names.simple(s);
                            return "Serializable".equals(simple) || "Externalizable".equals(simple);
                        });
        serialized.put(t, found);
        return found;
    }

    private boolean anySuper(FType t, Predicate<String> match) {
        for (FType a : lookup.typing.ancestry(t)) {
            for (String s : a.supers) {
                if (s != null && match.test(s)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the type is started from outside. */
    static boolean starts(FType t) {
        return t.methods.stream()
                .anyMatch(m -> m.isStatic && ("main".equals(m.name) || startsAgent(m)));
    }

    private static boolean startsAgent(FMethod m) {
        return m.isStatic
                && AGENT_STARTS.contains(m.name)
                && !m.params.isEmpty()
                && "String".equals(m.params.get(0));
    }

    /** Whether the JDK calls the method: an override of Object, a serialization hook, an agent. */
    private boolean calledByJdk(FType t, FMethod m) {
        if (m.isStatic) {
            return startsAgent(m);
        }
        String signature = m.name + m.params;
        return OBJECT_METHODS.contains(signature)
                || SERIALIZATION_METHODS.contains(signature) && implementsSerializable(t);
    }

    boolean skipType(FType t, Set<String> blocked) {
        if (!Unused.standalone(t)) {
            return true;
        }
        if ("package-info".equals(t.simple)
                || "module-info".equals(t.simple)
                || Sources.readsAsTestPath(t.file.path.replace('\\', '/'))) {
            return true;
        }
        if (Sources.isGenerated(t.file.path, t.file.pkg)) {
            return true;
        }
        if (blocked.contains(t.simple)) {
            return true;
        }
        for (FType x = t; x != null; x = x.outer) {
            if (framework.contains(x)) {
                return true;
            }
        }
        return false;
    }

    private static boolean bean(FType t) {
        if (t.beanName != null) {
            return true;
        }
        return hasAny(t.annotations, BEAN_ANNOTATIONS)
                || hasAny(t.annotationLines.keySet(), BEAN_ANNOTATIONS);
    }

    boolean candidateMethod(
            FType t,
            FMethod m,
            Set<String> blocked,
            Set<FMethod> overrides,
            boolean sensitiveType) {
        if (excludedMethod(t, m, blocked, overrides)) {
            return false;
        }
        if (t.isInterface && !m.isStatic) {
            // what no project type implements is made elsewhere: a query, a client, a projection
            return false;
        }
        if (outsidePublic(t, m)) {
            return false;
        }
        if ("<init>".equals(m.name)) {
            return constructorVisible(t, m, sensitiveType);
        }
        return !sensitiveType || !isAccessor(t, m);
    }

    private boolean excludedMethod(
            FType t, FMethod m, Set<String> blocked, Set<FMethod> overrides) {
        return m.firstLine <= 0
                || m.implicit
                || m.recordAccessor
                || m.lombokField != null
                || memberFramework(t)
                || "main".equals(m.name)
                || blocked.contains(m.name)
                || annotatedOtherThanAllowed(m.annotations, m.annotationLines, m.paramAnnotations)
                || m.annotations.contains("Override")
                || overrides.contains(m)
                || calledByJdk(t, m);
    }

    private boolean outsidePublic(FType t, FMethod m) {
        if (m.isStatic || "<init>".equals(m.name)) {
            return false;
        }
        boolean open =
                m.access == Access.PUBLIC || m.access == Access.PROTECTED || m.access == null;
        return open && outsideSuper(t);
    }

    private boolean constructorVisible(FType t, FMethod m, boolean sensitiveType) {
        if (m.params.isEmpty() && m.access == Access.PRIVATE) {
            return false;
        }
        return !utilityConstructor(t, m) && !sensitiveType && !madeByFramework(t);
    }

    /**
     * Whether a framework creates the class: an annotation names it by a class literal, or a
     * supertype is one of a library that creates what implements it.
     */
    private boolean madeByFramework(FType t) {
        return namedByAnnotation().contains(t.simple)
                || anySuper(
                        t,
                        s -> {
                            String simple = Names.simple(s);
                            return CREATED_SUPERS.contains(simple)
                                    && lookup.index.types(simple).isEmpty();
                        });
    }

    /** The simple names of the classes annotations name: in doubt a class of that name counts. */
    private Set<String> namedByAnnotation() {
        if (namedByAnnotation == null) {
            namedByAnnotation = new HashSet<>();
            for (FFile f : lookup.index.files()) {
                f.annotationClasses.forEach(c -> namedByAnnotation.add(Names.simple(c)));
            }
        }
        return namedByAnnotation;
    }

    private static boolean utilityConstructor(FType t, FMethod m) {
        if (!"<init>".equals(m.name)) {
            return false;
        }
        boolean onlyStatic =
                t.methods.stream().allMatch(x -> x.isStatic || "<init>".equals(x.name));
        boolean hasStatic = t.methods.stream().anyMatch(x -> x.isStatic) || !t.statics.isEmpty();
        boolean noInstanceFields =
                t.members.stream()
                        .allMatch(f ->
                                f.type() == null
                                        || t.statics.contains(f.name())
                                        || "serialVersionUID".equals(f.name()));
        return onlyStatic && hasStatic && noInstanceFields;
    }

    private static boolean isAccessor(FType t, FMethod m) {
        if (m.isStatic) {
            return false;
        }
        for (FMember f : t.members) {
            if (f.type() == null || t.isRecord && !t.statics.contains(f.name())) {
                continue;
            }
            String name = f.name();
            String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
            if (m.params.isEmpty()
                    && (m.name.equals(name)
                            || m.name.equals("get" + cap)
                            || m.name.equals("is" + cap))) {
                return true;
            }
            if (m.params.size() == 1 && m.name.equals("set" + cap)) {
                return true;
            }
        }
        return false;
    }

    boolean candidateMember(FType t, FMember f, Set<String> blocked, boolean sensitiveType) {
        if (f.type() == null || memberFramework(t)) {
            return false;
        }
        if (t.isRecord && !t.statics.contains(f.name())) {
            return false;
        }
        if ("serialVersionUID".equals(f.name())) {
            return false;
        }
        if (blocked.contains(f.name())) {
            return false;
        }
        if (annotatedOtherThanAllowed(null, f.annotationLines(), null)) {
            return false;
        }
        return !sensitiveType || t.statics.contains(f.name());
    }

    private static boolean annotatedOtherThanAllowed(
            Set<String> annotations,
            Map<String, Integer> lines,
            List<Map<String, Integer>> params) {
        if (annotations != null && anyDisallowed(annotations)) {
            return true;
        }
        if (lines != null && anyDisallowed(lines.keySet())) {
            return true;
        }
        if (params == null) {
            return false;
        }
        for (Map<String, Integer> p : params) {
            if (anyDisallowed(p.keySet())) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyDisallowed(Iterable<String> names) {
        for (String a : names) {
            if (!ALLOWED_ANNOTATIONS.contains(Names.simple(a))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAny(Iterable<String> names, Set<String> wanted) {
        for (String a : names) {
            if (wanted.contains(Names.simple(a))) {
                return true;
            }
        }
        return false;
    }

    private boolean outsideSuper(FType t) {
        Boolean cached = outsideSupers.get(t);
        if (cached != null) {
            return cached;
        }
        boolean found =
                anySuper(
                        t,
                        s -> {
                            String simple = Names.simple(s);
                            return !IMPLICIT_SUPERS.contains(simple)
                                    && lookup.index.types(simple).isEmpty();
                        });
        outsideSupers.put(t, found);
        return found;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new HashSet<>(a);
        out.addAll(b);
        return Set.copyOf(out);
    }
}
