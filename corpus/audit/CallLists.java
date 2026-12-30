package audit;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;

/** {@code calls}, one level deep and at its default depth. */
final class CallLists {

    private static final int DEFAULT_DEPTH = 3;

    /** What the compiler writes into every record. */
    private static final Set<String> OF_OBJECT = Set.of("equals", "hashCode", "toString");

    private final Truth truth;
    private final Answers answers;
    private final Score direct = new Score("calls depth 1");
    private final Score deep = new Score("calls default depth");

    CallLists(Truth truth, Answers answers) {
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    List<Score> score() {
        Map<String, List<ExecutableElement>> names =
                truth.byName(ExecutableElement.class, m -> true);
        names.forEach((name, all) -> {
            if (Answers.sampled(name, names.size(), 2000)) {
                ask(name, all);
            }
        });
        return List.of(direct, deep);
    }

    private void ask(String name, List<ExecutableElement> all) {
        Set<String> overrides =
                all.stream()
                        .flatMap(m -> truth.related(m).stream())
                        .map(CallLists::callee)
                        .collect(Collectors.toSet());
        Set<Element> level = next(all);
        // a call of an interface method goes on into what implements it
        Set<Element> below = next(withImplementations(all));
        Set<String> nearby = names(withImplementations(below));
        nearby.addAll(overrides);
        String q = "calls " + name;
        String one = q + " depth 1";
        direct.add(one, names(level), nearby, answers.called(one));
        Set<Element> seen = new LinkedHashSet<>(level);
        for (int depth = 2; depth <= DEFAULT_DEPTH; depth++) {
            level = next(level);
            level.removeAll(seen);
            seen.addAll(level);
            below.addAll(next(withImplementations(below)));
        }
        nearby.addAll(names(withImplementations(below)));
        deep.add(q, names(seen), nearby, answers.called(q));
    }

    private Set<Element> withImplementations(Collection<? extends Element> level) {
        Set<Element> out = new LinkedHashSet<>(level);
        level.forEach(e -> {
            if (e instanceof ExecutableElement m) {
                out.addAll(truth.related(m));
            }
        });
        return out;
    }

    private Set<Element> next(Collection<? extends Element> level) {
        Set<Element> out = new LinkedHashSet<>();
        level.forEach(e -> out.addAll(truth.callees(e)));
        return out;
    }

    /** Callees whose type stands in the sources. */
    private Set<String> names(Collection<Element> list) {
        return list.stream()
                .filter(e -> truth.declared(e.getEnclosingElement()))
                .filter(e -> truth.declared(e) || !OF_OBJECT.contains(e.getSimpleName().toString()))
                .map(CallLists::callee)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String callee(Element e) {
        int params = e instanceof ExecutableElement m ? m.getParameters().size() : 0;
        return Truth.display(Truth.owner(e)) + "." + e.getSimpleName() + "/" + params;
    }
}
