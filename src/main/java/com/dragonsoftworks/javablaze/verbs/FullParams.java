package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Matches parameter types written with their package against the types a method is written with.
 */
record FullParams(SourceIndex index) {

    /**
     * Whether a signature without spaces or type arguments, some types in full, is the method's.
     */
    boolean are(FMethod m, String sig) {
        String[] asked = sig.isEmpty() ? new String[0] : FMethod.signatureParam(sig).split(",");
        if (asked.length != m.params.size()) {
            return false;
        }
        for (int i = 0; i < asked.length; i++) {
            if (!is(m, i, asked[i])) {
                return false;
            }
        }
        return true;
    }

    private boolean is(FMethod m, int i, String asked) {
        String param = FMethod.signatureParam(m.params.get(i));
        if (asked.equals(param)) {
            return true;
        }
        String name = bare(asked);
        String dimensions = asked.substring(name.length());
        if (name.indexOf('.') < 0 || !dimensions.equals(param.substring(bare(param).length()))) {
            return false;
        }
        String path = bare(m.paramPaths.size() > i ? m.paramPaths.get(i) : param);
        return !m.declaresTypeVar(path)
                && fullNames(m.owner, path).anyMatch(full -> ("." + full).endsWith("." + name));
    }

    /** The type without its array brackets or varargs dots. */
    private static String bare(String type) {
        int end = type.indexOf('[');
        String head = end < 0 ? type : type.substring(0, end);
        return head.endsWith("...") ? head.substring(0, head.length() - 3) : head;
    }

    /**
     * The full name of a type as the code of the owner writes it; for a type of a library that no
     * import names, every name it can have.
     */
    private Stream<String> fullNames(FType owner, String path) {
        int dot = path.indexOf('.');
        // a package starts with a small letter
        if (dot > 0 && Character.isLowerCase(path.charAt(0))) {
            return Stream.of(path);
        }
        String first = dot < 0 ? path : path.substring(0, dot);
        String rest = path.substring(first.length());
        FFile file = owner.file;
        List<String> types = new ArrayList<>();
        index.types(first).forEach(t -> types.add(t.fqn));
        if (file.test) {
            index.testTypes(first).forEach(t -> types.add(t.fqn));
        }
        for (FType scope = owner; scope != null; scope = scope.outer) {
            String nested = scope.fqn + "." + first;
            if (types.contains(nested)) {
                return Stream.of(nested + rest);
            }
        }
        String imported = file.single.get(first);
        if (imported != null) {
            return Stream.of(imported + rest);
        }
        String neighbour = file.pkg.isEmpty() ? first : file.pkg + "." + first;
        if (types.contains(neighbour)) {
            return Stream.of(neighbour + rest);
        }
        return Stream.concat(Stream.of("java.lang"), file.demand.stream())
                .map(pkg -> pkg + "." + first + rest);
    }
}
