package audit;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;

/** Reads annotations. */
final class Marks {

    private Marks() {}

    /** The full name of an annotation's type. */
    static String type(AnnotationMirror a) {
        return a.getAnnotationType().asElement() instanceof TypeElement t
                ? t.getQualifiedName().toString()
                : "";
    }

    static String simple(AnnotationMirror a) {
        return a.getAnnotationType().asElement().getSimpleName().toString();
    }

    static boolean has(Element e, String simple) {
        return e.getAnnotationMirrors().stream().anyMatch(a -> simple.equals(simple(a)));
    }

    /** The written values by name, each as a list: of several, one or none. */
    static Map<String, List<String>> values(AnnotationMirror a) {
        Map<String, List<String>> out = new HashMap<>();
        a.getElementValues().forEach((k, v) -> out.put(k.getSimpleName().toString(), strings(v)));
        return out;
    }

    private static List<String> strings(AnnotationValue v) {
        if (!(v.getValue() instanceof List<?> many)) {
            return List.of(String.valueOf(v.getValue()));
        }
        return many.stream()
                .filter(AnnotationValue.class::isInstance)
                .map(AnnotationValue.class::cast)
                .map(one -> String.valueOf(one.getValue()))
                .toList();
    }
}
