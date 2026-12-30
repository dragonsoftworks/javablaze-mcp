package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A target as written, turned into the form the verbs read. */
record WrittenTarget(Source source, Lookup lookup) {

    // regex: a source file, # or a colon, then a member; a digit after the colon is a line
    private static final Pattern BEHIND_FILE =
            Pattern.compile(
                    "(.+?\\.(?:java|tsx?|jsx?|mjs|cjs|html))(::(?=new$)|#|:(?![\\d:]))(.+)");

    // regex: a name without a slash or a space, a colon, then a line or a range
    private static final Pattern LINES_OF_TYPE = Pattern.compile("([\\w$.]+)(:\\d+(?:-\\d+)?)");

    /** The target to answer, or the reply that says why there is none. */
    record Read(String target, String problem) {}

    /**
     * A path from the disk root or with {@code ./} in front reads as one from the project root; a
     * member behind its file reads as the member of the type of that file.
     */
    Read read(String written) {
        String target = fromRoot(written.strip());
        Matcher behind = BEHIND_FILE.matcher(target);
        if (!behind.matches()) {
            return new Read(linesOfType(target), null);
        }
        SourceFiles sourceFiles = new SourceFiles(source, lookup);
        String path = behind.group(1);
        List<String> files = sourceFiles.filesNamed(path);
        if (files.size() > 1) {
            return new Read(null, SourceFiles.several(path, files));
        }
        if (files.isEmpty()) {
            return new Read(target, null);
        }
        String separator = "::".equals(behind.group(2)) ? "::" : ".";
        String member = behind.group(3);
        String type =
                files.get(0).endsWith(".java")
                        ? javaType(sourceFiles, files.get(0))
                        : webType(sourceFiles, files.get(0));
        return new Read(type == null ? target : type + separator + member, null);
    }

    /** {@code Order:10-80} with the file of the type for its name, when one file declares it. */
    private String linesOfType(String target) {
        Matcher lines = LINES_OF_TYPE.matcher(target);
        if (!lines.matches()) {
            return target;
        }
        String name = lines.group(1);
        List<String> files =
                Stream.of(
                                lookup.findTypes(name).stream().map(t -> t.file.path),
                                lookup.findTestTypes(name).stream().map(t -> t.file.path),
                                lookup.webSymbols(name).stream().map(WebSymbol::file))
                        .flatMap(f -> f)
                        .distinct()
                        .toList();
        return files.size() == 1 ? files.get(0) + lines.group(2) : target;
    }

    /** The full name of the type named like the file, else of its first type. */
    private static String javaType(SourceFiles sourceFiles, String file) {
        String name = file.substring(file.lastIndexOf('/') + 1, file.length() - ".java".length());
        List<FType> types = sourceFiles.topTypes(file);
        return types.stream()
                .filter(t -> Names.simple(t.fqn).equals(name))
                .findFirst()
                .or(() -> types.stream().findFirst())
                .map(t -> t.fqn)
                .orElse(null);
    }

    /**
     * The one class or interface of a web file, or of a template's component; null when there is
     * none or another file declares the name too, which a name cannot tell apart.
     */
    private String webType(SourceFiles sourceFiles, String file) {
        List<WebSymbol> types =
                sourceFiles.topWeb(file).stream()
                        .filter(d -> "class".equals(d.kind()) || "type".equals(d.kind()))
                        .toList();
        if (types.size() != 1) {
            return null;
        }
        String name = types.get(0).name();
        return lookup.index.symbols().find(name).size() == 1 ? name : null;
    }

    private String fromRoot(String target) {
        String root = Path.of(lookup.index.root).toAbsolutePath().normalize() + "/";
        String path = target.startsWith(root) ? target.substring(root.length()) : target;
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        return path;
    }
}
