package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.AnnotationText;

import org.eclipse.jdt.internal.compiler.ast.Annotation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The uses written inside strings. A file's strings are kept as they are read; once every type is
 * known they become the same sites, member uses and type uses that code gives.
 */
final class WrittenUses {

    /** What a kept string says. */
    enum Kind {
        /** An expression that may call beans by name. */
        EXPRESSION
    }

    /** One kept string: where it is written and what it says. */
    record Written(Ctx ctx, int line, Kind kind, String text) {}

    // regex: @bean.method( in an expression
    private static final Pattern BEAN_CALL =
            Pattern.compile("@([A-Za-z_$][\\w$]*)\\s*\\??\\.\\s*([A-Za-z_$][\\w$]*)\\s*\\(");

    /** Keeps the strings of a declaration's annotations that may name something. */
    static void keep(
            List<Written> out,
            Ctx ctx,
            Annotation[] anns,
            UnaryOperator<String> consts,
            IntUnaryOperator line) {
        for (Annotation a : anns == null ? new Annotation[0] : anns) {
            AnnotationText.strings(
                    a,
                    consts,
                    (annotation, attribute, text, at) -> {
                        if (BEAN_CALL.matcher(text).find()) {
                            int on = line.applyAsInt(at.sourceStart);
                            out.add(new Written(ctx, on, Kind.EXPRESSION, text));
                        }
                    });
        }
    }

    private final SourceIndex index;
    private final Set<String> memberNames;
    private final TypeScope scope;
    private Map<String, Set<FType>> beans;

    WrittenUses(SourceIndex index, Set<String> memberNames) {
        this.index = Objects.requireNonNull(index);
        this.memberNames = Objects.requireNonNull(memberNames);
        this.scope = new TypeScope(index);
    }

    /** Adds the uses the files' strings hold to the index. */
    void add(List<SourceIndex.Parsed> parsed) {
        for (SourceIndex.Parsed p : parsed) {
            for (Written w : p.written()) {
                switch (w.kind()) {
                    case EXPRESSION -> beanCalls(w);
                }
            }
        }
    }

    private void beanCalls(Written w) {
        Matcher m = BEAN_CALL.matcher(w.text());
        while (m.find()) {
            Set<FType> named = beans().getOrDefault(Marker.quoted(m.group(1)), Set.of());
            if (named.size() == 1) {
                FType bean = named.iterator().next();
                call(w, new TExpr.Named(bean.fqn), m.group(2), arguments(w.text(), m.end()));
            }
        }
    }

    /** The number of arguments after an open parenthesis; -1 when it does not close. */
    private static int arguments(String text, int from) {
        int depth = 0;
        int commas = 0;
        boolean any = false;
        char quote = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if ("([{".indexOf(c) >= 0) {
                depth++;
            } else if (depth == 0 && c == ')') {
                return any ? commas + 1 : 0;
            } else if (")]}".indexOf(c) >= 0) {
                depth--;
            } else if (depth == 0 && c == ',') {
                commas++;
            }
            any |= !Character.isWhitespace(c);
        }
        return -1;
    }

    /** The bean classes of the main code by their quoted names. */
    private Map<String, Set<FType>> beans() {
        if (beans == null) {
            beans = new HashMap<>();
            index.typesBySimple.values().forEach(ts -> ts.forEach(this::addBeans));
        }
        return beans;
    }

    private void addBeans(FType t) {
        if (t.beanName != null) {
            Beans.names(t).known().forEach(name -> bean(name, t));
        }
        for (FMethod m : t.methods) {
            if (m.annotations.contains(SpringRules.BEAN) && m.ret != null) {
                List<FType> made = scope.named(m.ret, t.file, t);
                if (made.size() == 1) {
                    Beans.names(m).known().forEach(name -> bean(name, made.get(0)));
                }
            }
        }
    }

    private void bean(String name, FType type) {
        beans.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(type);
    }

    private void call(Written w, TExpr on, String name, int argc) {
        if (argc < 0) {
            return;
        }
        Site site = new Site();
        site.ctx = w.ctx();
        site.line = w.line();
        site.name = name;
        site.recv = on;
        site.argc = argc;
        for (int i = 0; i < argc; i++) {
            site.args.add(new TExpr.Unknown());
        }
        (w.ctx().file.test ? index.testSitesByName : index.sitesByName)
                .computeIfAbsent(name, k -> new ArrayList<>())
                .add(site);
    }
}
