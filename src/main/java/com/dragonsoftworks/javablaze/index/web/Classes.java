package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** What the classes of a project hold, and what they inherit from one another. */
final class Classes {

    /** How many base classes are followed. */
    private static final int DEPTH = 6;

    /** What gives a member its value, and the class that states it. */
    record Source(ClassFacts.Type owner, ClassFacts.Member member) {}

    /** What a constructor parameter is given: an expression, and the class it stands in. */
    record Given(ClassFacts.Type owner, WebNode node) {}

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
     * self}: the argument the nearest class below passes to {@code super}, else its default.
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
        return byDefault(owner, index);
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
