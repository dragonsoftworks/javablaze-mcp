package audit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;

/** Where things stand: {@code search} and {@code source}. */
final class Places {

    // regex: the lines a part of a source answer covers
    private static final Pattern HEADER = Pattern.compile("^(\\S+\\.java:\\d+-\\d+)  ");

    private final Path root;
    private final Truth truth;
    private final Answers answers;

    Places(Path root, Truth truth, Answers answers) {
        this.root = Objects.requireNonNull(root);
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    /** The lines {@code source} shows of a method, a constructor or a field. */
    List<Score> source() {
        Score score = new Score("source");
        for (String kind : List.of("method", "constructor", "field")) {
            truth.byName(Element.class, e -> kind.equals(kindOf(e)) && !built(e))
                    .forEach((name, all) -> source(score, name, all));
        }
        return List.of(score);
    }

    private boolean built(Element e) {
        return truth.decl(e).name().contains("Builder.");
    }

    private static String kindOf(Element e) {
        if (e instanceof TypeElement) {
            return "type";
        }
        if (e.getKind().isField()) {
            return "field";
        }
        return e.getKind() == ElementKind.CONSTRUCTOR ? "constructor" : "method";
    }

    private void source(Score score, String name, List<Element> all) {
        Set<String> want = new TreeSet<>();
        all.forEach(e -> want.add(whole(truth.decl(e))));
        String q = "source " + name;
        Set<String> got =
                answers.text(q)
                        .lines()
                        .map(HEADER::matcher)
                        .filter(Matcher::find)
                        .map(m -> m.group(1))
                        .collect(Collectors.toCollection(TreeSet::new));
        // a method and a field can share a name, and so can types of two packages
        Set<String> fine =
                truth.decls().values().stream()
                        .filter(d -> d.endsIn(name))
                        .map(Places::whole)
                        .collect(Collectors.toSet());
        score.add(q, want, fine, got);
    }

    private static String whole(Truth.Decl d) {
        return d.file() + ":" + d.whole();
    }

    List<Score> search() {
        Score type = new Score("search type");
        Score member = new Score("search member");
        Map<String, List<TypeElement>> types = truth.byName(TypeElement.class, t -> true);
        Map<String, Set<String>> bySimple = new TreeMap<>();
        types.values().stream()
                .flatMap(List::stream)
                .forEach(t ->
                        bySimple.computeIfAbsent(t.getSimpleName().toString(), k -> new TreeSet<>())
                                .add(truth.decl(t).place()));
        bySimple.forEach((name, want) -> type(type, name, want));
        types.forEach((name, all) -> {
            if (all.size() == 1 && !name.contains(".")) {
                members(member, name, all.getFirst());
            }
        });
        return List.of(type, member);
    }

    private void type(Score score, String name, Set<String> want) {
        Pattern row =
                Pattern.compile(
                        "(?:[\\w$]+\\.)*" + Pattern.quote(name) + "(?: \\(\\d+ members?\\))?");
        String q = "search " + name;
        Set<String> got =
                answers.rows(q).stream()
                        .filter(r -> row.matcher(r.text()).matches())
                        .map(Answers.Row::place)
                        .collect(Collectors.toCollection(TreeSet::new));
        // a member of the same name is a fair row
        Set<String> fine = new HashSet<>();
        truth.decls()
                .forEach((e, d) -> {
                    if (e.getSimpleName().contentEquals(name)) {
                        fine.add(d.place());
                    }
                });
        score.add(q, want, fine, got);
    }

    private void members(Score score, String name, TypeElement type) {
        Set<String> want = new TreeSet<>();
        for (Element m : type.getEnclosedElements()) {
            if (!(m instanceof TypeElement) && truth.declared(m) && !lombokLog(m)) {
                want.add(truth.decl(m).place());
            }
        }
        String q = "search " + name + ".*";
        Set<String> got =
                answers.rows(q).stream()
                        .filter(r -> r.text().startsWith(name + "."))
                        .map(Answers.Row::place)
                        .collect(Collectors.toCollection(TreeSet::new));
        String file = truth.decl(type).file();
        Set<String> fine = new HashSet<>();
        truth.decls().values().stream()
                .filter(d -> d.file().equals(file))
                .forEach(d -> fine.add(d.place()));
        // Lombok's own members sit on an annotation line; web code of the same name is scored by
        // the web judge
        got.stream()
                .filter(r -> !r.contains(".java:") || r.startsWith(file + ":") && annotation(r))
                .forEach(fine::add);
        score.add(q, want, fine, got);
    }

    /** Lombok's logger: javac puts it at its first use. */
    private boolean lombokLog(Element m) {
        return m.getSimpleName().contentEquals("log")
                && !lineAt(truth.decl(m).place()).contains("Logger");
    }

    private boolean annotation(String place) {
        return lineAt(place).strip().startsWith("@");
    }

    /** The text of a {@code file:line} place. */
    private String lineAt(String place) {
        int colon = place.lastIndexOf(':');
        int line = Integer.parseInt(place.substring(colon + 1));
        try {
            return Files.readAllLines(root.resolve(place.substring(0, colon))).get(line - 1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
