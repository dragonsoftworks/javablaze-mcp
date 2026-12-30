package audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;

/**
 * {@code used_by} of a config key: the fields, conditions and parameters bound to it, and the uses
 * of those fields.
 */
final class ConfigKeys {

    // regex: the key of a placeholder, and the capitals of a camel-case name
    private static final Pattern HOLDER = Pattern.compile("\\$\\{([^:}]+)");
    private static final Pattern CAPITAL = Pattern.compile("([A-Z])");

    private final Truth truth;
    private final Answers answers;
    private final Map<String, Set<String>> want = new TreeMap<>();
    private final Map<String, Set<String>> fine = new TreeMap<>();

    ConfigKeys(Truth truth, Answers answers) {
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    List<Score> score() {
        for (Element e : truth.decls().keySet()) {
            if (!truth.testCode(e)) {
                marks(e).forEach(a -> read(e, a));
            }
        }
        Score score = new Score("used_by config key");
        want.forEach((key, users) -> {
            String q = "used_by " + key;
            score.add(q, users, fine.getOrDefault(key, Set.of()), answers.keys(q));
        });
        return List.of(score);
    }

    /** The annotations of a declaration and of its parameters. */
    private static List<AnnotationMirror> marks(Element e) {
        List<AnnotationMirror> marks = new ArrayList<>(e.getAnnotationMirrors());
        if (e instanceof ExecutableElement m) {
            m.getParameters().forEach(p -> marks.addAll(p.getAnnotationMirrors()));
        }
        return marks;
    }

    private void read(Element e, AnnotationMirror a) {
        Map<String, List<String>> values = Marks.values(a);
        switch (Marks.simple(a)) {
            case "ConfigurationProperties" -> {
                if (e instanceof TypeElement t) {
                    bind(t, first(values, "prefix", "value"), List.of(t));
                }
            }
            case "ConditionalOnProperty" -> {
                String prefix = first(values, "prefix");
                String name = first(values, "name", "value");
                users(want, prefix.isEmpty() ? name : prefix + "." + name)
                        .add(truth.around(truth.decl(e)));
            }
            case "Value", "Scheduled" -> values.values().forEach(v -> placeholder(e, v));
            default -> {}
        }
    }

    /** The first value of the first attribute that is written, or "". */
    private static String first(Map<String, List<String>> values, String... names) {
        for (String name : names) {
            List<String> given = values.getOrDefault(name, List.of());
            if (!given.isEmpty()) {
                return given.getFirst();
            }
        }
        return "";
    }

    private void placeholder(Element e, List<String> value) {
        Matcher m = HOLDER.matcher(value.isEmpty() ? "" : value.getFirst());
        if (m.find()) {
            reach(e, m.group(1));
        }
    }

    /** Binds the fields of a properties type below a prefix, nested types included. */
    private void bind(TypeElement t, String prefix, List<TypeElement> path) {
        for (Element f : t.getEnclosedElements()) {
            if (f.getKind() == ElementKind.FIELD
                    && !f.getModifiers().contains(Modifier.STATIC)
                    && truth.declared(f)) {
                String name = CAPITAL.matcher(f.getSimpleName()).replaceAll("-$1");
                String key = prefix + "." + name.toLowerCase(Locale.ROOT);
                reach(f, key);
                nested(f.asType(), key, path);
            }
        }
    }

    private void nested(TypeMirror type, String key, List<TypeElement> path) {
        if (held(type) instanceof DeclaredType d
                && d.asElement() instanceof TypeElement inner
                && truth.declared(inner)
                && inner.getKind() != ElementKind.ENUM
                && !path.contains(inner)) {
            List<TypeElement> on = new ArrayList<>(path);
            on.add(inner);
            bind(inner, key, on);
        }
    }

    /** What a collection of one type argument holds, else the type itself. */
    private static TypeMirror held(TypeMirror type) {
        return type instanceof DeclaredType d
                        && d.getTypeArguments().size() == 1
                        && d.asElement().toString().startsWith("java.util.")
                ? d.getTypeArguments().getFirst()
                : type;
    }

    private void reach(Element e, String key) {
        Set<String> users = users(want, key);
        users.add(truth.around(truth.decl(e)));
        if (!e.getKind().isField()) {
            return;
        }
        users.addAll(truth.keys(truth.usesOf(e)));
        List<? extends Element> beside = Truth.owner(e).getEnclosedElements();
        for (ExecutableElement m : ElementFilter.methodsIn(beside)) {
            boolean getter =
                    m.getSimpleName().equals(e.getSimpleName()) && m.getParameters().isEmpty();
            if (getter || truth.accessorOf(m, e)) {
                users.addAll(truth.keys(truth.usesOf(m)));
            }
        }
        ElementFilter.constructorsIn(beside).stream()
                .filter(truth::declared)
                .forEach(c -> users(fine, key).add(truth.around(truth.decl(c))));
    }

    private static Set<String> users(Map<String, Set<String>> of, String key) {
        return of.computeIfAbsent(key, k -> new TreeSet<>());
    }
}
