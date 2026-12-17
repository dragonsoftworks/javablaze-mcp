package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** {@code node}: a method or type with its callers count, uses and config binding. */
record Node(Lookup lookup) {

    String of(String target) {
        List<FMethod> methods = lookup.findMethods(target);
        List<FType> types = methods.isEmpty() ? lookup.findTypes(target) : List.of();
        if (methods.isEmpty() && types.isEmpty()) {
            return lookup.configKey(target, "node");
        }
        StringBuilder out = new StringBuilder("Read as: node " + target);
        out.append(methods.isEmpty() ? " (type)\n" : " (method)\n");
        methods.forEach(m -> out.append(safe(() -> methodBlock(m))));
        types.forEach(t -> out.append(safe(() -> typeBlock(t))));
        return out.toString();
    }

    /** A block whose reading throws is left out; the other blocks still print. */
    private static String safe(Supplier<String> block) {
        try {
            return block.get();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private String methodBlock(FMethod m) {
        String config =
                lookup.configBlock(m)
                        .lines()
                        .map(l -> "    " + l + "\n")
                        .collect(Collectors.joining());
        return Lookup.at(
                        m.owner.file.path,
                        m.line,
                        "method "
                                + m.display()
                                + (m.ret == null ? "" : " returns " + m.ret)
                                + Lookup.annotations(m.annotations))
                + "\n    callers: "
                + callerCount(m)
                + " (by name)\n"
                + config;
    }

    private int callerCount(FMethod m) {
        return lookup.directCallers(List.of(m)).size();
    }

    private String typeBlock(FType t) {
        StringBuilder b =
                new StringBuilder(
                        Lookup.at(
                                t.file.path,
                                t.line,
                                (t.isInterface ? "interface " : "type ")
                                        + t.fqn
                                        + Lookup.annotations(t.annotations)));
        b.append('\n');
        if (!t.supers.isEmpty()) {
            b.append("    supertypes: ").append(String.join(", ", t.supers)).append('\n');
        }
        b.append("    uses: ")
                .append(lookup.typeUses(List.of(t), t.simple).size())
                .append(" (by name)\n");
        b.append("    members: ").append(t.methods.size()).append('\n');
        for (FMethod m : t.methods) {
            b.append("    ")
                    .append(
                            Lookup.at(
                                    t.file.path,
                                    m.line,
                                    "method " + m.display() + " callers " + callerCount(m)))
                    .append('\n');
        }
        return b.toString();
    }
}
