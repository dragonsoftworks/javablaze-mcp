package audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;

/** {@code entry_points}: Spring routes, listeners and scheduled methods. */
final class EntryPoints {

    private static final String WEB = "org.springframework.web.bind.annotation.";
    private static final String MAPPING = "Mapping";
    private static final String REQUEST_MAPPING = "RequestMapping";
    private static final Set<String> JOBS = Set.of("Scheduled", "PreDestroy", "PostConstruct");

    private final Truth truth;
    private final Answers answers;
    private final Set<String> routes = new TreeSet<>();
    private final Set<String> jobs = new TreeSet<>();

    EntryPoints(Truth truth, Answers answers) {
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    List<Score> score() {
        for (Element e : truth.decls().keySet()) {
            if (e instanceof ExecutableElement m && !truth.testCode(m)) {
                m.getAnnotationMirrors().forEach(a -> read(m, a));
            }
        }
        Set<String> gotRoutes = new TreeSet<>();
        for (Answers.Row r : answers.javaRows("entry_points routes")) {
            gotRoutes.add(r.text().replaceAll("\\(.*", "").replaceAll("  \\[.*", ""));
        }
        Set<String> gotJobs = new TreeSet<>();
        for (String group : List.of("listeners", "scheduled")) {
            for (Answers.Row r : answers.javaRows("entry_points " + group)) {
                gotJobs.add(r.text().replaceAll("\\(.*", ""));
            }
        }
        return List.of(
                compare("entry_points routes", routes, gotRoutes),
                compare("entry_points jobs", jobs, gotJobs));
    }

    /** One question per row, so that a perfect answer is one right row. */
    private static Score compare(String group, Set<String> want, Set<String> got) {
        Score score = new Score(group);
        Set<String> all = new TreeSet<>(want);
        all.addAll(got);
        for (String one : all) {
            score.add(group, only(want, one), Set.of(), only(got, one));
        }
        return score;
    }

    private static Set<String> only(Set<String> from, String one) {
        return from.contains(one) ? Set.of(one) : Set.of();
    }

    private void read(ExecutableElement m, AnnotationMirror a) {
        String type = Marks.type(a);
        String simple = Marks.simple(a);
        String name = truth.decl(m).name();
        if (type.startsWith(WEB)
                && simple.endsWith(MAPPING)
                && !simple.endsWith("ExchangeMapping")) {
            String verb = verb(a, simple);
            for (String base : served(m)) {
                paths(a).forEach(p -> routes.add(verb + " " + join(base, p) + " -> " + name));
            }
        } else if (JOBS.contains(simple)
                || simple.endsWith("EventListener")
                || simple.endsWith("ApplicationModuleListener")) {
            jobs.add(simple + " -> " + name);
        }
    }

    private static String verb(AnnotationMirror a, String simple) {
        if (!REQUEST_MAPPING.equals(simple)) {
            return simple.substring(0, simple.length() - MAPPING.length()).toUpperCase(Locale.ROOT);
        }
        List<String> methods = Marks.values(a).getOrDefault("method", List.of("ANY"));
        return String.join(", ", methods);
    }

    /**
     * The class-level paths a mapped method is served under: of its class, or of each concrete
     * class that inherits it.
     */
    private List<String> served(ExecutableElement m) {
        TypeElement owner = Truth.owner(m);
        List<String> out = new ArrayList<>();
        if (owner.getKind() == ElementKind.CLASS && isAbstract(owner)) {
            for (Element e : truth.decls().keySet()) {
                if (e instanceof TypeElement t && inherits(t, m)) {
                    out.addAll(inheritedPaths(t));
                }
            }
        }
        return out.isEmpty() ? classPaths(owner) : out;
    }

    private static boolean isAbstract(TypeElement t) {
        return t.getModifiers().contains(Modifier.ABSTRACT);
    }

    private boolean inherits(TypeElement t, ExecutableElement m) {
        return t.getKind() == ElementKind.CLASS
                && !isAbstract(t)
                && !truth.testCode(t)
                && truth.types()
                        .isSubtype(
                                truth.types().erasure(t.asType()),
                                truth.types().erasure(Truth.owner(m).asType()))
                && truth.elements().getAllMembers(t).contains(m);
    }

    /** The paths of the nearest class, from this one up, that is mapped. */
    private List<String> inheritedPaths(TypeElement from) {
        Element c = from;
        while (c instanceof TypeElement t && !Marks.has(t, REQUEST_MAPPING)) {
            c = truth.types().asElement(t.getSuperclass());
        }
        return c == null ? List.of("") : classPaths(c);
    }

    private static List<String> classPaths(Element type) {
        for (AnnotationMirror a : type.getAnnotationMirrors()) {
            if (REQUEST_MAPPING.equals(Marks.simple(a))) {
                return paths(a);
            }
        }
        return List.of("");
    }

    private static List<String> paths(AnnotationMirror a) {
        for (String name : List.of("value", "path")) {
            List<String> given = Marks.values(a).getOrDefault(name, List.of());
            if (!given.isEmpty()) {
                return given;
            }
        }
        return List.of("");
    }

    private static String join(String base, String path) {
        String full = ("/" + base + "/" + path).replaceAll("/+", "/");
        return full.length() > 1 && full.endsWith("/")
                ? full.substring(0, full.length() - 1)
                : full;
    }
}
