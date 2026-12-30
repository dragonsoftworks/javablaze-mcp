package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Bind;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.rules.spring.ConfigUses;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.AnnotationText;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Config keys by name: the Java fields bound to a key and the lines of the application files that
 * set or mention it. The files are read once, on the first question that needs them.
 */
public final class ConfigKeys {

    /** A field bound to a key, with its type. */
    public record Bound(FType owner, Bind bind) {}

    /** A line of a config file: {@code set} (the key) or {@code uses} (a placeholder of it). */
    public record Line(String file, int line, String key, boolean set) {}

    /** Reads the keys a source file's annotations bind, as it is extracted. */
    public record Binder(
            FFile file, char[] src, UnaryOperator<String> consts, IntUnaryOperator line) {

        /** The literal prefix of a type's {@code @ConfigurationProperties}, or null. */
        public String prefix(TypeDeclaration td) {
            return prefix(td.annotations);
        }

        /** The literal prefix of the first {@code @ConfigurationProperties}, or null. */
        public String prefix(Annotation[] anns) {
            if (anns != null) {
                for (Annotation a : anns) {
                    String prefix = prefix(a);
                    if (prefix != null) {
                        return prefix;
                    }
                }
            }
            return null;
        }

        private String prefix(Annotation a) {
            if (!"ConfigurationProperties".equals(Names.annotationName(a))) {
                return null;
            }
            Expression first = null;
            if (a instanceof SingleMemberAnnotation sm) {
                first = sm.memberValue;
            } else if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
                for (MemberValuePair p : na.memberValuePairs) {
                    String attribute = new String(p.name);
                    if ("prefix".equals(attribute) || "value".equals(attribute)) {
                        first = p.value;
                    }
                }
            }
            String prefix = Literals.literal(first, src);
            if (prefix == null
                    || prefix.isEmpty()
                    || prefix.indexOf('"') >= 0
                    || prefix.indexOf('\'') >= 0) {
                return null;
            }
            prefix = prefix.trim();
            return prefix.isEmpty() ? null : prefix;
        }

        /** Keys a type's conditions read, bound to the type's own name. */
        public void typeKeys(FType t, TypeDeclaration td) {
            if (td.annotations != null) {
                for (Annotation a : td.annotations) {
                    for (String key : ConfigUses.keys(a, src, consts)) {
                        t.binds.add(new Bind(t.simple, key, line.applyAsInt(a.sourceStart)));
                    }
                }
            }
        }

        /**
         * Keys a method's annotations (schedules) and parameters read, bound to the method's name.
         */
        public void methodKeys(FType t, AbstractMethodDeclaration md, String name) {
            for (Argument p : md.arguments == null ? new Argument[0] : md.arguments) {
                for (Annotation a : p.annotations == null ? new Annotation[0] : p.annotations) {
                    bindKeys(t, a, name);
                }
            }
            for (Annotation a : SpringRules.unpacked(md.annotations)) {
                String simple = Names.typeName(a.type);
                // a same-named annotation of another framework binds nothing
                if (!"Scheduled".equals(simple) || SpringRules.backgroundAnnotation(file, simple)) {
                    bindKeys(t, a, name);
                }
            }
        }

        private void bindKeys(FType t, Annotation a, String name) {
            for (String key : ConfigUses.keys(a, src, consts)) {
                t.binds.add(new Bind(name, key, line.applyAsInt(a.sourceStart)));
            }
        }

        /**
         * A field is bound by the keys of its own @Value; the type's prefix binds it in {@link
         * #bound}.
         */
        public void field(FType t, FieldDeclaration f) {
            String name = new String(f.name);
            int at = line.applyAsInt(f.sourceStart);
            if (f.annotations != null) {
                for (Annotation a : f.annotations) {
                    List<String> keys = ConfigUses.keys(a, src, consts);
                    if (!keys.isEmpty()) {
                        keys.forEach(key -> t.binds.add(new Bind(name, key, at)));
                        return;
                    }
                }
            }
        }

        /** A {@code env.getProperty("key")} of an Environment, bound to the method it is in. */
        public void call(Ctx ctx, MessageSend ms) {
            String selector = new String(ms.selector);
            boolean read = "getProperty".equals(selector) || "getRequiredProperty".equals(selector);
            if (!read || ms.arguments == null || !environment(ctx, ms.receiver)) {
                return;
            }
            String key = AnnotationText.text(ms.arguments[0], consts);
            if (key != null && !key.isBlank()) {
                String name = ctx.method == null ? ctx.type.simple : ctx.method.name;
                ctx.type.binds.add(new Bind(name, key, line.applyAsInt(ms.sourceStart)));
            }
        }

        /** Whether an expression is Spring's Environment, as far as its declaration says. */
        private boolean environment(Ctx ctx, Expression receiver) {
            if (receiver instanceof MessageSend get) {
                return "getEnvironment".equals(new String(get.selector));
            }
            String type = null;
            if (receiver instanceof SingleNameReference n) {
                String name = new String(n.token);
                TExpr local = ctx.localAt(name, n.sourceStart);
                type =
                        local instanceof TExpr.Named t
                                ? t.simple()
                                : local == null ? fieldType(ctx.type, name) : null;
            } else if (receiver instanceof FieldReference f) {
                type = fieldType(ctx.type, new String(f.token));
            }
            if (type == null) {
                return false;
            }
            String simple = Names.simple(type);
            String full = simple.equals(type) ? file.single.get(simple) : type;
            boolean spring =
                    full == null
                            ? file.demand.contains("org.springframework.core.env")
                            : full.startsWith("org.springframework.");
            return spring && ENVIRONMENTS.contains(simple);
        }

        private static String fieldType(FType from, String name) {
            for (FType t = from; t != null; t = t.outer) {
                if (t.member(name) != null) {
                    return t.writtenTypes.get(name);
                }
            }
            return null;
        }

        /** Spring Boot's {@code @Name} says what a component or parameter binds from. */
        public void boundName(FType t, String field, Annotation[] anns) {
            for (Annotation a : anns == null ? new Annotation[0] : anns) {
                String full = file.single.get("Name");
                boolean spring =
                        full == null
                                ? file.demand.contains(
                                        "org.springframework.boot.context.properties.bind")
                                : full.startsWith("org.springframework.");
                if (spring && "Name".equals(Names.annotationName(a))) {
                    AnnotationText.strings(
                            a,
                            consts,
                            (annotation, attribute, text, at) -> t.boundNames.put(field, text));
                }
            }
        }

        static String kebab(String camel) {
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
    }

    private static final Set<String> ENVIRONMENTS =
            Set.of("Environment", "ConfigurableEnvironment");

    private static final Set<String> LISTS = Set.of("List", "Set", "Collection");

    private static final Set<String> MAPS =
            Set.of(
                    "Map",
                    "HashMap",
                    "LinkedHashMap",
                    "SortedMap",
                    "TreeMap",
                    "ConcurrentHashMap",
                    "ConcurrentMap");

    private final SourceIndex index;
    private final ReceiverTyping typing;
    private List<Line> lines;
    private List<Bound> bound;

    /** Config files that could not be read; they list nothing. */
    public int unreadable;

    public ConfigKeys(SourceIndex index, ReceiverTyping typing) {
        this.index = Objects.requireNonNull(index);
        this.typing = Objects.requireNonNull(typing);
    }

    /** Key spelling as Spring binds it: case, dashes and underscores do not count. */
    public static String norm(String key) {
        return key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
    }

    /**
     * Whether two normalized keys name the same property; indices match only when both write them.
     */
    private static boolean sameKey(String want, String key) {
        if (want.contains("[") && key.contains("[") && !want.contains("*") && !key.contains("*")) {
            return want.equals(key);
        }
        String[] w = baseNorm(want).split("\\.", -1);
        String[] k = baseNorm(key).split("\\.", -1);
        if (w.length != k.length) {
            return false;
        }
        for (int i = 0; i < w.length; i++) {
            if (!w[i].equals(k[i]) && !"*".equals(w[i]) && !"*".equals(k[i])) {
                return false;
            }
        }
        return true;
    }

    private static String baseNorm(String key) {
        return key.replaceAll("\\[\\d*]", "");
    }

    private static boolean accessor(FMethod m, String field) {
        String cap = Character.toUpperCase(field.charAt(0)) + field.substring(1);
        if (m.recordAccessor) {
            return m.name.equals(field);
        }
        if (m.params.isEmpty()) {
            return m.name.equals("get" + cap) || m.name.equals("is" + cap) || m.name.equals(field);
        }
        return m.params.size() == 1 && m.name.equals("set" + cap);
    }

    /** Every field bound to the key, in file order. */
    public List<Bound> boundTo(String key) {
        String want = norm(key);
        return bound().stream().filter(b -> sameKey(want, norm(b.bind().key()))).toList();
    }

    /** Every binding, those of the types nested in a bound type included. */
    public synchronized List<Bound> bound() {
        if (bound == null) {
            List<Bound> out = new ArrayList<>();
            for (FFile f : index.files()) {
                for (FType t : f.types) {
                    t.binds.forEach(b -> out.add(new Bound(t, b)));
                    if (t.configPrefix != null) {
                        nested(t, t.configPrefix, List.of(t), out);
                    }
                    for (FMethod m : t.methods) {
                        bindBean(m, t, out);
                    }
                }
            }
            bound = out;
        }
        return bound;
    }

    /** A {@code @Bean} method's {@code @ConfigurationProperties} binds its return type's fields. */
    private void bindBean(FMethod m, FType owner, List<Bound> out) {
        if (m.configPrefix == null || m.ret == null) {
            return;
        }
        List<FType> of = typing.named(m.ret, owner.file, owner);
        if (of.size() != 1) {
            return;
        }
        FType value = of.get(0);
        if (value.isEnum || value.isInterface || value.isAnnotation) {
            return;
        }
        nested(value, m.configPrefix, List.of(value), out);
    }

    private record Child(String type, String prefix, boolean map) {}

    private static Child child(FMember m, String key) {
        String type = m.type();
        if (type == null) {
            return new Child(null, key, false);
        }
        String simple = Names.simple(type);
        if (LISTS.contains(simple) && m.args().size() == 1) {
            return new Child(m.args().get(0), key, false);
        }
        if (MAPS.contains(simple) && m.args().size() == 2) {
            return new Child(m.args().get(1), key + ".*", true);
        }
        return new Child(type, key, false);
    }

    /** A type's fields under a prefix, and those of the project types they have. */
    private void nested(FType t, String prefix, List<FType> path, List<Bound> out) {
        for (FMember m : t.members) {
            if (t.statics.contains(m.name())
                    || t.binds.stream().anyMatch(b -> b.field().equals(m.name()))) {
                continue;
            }
            String key = prefix + "." + t.boundNames.getOrDefault(m.name(), Binder.kebab(m.name()));
            out.add(new Bound(t, new Bind(m.name(), key, m.line())));
            Child child = child(m, key);
            if (child.map()) {
                out.add(new Bound(t, new Bind(m.name(), child.prefix(), m.line())));
            }
            List<FType> of =
                    child.type() == null ? List.of() : typing.named(child.type(), t.file, t);
            if (of.size() != 1
                    || of.get(0).isEnum
                    || of.get(0).isInterface
                    || path.contains(of.get(0))) {
                continue;
            }
            FType value = of.get(0);
            nested(
                    value,
                    child.prefix(),
                    Stream.concat(path.stream(), Stream.of(value)).toList(),
                    out);
        }
    }

    /** Every key a file sets or a field is bound to, sorted. */
    public List<String> keys() {
        return Stream.concat(
                        all().stream().filter(Line::set).map(Line::key),
                        bound().stream().map(b -> b.bind().key()))
                .distinct()
                .sorted()
                .toList();
    }

    /** The getters and setters of a bound field. */
    public List<FMethod> accessors(Bound b) {
        return b.owner().methods.stream().filter(m -> accessor(m, b.bind().field())).toList();
    }

    /** The lines that set the key or mention it as a placeholder, in file order. */
    public List<Line> linesOf(String key) {
        String want = norm(key);
        List<Line> out = new ArrayList<>();
        for (Line l : all()) {
            if (sameKey(want, norm(l.key()))) {
                out.add(new Line(l.file(), l.line(), key, l.set()));
            }
        }
        return out;
    }

    /** Whether any file sets the key or any field is bound to it. */
    public boolean known(String key) {
        return !boundTo(key).isEmpty() || !linesOf(key).isEmpty();
    }

    private synchronized List<Line> all() {
        if (lines == null) {
            List<Line> out = new ArrayList<>();
            for (String file : index.configFiles()) {
                read(file, out);
            }
            lines = out;
        }
        return lines;
    }

    private void read(String file, List<Line> out) {
        try {
            String name = Path.of(file).getFileName().toString();
            String text =
                    Files.readString(Path.of(index.root).resolve(file), StandardCharsets.UTF_8);
            String rel = file.replace('\\', '/');
            for (ConfigFiles.Key l : ConfigFiles.keys(name, text)) {
                out.add(new Line(rel, l.line(), l.key(), true));
                placeholders(rel, l, out);
            }
        } catch (IOException | InvalidPathException e) {
            unreadable++;
        }
    }

    /**
     * Every {@code ${key}} or {@code ${key:default}} a value holds, as a "uses" line of that key.
     */
    private static void placeholders(String file, ConfigFiles.Key l, List<Line> out) {
        String raw = l.raw();
        int from = 0;
        while (raw != null) {
            int open = raw.indexOf("${", from);
            if (open < 0) {
                return;
            }
            int end = open + 2;
            while (end < raw.length() && ":}".indexOf(raw.charAt(end)) < 0) {
                end++;
            }
            out.add(new Line(file, l.line(), norm(raw.substring(open + 2, end)), false));
            from = end;
        }
    }
}
