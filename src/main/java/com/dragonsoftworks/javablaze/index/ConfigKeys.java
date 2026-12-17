package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Bind;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntUnaryOperator;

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
            FFile file, char[] src, Map<String, String> consts, IntUnaryOperator line) {

        /** The literal prefix of a type's {@code @ConfigurationProperties}, or null. */
        public String prefix(TypeDeclaration td) {
            if (td.annotations != null) {
                for (Annotation a : td.annotations) {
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
            } else if (a instanceof NormalAnnotation na
                    && na.memberValuePairs != null
                    && na.memberValuePairs.length > 0
                    && "prefix".equals(new String(na.memberValuePairs[0].name))) {
                first = na.memberValuePairs[0].value;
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
                    for (String key : SpringRules.valueKeys(a, src, consts)) {
                        t.binds.add(new Bind(t.simple, key, line.applyAsInt(a.sourceStart)));
                    }
                }
            }
        }

        /** Keys a method's annotations read (schedules), bound to the method's name. */
        public void methodKeys(FType t, AbstractMethodDeclaration md, String name) {
            if (md.annotations != null) {
                for (Annotation a : md.annotations) {
                    String simple = Names.typeName(a.type);
                    if ("Scheduled".equals(simple)
                            && !SpringRules.backgroundAnnotation(file, simple)) {
                        continue;
                    }
                    for (String key : SpringRules.valueKeys(a, src, consts)) {
                        t.binds.add(new Bind(name, key, line.applyAsInt(a.sourceStart)));
                    }
                }
            }
        }

        /** A field is bound by its own @Value key, else by the type's prefix and its kebab name. */
        public void field(FType t, FieldDeclaration f) {
            String name = new String(f.name);
            int at = line.applyAsInt(f.sourceStart);
            if (f.annotations != null) {
                for (Annotation a : f.annotations) {
                    List<String> keys = SpringRules.valueKeys(a, src, consts);
                    if (!keys.isEmpty()) {
                        t.binds.add(new Bind(name, keys.get(0), at));
                        return;
                    }
                }
            }
            if (t.configPrefix != null && !f.isStatic()) {
                t.binds.add(new Bind(name, t.configPrefix + "." + kebab(name), at));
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
    }

    private final SourceIndex index;
    private List<Line> lines;

    /** Config files that could not be read; they list nothing. */
    public int unreadable;

    public ConfigKeys(SourceIndex index) {
        this.index = index;
    }

    /** Key spelling as Spring binds it: case, dashes and underscores do not count. */
    public static String norm(String key) {
        return key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
    }

    /** The field a getter, setter or record accessor of the type reads or writes, or null. */
    public Bound boundBy(FMethod m) {
        for (Bind b : m.owner.binds) {
            if (accessor(m, b.field())) {
                return new Bound(m.owner, b);
            }
        }
        return null;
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
        List<Bound> out = new ArrayList<>();
        for (FFile f : index.files()) {
            for (FType t : f.types) {
                for (Bind b : t.binds) {
                    if (norm(b.key()).equals(norm(key))) {
                        out.add(new Bound(t, b));
                    }
                }
            }
        }
        return out;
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
            if (l.set() ? norm(l.key()).equals(want) : l.key().equals(want)) {
                out.add(new Line(l.file(), l.line(), key, l.set()));
            }
        }
        return out;
    }

    /** Whether any file sets the key or any field is bound to it. */
    public boolean known(String key) {
        return !boundTo(key).isEmpty() || !linesOf(key).isEmpty();
    }

    private List<Line> all() {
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
        } catch (IOException | RuntimeException e) {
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
