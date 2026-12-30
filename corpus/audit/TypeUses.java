package audit;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;

/** {@code used_by} of types. */
final class TypeUses {

    private final Truth truth;
    private final Answers answers;
    private final Score score = new Score("used_by type");

    TypeUses(Truth truth, Answers answers) {
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    List<Score> score() {
        Map<String, List<TypeElement>> names = truth.byName(TypeElement.class, t -> true);
        names.forEach((name, all) -> {
            if (Answers.sampled(name, names.size(), 1500)) {
                ask(name, all);
            }
        });
        return List.of(score);
    }

    private void ask(String name, List<TypeElement> all) {
        Set<Truth.Use> allowed = truth.namesakes(name);
        for (TypeElement t : all) {
            for (Element m : t.getEnclosedElements()) {
                if (!(m instanceof TypeElement)) {
                    allowed.addAll(truth.usesOf(m));
                }
                if (m instanceof ExecutableElement x) {
                    allowed.addAll(truth.usesOf(truth.related(x)));
                }
            }
        }
        Set<String> want = truth.keys(truth.usesOf(all));
        // a type's own lines are no users of it
        Set<String> own =
                want.stream()
                        .filter(k -> all.stream().anyMatch(t -> inside(k, truth.decl(t))))
                        .collect(Collectors.toSet());
        want.removeAll(own);
        Set<String> fine = truth.keys(allowed);
        fine.addAll(own);
        String q = "used_by " + name;
        score.add(q, want, fine, answers.keys(q));
    }

    private static boolean inside(String key, Truth.Decl type) {
        String prefix = type.file() + "#" + type.name();
        return key.startsWith(prefix + ".") || key.startsWith(prefix + ":");
    }
}
