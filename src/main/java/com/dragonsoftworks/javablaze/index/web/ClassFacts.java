package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The classes of one web file, with what gives their members a value. */
record ClassFacts(List<Type> types) {

    /** What a member takes its value from. */
    enum Kind {
        /** The initializer of a field. */
        FIELD,
        /** A statement of the constructor. */
        ASSIGNED,
        /** The one expression a getter returns. */
        GETTER,
        /** The one expression a method returns for its parameters. */
        METHOD,
        /** A constructor parameter that declares a field: it is at {@code index}. */
        PARAMETER
    }

    /** One source of a member's value; {@code node} is null for a parameter. */
    record Member(
            String name,
            Kind kind,
            boolean isStatic,
            int index,
            List<String> params,
            Map<Integer, WebNode> defaults,
            Map<String, FileInfo.Property> properties,
            @Nullable WebNode node) {}

    /** What the constructor of a class takes and what it passes on to {@code super}. */
    record Constructor(List<WebNode> params, @Nullable List<WebNode> passed) {}

    /**
     * A class: the name it extends, its members, the names of its fields that change outside its
     * constructor's own statements, and its constructor when it has one.
     */
    record Type(
            String file,
            FileInfo.Cls cls,
            boolean isAbstract,
            @Nullable String base,
            List<Member> members,
            Set<String> changed,
            Set<String> methods,
            @Nullable Constructor constructor) {

        boolean holds(int at) {
            return cls.start() <= at && at < cls.end();
        }

        Resolve.Binding binding() {
            return new Resolve.Binding(file, cls.name());
        }

        /** What callers of one of its methods bind to. */
        Resolve.Binding binding(String method) {
            return new Resolve.Binding(file, cls.name() + "." + method);
        }

        /** Whether it has a method of its own of that name; a constructor hides none. */
        boolean declares(String method) {
            return !"constructor".equals(method)
                    && (methods.contains(method)
                            || members.stream().anyMatch(m -> m.name().equals(method)));
        }
    }

    static ClassFacts of(Syntax syntax, String file, String text) {
        List<Map<String, WebNode>> rows = syntax.query(file, text, HttpRules.classes());
        List<FileInfo.Cls> classes = new ArrayList<>();
        for (Map<String, WebNode> row : rows) {
            if (row.containsKey("span_c")) {
                classes.add(FileInfo.Cls.of(row));
            }
        }
        List<Type> types = new ArrayList<>();
        for (FileInfo.Cls c : classes) {
            types.add(new Reader(file, c, classes).read(rows));
        }
        return new ClassFacts(types);
    }

    /** The innermost class around an offset, or null. */
    @Nullable Type at(int offset) {
        Type in = null;
        for (Type t : types) {
            if (t.holds(offset) && (in == null || t.cls().start() > in.cls().start())) {
                in = t;
            }
        }
        return in;
    }

    /** The one class of a name, or null. */
    @Nullable Type named(String name) {
        List<Type> hits = types.stream().filter(t -> t.cls().name().equals(name)).toList();
        return hits.size() == 1 ? hits.get(0) : null;
    }

    /** Gathers the rows that stand in one class. */
    private static final class Reader {
        private final String file;
        private final FileInfo.Cls cls;
        private final List<FileInfo.Cls> all;
        private final Set<Integer> statics = new HashSet<>();
        private final Set<Integer> getters = new HashSet<>();
        private final List<Member> members = new ArrayList<>();
        private final List<String> assigned = new ArrayList<>();
        private final Set<String> methods = new HashSet<>();
        private @Nullable String base;
        private @Nullable WebNode params;
        private @Nullable WebNode passed;

        Reader(String file, FileInfo.Cls cls, List<FileInfo.Cls> all) {
            this.file = Objects.requireNonNull(file);
            this.cls = Objects.requireNonNull(cls);
            this.all = Objects.requireNonNull(all);
        }

        private boolean mine(@Nullable WebNode node) {
            return node != null && cls.equals(FileInfo.classAt(all, node.start()));
        }

        Type read(List<Map<String, WebNode>> rows) {
            // what a member is comes in rows of its own
            for (Map<String, WebNode> row : rows) {
                if (mine(row.get("static"))) {
                    statics.add(row.get("static").start());
                } else if (mine(row.get("getter"))) {
                    getters.add(row.get("getter").start());
                } else if (mine(row.get("base"))) {
                    base = row.get("base").text();
                } else if (mine(row.get("cp"))) {
                    params = row.get("cp");
                } else if (mine(row.get("sa"))) {
                    passed = row.get("sa");
                }
            }
            rows.forEach(this::member);
            List<WebNode> declared = params == null ? List.of() : FileInfo.named(params);
            for (int i = 0; i < declared.size(); i++) {
                parameter(declared.get(i), i);
            }
            members.stream()
                    .filter(m -> m.kind() == Kind.ASSIGNED)
                    .forEach(m -> assigned.remove(m.name()));
            return new Type(
                    file,
                    cls,
                    cls.isAbstract(),
                    base,
                    List.copyOf(members),
                    Set.copyOf(assigned),
                    Set.copyOf(methods),
                    params == null
                            ? null
                            : new Constructor(
                                    declared, passed == null ? null : FileInfo.named(passed)));
        }

        private void member(Map<String, WebNode> row) {
            if (mine(row.get("fd"))) {
                add(row.get("fd"), Kind.FIELD, List.of(), Map.of(), Map.of(), row.get("fv"));
            } else if (mine(row.get("ca"))) {
                add(row.get("ca"), Kind.ASSIGNED, List.of(), Map.of(), Map.of(), row.get("cv"));
            } else if (mine(row.get("mv"))) {
                WebNode name = row.get("mn");
                Kind kind = getters.contains(name.start()) ? Kind.GETTER : Kind.METHOD;
                add(
                        name,
                        kind,
                        FileInfo.paramNames(row.get("mp")),
                        FileInfo.paramDefaults(row.get("mp")),
                        FileInfo.paramProperties(row.get("mp")),
                        row.get("mv"));
            } else if (mine(row.get("method"))) {
                methods.add(row.get("method").text());
            } else if (mine(row.get("fa"))) {
                assigned.add(row.get("fa").text());
            }
        }

        private void add(
                WebNode name,
                Kind kind,
                List<String> given,
                Map<Integer, WebNode> defaults,
                Map<String, FileInfo.Property> properties,
                WebNode node) {
            boolean isStatic = statics.contains(name.start());
            members.add(
                    new Member(name.text(), kind, isStatic, -1, given, defaults, properties, node));
        }

        /** A parameter with a modifier declares a field. */
        private void parameter(WebNode param, int index) {
            WebNode name = param.child("pattern");
            boolean field =
                    param.children().stream()
                            .anyMatch(c ->
                                    "accessibility_modifier".equals(c.kind())
                                            || "override_modifier".equals(c.kind())
                                            || "readonly".equals(c.kind()));
            if (field && name != null && name.text() != null) {
                members.add(
                        new Member(
                                name.text(),
                                Kind.PARAMETER,
                                false,
                                index,
                                List.of(),
                                Map.of(),
                                Map.of(),
                                null));
            }
        }
    }
}
