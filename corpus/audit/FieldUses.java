package audit;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;

/** {@code used_by} of fields, constants and record components, with their accessors. */
final class FieldUses {

    private final Truth truth;
    private final Answers answers;
    private final Score component = new Score("used_by record component");
    private final Score field = new Score("used_by field");
    private final Score constant = new Score("used_by constant");

    FieldUses(Truth truth, Answers answers) {
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    List<Score> score() {
        Map<String, List<VariableElement>> names =
                truth.byName(VariableElement.class, f -> f.getKind().isField());
        names.forEach((name, all) -> {
            if (Answers.sampled(name, names.size(), 2500)) {
                ask(name, all);
            }
        });
        return List.of(component, field, constant);
    }

    private void ask(String name, List<VariableElement> all) {
        VariableElement first = all.getFirst();
        TypeElement owner = Truth.owner(first);
        boolean fixed = first.getModifiers().contains(Modifier.STATIC);
        boolean record = owner.getKind() == ElementKind.RECORD && !fixed;
        Set<Truth.Use> want = truth.usesOf(all);
        Set<Truth.Use> allowed = truth.namesakes(name);
        for (VariableElement f : all) {
            accessors(f, record, want, allowed);
            want.addAll(builderSetters(f));
        }
        Set<String> fine = truth.keys(allowed);
        if (record) {
            ElementFilter.constructorsIn(owner.getEnclosedElements()).stream()
                    .filter(truth::declared)
                    .forEach(c -> fine.add(truth.around(truth.decl(c))));
        }
        all.forEach(f -> fine.addAll(readByFrameworks(f)));
        String q = "used_by " + name;
        group(record, fixed).add(q, truth.keys(want), fine, answers.keys(q));
    }

    /**
     * The methods without a body that a framework writes from field names: a query derived from the
     * method's name, and any method of a MapStruct mapper. Javac sees no use there.
     */
    private Set<String> readByFrameworks(VariableElement f) {
        String property = f.getSimpleName().toString().toLowerCase(Locale.ROOT);
        return truth.decls().keySet().stream()
                .filter(e -> e instanceof ExecutableElement)
                .filter(e -> e.getModifiers().contains(Modifier.ABSTRACT))
                .filter(e ->
                        marked(Truth.owner(e), "Mapper")
                                || Truth.owner(e).getSimpleName().toString().endsWith("Repository")
                                        && e.getSimpleName()
                                                .toString()
                                                .toLowerCase(Locale.ROOT)
                                                .contains(property))
                .map(e -> truth.around(truth.decl(e)))
                .collect(Collectors.toSet());
    }

    private static boolean marked(Element e, String annotation) {
        return e.getAnnotationMirrors().stream()
                .anyMatch(a ->
                        a.getAnnotationType()
                                .asElement()
                                .getSimpleName()
                                .contentEquals(annotation));
    }

    private Score group(boolean record, boolean fixed) {
        if (record) {
            return component;
        }
        return fixed ? constant : field;
    }

    /** Uses through an accessor count; a method that only shares the name is allowed. */
    private void accessors(
            VariableElement f, boolean record, Set<Truth.Use> want, Set<Truth.Use> allowed) {
        for (ExecutableElement m : ElementFilter.methodsIn(Truth.owner(f).getEnclosedElements())) {
            boolean same = m.getSimpleName().equals(f.getSimpleName());
            boolean counts = record ? same : truth.accessorOf(m, f);
            if (counts || same) {
                (counts ? want : allowed).addAll(truth.usesOf(m));
                allowed.addAll(truth.usesOf(truth.related(m)));
            }
        }
    }

    /** The setter of a Lombok builder: documented as a use of the field. */
    private Set<Truth.Use> builderSetters(VariableElement f) {
        Set<Truth.Use> out = new LinkedHashSet<>();
        Element owner = Truth.owner(f);
        String builder = owner.getSimpleName() + "Builder";
        ElementFilter.typesIn(owner.getEnclosedElements()).stream()
                .filter(t -> t.getSimpleName().contentEquals(builder))
                .flatMap(t -> ElementFilter.methodsIn(t.getEnclosedElements()).stream())
                .filter(m -> m.getSimpleName().equals(f.getSimpleName()))
                .filter(m -> m.getParameters().size() == 1)
                .forEach(m -> out.addAll(truth.usesOf(m)));
        return out;
    }
}
