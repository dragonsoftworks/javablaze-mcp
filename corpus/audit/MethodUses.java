package audit;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;

/** {@code used_by} of methods, of one overload, and of constructors. */
final class MethodUses {

    private final Truth truth;
    private final Answers answers;
    private final Score plain = new Score("used_by method");
    private final Score overload = new Score("used_by overload");
    private final Score constructor = new Score("used_by constructor");
    private final Score recordConstructor = new Score("used_by record <init>");

    MethodUses(Truth truth, Answers answers) {
        this.truth = Objects.requireNonNull(truth);
        this.answers = Objects.requireNonNull(answers);
    }

    List<Score> score() {
        Map<String, List<ExecutableElement>> names =
                truth.byName(ExecutableElement.class, m -> true);
        names.forEach((name, all) -> {
            if (Answers.sampled(name, names.size(), 2500)) {
                byName(name, all);
                if (all.size() > 1) {
                    all.forEach(m -> overload(name, m, all));
                }
            }
        });
        // a constructor nobody wrote is asked by the type's name
        Map<String, List<TypeElement>> records =
                truth.byName(TypeElement.class, t -> t.getKind() == ElementKind.RECORD);
        records.forEach((name, all) -> {
            if (all.size() == 1 && Answers.sampled(name, records.size(), 1000)) {
                recordConstructor(name + "." + Truth.INIT, all.getFirst());
            }
        });
        return List.of(plain, overload, constructor, recordConstructor);
    }

    private void byName(String name, List<ExecutableElement> all) {
        Set<Truth.Use> allowed = new LinkedHashSet<>(truth.namesakes(name));
        boolean made = name.endsWith(Truth.INIT);
        for (ExecutableElement m : all) {
            List<? extends Element> beside = Truth.owner(m).getEnclosedElements();
            allowed.addAll(truth.usesOf(truth.related(m)));
            // a field of the same name is asked by the same words
            beside.stream()
                    .filter(f -> f.getKind().isField())
                    .filter(f -> f.getSimpleName().equals(m.getSimpleName()))
                    .forEach(f -> allowed.addAll(truth.usesOf(f)));
            if (made) {
                // the constructor a record's header writes
                allowed.addAll(truth.usesOf(ElementFilter.constructorsIn(beside)));
            }
        }
        String q = "used_by " + name;
        Set<String> want = truth.keys(truth.usesOf(all));
        (made ? constructor : plain).add(q, want, truth.keys(allowed), answers.keys(q));
    }

    private void overload(String name, ExecutableElement m, List<ExecutableElement> all) {
        String params = params(m);
        if (all.stream().filter(o -> params(o).equals(params)).count() > 1) {
            return;
        }
        Set<Truth.Use> allowed = truth.usesOf(truth.related(m));
        allowed.addAll(truth.namesakes(name));
        String q = "used_by " + name + "(" + params + ")";
        overload.add(q, truth.keys(truth.usesOf(m)), truth.keys(allowed), answers.keys(q));
    }

    private void recordConstructor(String name, TypeElement type) {
        Set<Truth.Use> want =
                truth.usesOf(ElementFilter.constructorsIn(type.getEnclosedElements()));
        String q = "used_by " + name;
        recordConstructor.add(
                q, truth.keys(want), truth.keys(truth.namesakes(name)), answers.keys(q));
    }

    private static String params(ExecutableElement m) {
        return m.getParameters().stream()
                .map(p -> simple(p.asType()))
                .collect(Collectors.joining(","));
    }

    private static String simple(TypeMirror t) {
        return switch (t) {
            case ArrayType a -> simple(a.getComponentType()) + "[]";
            case DeclaredType d -> d.asElement().getSimpleName().toString();
            default -> t.toString().replaceAll("@\\S+ ", "");
        };
    }
}
