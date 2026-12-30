package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.LibrarySignatures;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reads the written signatures of a library type into the model that the JDK's own have. */
final class SignatureReader {

    private SignatureReader() {}

    // regex: matches a line of our own signature table, not Java code.
    private static final Pattern METHOD =
            Pattern.compile("(static |abstract )?(<[^>]+> )?(\\S+) (<init>|\\w+)\\((.*)\\)");

    // regex: matches a type name in our own signature table, not Java code.
    private static final Pattern NAME = Pattern.compile("[A-Za-z][\\w.]*");

    /** The type a first line declares: {@code full.Name<T> : Up<T>, Other<T>}. */
    static void type(String fullName, FType into) {
        String[] line = LibrarySignatures.of(fullName).get(0).split(" : ");
        into.fqn = fullName;
        into.simple = Names.simple(fullName);
        WrittenTypes.arguments(line[0].replace(" ", "")).forEach(v -> into.typeParams.put(v, null));
        for (String up : line.length < 2 ? List.<String>of() : types(line[1])) {
            into.supers.add(Names.simple(WrittenTypes.head(up)));
            into.superPaths.add(WrittenTypes.head(up));
            into.superArgs.add(WrittenTypes.arguments(up));
        }
    }

    static Map<String, List<FMethod>> methods(FType owner) {
        return LibrarySignatures.of(owner.fqn).stream()
                .skip(1)
                .map(line -> method(line, owner))
                .collect(Collectors.groupingBy(m -> m.name));
    }

    private static FMethod method(String line, FType owner) {
        Matcher parts = METHOD.matcher(line.replace(", ", ","));
        if (!parts.matches()) {
            throw new IllegalStateException("Not a signature: " + line);
        }
        FMethod m = new FMethod();
        m.owner = owner;
        m.name = parts.group(4);
        m.isStatic = "static ".equals(parts.group(1));
        m.isAbstract = "abstract ".equals(parts.group(1));
        if (parts.group(2) != null) {
            WrittenTypes.arguments(parts.group(2)).forEach(v -> variable(v.split(" extends "), m));
        }
        String back = types(parts.group(3)).get(0);
        m.ret = "<init>".equals(m.name) ? null : WrittenTypes.head(back);
        m.retArgs = WrittenTypes.arguments(back);
        m.varargs = parts.group(5).endsWith("...");
        for (String param : types(parts.group(5).replace("...", ""))) {
            m.params.add(WrittenTypes.head(param));
            m.paramArgs.add(WrittenTypes.arguments(param));
        }
        m.ctx = new Ctx(owner.file, owner, m);
        return m;
    }

    /** A type variable of the method, with its bound where one is written. */
    private static void variable(String[] written, FMethod into) {
        into.typeParams.put(written[0], written.length < 2 ? null : types(written[1]));
    }

    /** The types between commas, in full names. */
    private static List<String> types(String written) {
        return written.isEmpty()
                ? List.of()
                : WrittenTypes.arguments(
                        "<"
                                + NAME.matcher(written.replace(", ", ","))
                                        .replaceAll(n -> LibrarySignatures.fullName(n.group()))
                                + ">");
    }
}
