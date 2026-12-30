package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the classes of a project hold, and what they inherit from one another. */
final class Classes {

    /** How many base classes are followed. */
    private static final int DEPTH = 6;

    /** What gives a member its value, and the class that states it. */
    record Source(ClassFacts.Type owner, ClassFacts.Member member) {}

    /** What a constructor parameter is given: an expression, and the class it stands in. */
    record Given(ClassFacts.Type owner, WebNode node) {}

    /**
     * A request the code of {@code self} sends; {@code self} is null for a class nobody extends.
     */
    record Sent(ClassFacts.@Nullable Type self, Request request) {}

    // regex: text tests before the parse: the names a file extends, and those it gives an import
    private static final Pattern EXTENDS = Pattern.compile("\\bextends\\s+([\\w$]+)");
    private static final Pattern RENAMED = Pattern.compile("\\b(?:as|import)\\s+([\\w$]+)");

    /** The names a file may extend, and the ones among them it gives an import itself. */
    private record Extends(Set<String> names, Set<String> renamed) {}

    private final Map<String, Extends> extending = new ConcurrentHashMap<>();
    private final Map<Resolve.Binding, List<ClassFacts.Type>> children = new ConcurrentHashMap<>();
    private final Syntax syntax;
    private final Resolve resolve;
    private final Requests requests;
    private final Map<String, ClassFacts> facts = new ConcurrentHashMap<>();

    Classes(Syntax syntax, Resolve resolve, Requests requests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = Objects.requireNonNull(requests);
    }

    ClassFacts facts(String file) {
        return facts.computeIfAbsent(
                file,
                f -> ClassFacts.of(syntax, f, Objects.requireNonNullElse(requests.text(f), "")));
    }

    /** Takes note of a file whose classes may extend another, before any request is read. */
    void prepare(String file, String text) {
        if (text.contains("class ") && text.contains("extends ")) {
            Set<String> names = matches(EXTENDS, text);
            Set<String> renamed = matches(RENAMED, text);
            renamed.retainAll(names);
            extending.put(file, new Extends(names, renamed));
        }
    }

    private static Set<String> matches(Pattern pattern, String text) {
        Set<String> out = new HashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /** Whether a class of the file may extend another. */
    boolean mayExtend(String file) {
        return extending.containsKey(file);
    }

    /** The class a name bound at the top of a file declares, or null when it is no class. */
    ClassFacts.@Nullable Type type(Resolve.@Nullable Binding b) {
        return b == null ? null : facts(b.file()).named(b.name());
    }

    /** A class and the classes it extends, itself first. */
    List<ClassFacts.Type> chain(ClassFacts.@Nullable Type type) {
        List<ClassFacts.Type> out = new ArrayList<>();
        ClassFacts.Type at = type;
        while (at != null && out.size() <= DEPTH && !out.contains(at)) {
            out.add(at);
            at = at.base() == null ? null : type(resolve.bind(at.file(), at.base()));
        }
        return out;
    }

    /** The classes that extend this one directly. */
    private List<ClassFacts.Type> children(Resolve.Binding base) {
        List<ClassFacts.Type> known = children.get(base);
        if (known != null) {
            return known;
        }
        List<ClassFacts.Type> out = new ArrayList<>();
        extending.forEach((file, e) -> {
            if (e.names().contains(base.name()) || !e.renamed().isEmpty()) {
                facts(file).types().stream()
                        .filter(t -> t.base() != null)
                        .filter(t -> base.equals(resolve.bind(file, t.base())))
                        .forEach(out::add);
            }
        });
        out.sort(
                Comparator.comparing(ClassFacts.Type::file).thenComparingInt(t -> t.cls().start()));
        children.put(base, out);
        return out;
    }

    /**
     * The classes whose instances run the code at a place: the class around it first, then those
     * that inherit the method {@code around}. One null when nobody extends the class.
     */
    List<ClassFacts.@Nullable Type> running(
            String file, FileInfo.@Nullable Cls cls, FileInfo.@Nullable Fn around) {
        List<ClassFacts.@Nullable Type> out = new ArrayList<>();
        out.add(null);
        ClassFacts.Type own = cls == null ? null : facts(file).at(cls.start());
        if (own == null || children(own.binding()).isEmpty()) {
            return out;
        }
        out.set(0, own);
        String method = around == null || around.owner().isEmpty() ? "" : around.name();
        heirs(own, method, out);
        return out;
    }

    /** Adds the classes below one that do not declare the method themselves. */
    private void heirs(ClassFacts.Type of, String method, List<ClassFacts.@Nullable Type> out) {
        for (ClassFacts.Type t : children(of.binding())) {
            if (!t.declares(method) && !out.contains(t)) {
                out.add(t);
                heirs(t, method, out);
            }
        }
    }

    /**
     * The requests that stand when code runs in several classes: those of the concrete ones. The
     * class that holds the code keeps its own when no concrete class inherits the code, or when it
     * can be made itself and knows as much of the path as they do.
     */
    static List<Request> kept(List<ClassFacts.@Nullable Type> running, List<Sent> sent) {
        ClassFacts.Type own = running.get(0);
        if (own == null || running.stream().skip(1).allMatch(ClassFacts.Type::isAbstract)) {
            return sent.stream()
                    .filter(s -> Objects.equals(own, s.self()))
                    .map(Sent::request)
                    .toList();
        }
        List<Request> out = new ArrayList<>();
        sent.stream()
                .filter(s -> !own.equals(s.self()) && !s.self().isAbstract())
                .forEach(s -> out.add(s.request()));
        int known = out.stream().mapToInt(Classes::unknowns).min().orElse(0);
        sent.stream()
                .filter(s -> own.equals(s.self()) && !own.isAbstract())
                .filter(s -> unknowns(s.request()) <= known)
                .forEach(s -> out.add(s.request()));
        return out;
    }

    private static int unknowns(Request request) {
        return request.url().split(Pattern.quote(Fold.ANY), -1).length - 1;
    }

    /**
     * What gives a field or getter its value in an instance of {@code self}: the one source in the
     * lowest class that has any. Null when that class has several, or one changes it later.
     */
    @Nullable Source value(ClassFacts.Type self, String name, boolean isStatic) {
        Source own =
                source(
                        self,
                        name,
                        m -> m.kind() != ClassFacts.Kind.METHOD && m.isStatic() == isStatic);
        boolean changed = chain(self).stream().anyMatch(t -> t.changed().contains(name));
        return changed ? null : own;
    }

    /** The method a call on an instance of {@code self}, or on the class, runs; or null. */
    @Nullable Source method(ClassFacts.Type self, String name, boolean isStatic) {
        return source(
                self, name, m -> m.kind() == ClassFacts.Kind.METHOD && m.isStatic() == isStatic);
    }

    private @Nullable Source source(
            ClassFacts.Type self, String name, Predicate<ClassFacts.Member> wanted) {
        for (ClassFacts.Type t : chain(self)) {
            List<ClassFacts.Member> hits =
                    t.members().stream().filter(m -> m.name().equals(name)).filter(wanted).toList();
            if (!hits.isEmpty()) {
                return hits.size() == 1 ? new Source(t, hits.get(0)) : null;
            }
            if (t.methods().contains(name)) {
                return null;
            }
        }
        return null;
    }

    /**
     * What the constructor parameter {@code index} of {@code owner} holds in an instance of {@code
     * self}: the argument the nearest class below passes to {@code super}, else the token it
     * injects, else its default.
     */
    @Nullable Given given(ClassFacts.Type self, ClassFacts.Type owner, int index) {
        List<ClassFacts.Type> chain = chain(self);
        for (int below = chain.indexOf(owner) - 1; below >= 0; below--) {
            ClassFacts.Constructor made = chain.get(below).constructor();
            // a class without a constructor passes all it is given
            if (made != null) {
                List<WebNode> passed = made.passed();
                return passed != null && index < passed.size()
                        ? new Given(chain.get(below), passed.get(index))
                        : byDefault(owner, index);
            }
        }
        Given token = injected(owner, index);
        return token == null ? byDefault(owner, index) : token;
    }

    /** The token a parameter is decorated with ({@code @Inject(TOKEN)}), or null. */
    private static @Nullable Given injected(ClassFacts.Type owner, int index) {
        ClassFacts.Constructor own = owner.constructor();
        if (own == null || index >= own.params().size()) {
            return null;
        }
        return own.params().get(index).children().stream()
                .filter(c -> "decorator".equals(c.kind()))
                .flatMap(c -> FileInfo.named(c).stream())
                .filter(Classes::injects)
                .flatMap(c -> c.children().stream())
                .filter(c -> "arguments".equals(c.field()))
                .flatMap(c -> FileInfo.named(c).stream())
                .findFirst()
                .map(token -> new Given(owner, token))
                .orElse(null);
    }

    private static boolean injects(WebNode decorator) {
        WebNode name = decorator.child("function");
        return name != null && "Inject".equals(name.text());
    }

    private static @Nullable Given byDefault(ClassFacts.Type owner, int index) {
        ClassFacts.Constructor own = owner.constructor();
        WebNode value =
                own == null || index >= own.params().size()
                        ? null
                        : own.params().get(index).child("value");
        return value == null ? null : new Given(owner, value);
    }
}
