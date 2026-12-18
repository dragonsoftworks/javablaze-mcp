package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebDecl;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.model.web.WebUse;
import com.dragonsoftworks.javablaze.rules.web.Schemas;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Top-level TypeScript {@code type} and {@code interface} declarations and schema consts
 * ({@code const X = z.object(...)}), and the web files that use a declared name. Names only: no
 * type is resolved.
 */
public final class Decls {

    private static final String DECLS =
            "(program (interface_declaration name: (type_identifier) @n))"
                    + " (program (type_alias_declaration name: (type_identifier) @n))"
                    + " (program (export_statement declaration: (interface_declaration"
                    + " name: (type_identifier) @n)))"
                    + " (program (export_statement declaration: (type_alias_declaration"
                    + " name: (type_identifier) @n)))"
                    + " (program (lexical_declaration (variable_declarator name: (identifier) @n"
                    + " value: (call_expression function: (_) @fn))))"
                    + " (program (export_statement declaration: (lexical_declaration"
                    + " (variable_declarator name: (identifier) @n"
                    + " value: (call_expression function: (_) @fn)))))";

    /** {@code type X = z.infer<typeof S>}: the alias and the schema it names. */
    private static final String ALIASES =
            "(type_alias_declaration name: (type_identifier) @n value: (generic_type name: (_) @g"
                    + " type_arguments: (type_arguments (type_query (identifier) @q))))";

    private static final String IMPORTS =
            "(import_statement (import_clause) @c source: (string (string_fragment) @src))";

    private Decls() {}

    /** The declarations of {@code files}, sorted by file, line and name. */
    public static List<WebDecl> find(Syntax syntax, Path root, List<String> files) {
        return files.parallelStream()
                .flatMap(f -> of(syntax, root, f).stream())
                .distinct()
                .sorted(
                        Comparator.comparing(WebDecl::file)
                                .thenComparingInt(WebDecl::line)
                                .thenComparing(WebDecl::name))
                .toList();
    }

    private static List<WebDecl> of(Syntax syntax, Path root, String file) {
        String text = read(root, file);
        Syntax.Lang lang = Syntax.langOf(file);
        if (text == null || lang == null || lang == Syntax.Lang.HTML || !mayDeclare(text)) {
            return List.of();
        }
        List<WebDecl> out = new ArrayList<>();
        Set<String> builders = null;
        Map<String, String> aliases = aliases(syntax, file, text);
        for (Map<String, WebNode> row : syntax.query(file, text, DECLS)) {
            WebNode fn = row.get("fn");
            if (fn != null && builders == null) {
                builders = builders(syntax, file, text);
            }
            if (fn == null || builders.contains(root(fn))) {
                String name = row.get("n").text();
                out.add(new WebDecl(name, file, row.get("n").line(), aliases.get(name)));
            }
        }
        return out;
    }

    /** The schema each {@code type X = z.infer<typeof S>} alias of a file names, by alias. */
    private static Map<String, String> aliases(Syntax syntax, String file, String text) {
        Map<String, String> out = new HashMap<>();
        if (!text.contains("typeof ")) {
            return out;
        }
        Set<String> builders = builders(syntax, file, text);
        for (Map<String, WebNode> row : syntax.query(file, text, ALIASES)) {
            if (inferred(row.get("g"), builders)) {
                out.putIfAbsent(row.get("n").text(), row.get("q").text());
            }
        }
        return out;
    }

    /** {@code z.infer} or an imported {@code Infer}: a schema library's type helper. */
    private static boolean inferred(WebNode head, Set<String> builders) {
        WebNode module = head.child("module");
        WebNode name = module == null ? head : head.child("name");
        String first = module == null ? head.text() : module.text();
        return name != null
                && first != null
                && builders.contains(first)
                && Schemas.INFERS.contains(name.text());
    }

    /** Cheap prefilter: parse only a file that can hold a declaration. */
    private static boolean mayDeclare(String text) {
        if (text.contains("interface ") || text.contains("type ")) {
            return true;
        }
        return Schemas.LIBRARIES.stream().anyMatch(text::contains);
    }

    /** The local names this file imports from a schema library. */
    private static Set<String> builders(Syntax syntax, String file, String text) {
        Set<String> names = new HashSet<>();
        for (Map<String, WebNode> row : syntax.query(file, text, IMPORTS)) {
            String lib = row.get("src").text();
            if (Schemas.LIBRARIES.contains(lib.split("/")[0])) {
                locals(row.get("c"), names);
            }
        }
        return names;
    }

    /** Identifiers an import clause binds: the alias of a specifier when it has one. */
    private static void locals(WebNode n, Set<String> out) {
        if ("import_specifier".equals(n.kind())) {
            WebNode alias = n.child("alias");
            WebNode name = alias == null ? n.child("name") : alias;
            if (name != null && name.text() != null) {
                out.add(name.text());
            }
        } else if ("identifier".equals(n.kind())) {
            out.add(n.text());
        } else {
            n.children().forEach(c -> locals(c, out));
        }
    }

    /** The identifier a call chain starts from ({@code z} in {@code z.object({}).strict}), or "". */
    private static String root(WebNode n) {
        WebNode at = n;
        boolean member = false;
        while (at != null) {
            if ("identifier".equals(at.kind())) {
                return member ? at.text() : "";
            }
            member |= "member_expression".equals(at.kind());
            at = "member_expression".equals(at.kind()) ? at.child("object") : at.child("function");
        }
        return "";
    }

    /** The uses of a declared name in other files that import it, and in its own file. */
    public static List<WebUse> uses(Syntax syntax, Path root, List<String> files, WebDecl decl) {
        if (!decl.name().matches("[A-Za-z0-9_$]+")) {
            return List.of();
        }
        String pattern =
                "((identifier) @id (#eq? @id \"" + decl.name() + "\"))"
                        + " ((type_identifier) @id (#eq? @id \"" + decl.name() + "\"))"
                        + " (import_specifier name: (identifier) @imp (#eq? @imp \""
                        + decl.name()
                        + "\"))";
        return files.parallelStream()
                .flatMap(f -> usesIn(syntax, root, f, decl, pattern).stream())
                .sorted(
                        Comparator.comparing(WebUse::file)
                                .thenComparingInt(WebUse::line)
                                .thenComparing(WebUse::who))
                .toList();
    }

    private static List<WebUse> usesIn(
            Syntax syntax, Path root, String file, WebDecl decl, String pattern) {
        String text = read(root, file);
        Syntax.Lang lang = Syntax.langOf(file);
        if (text == null || lang == null || lang == Syntax.Lang.HTML || !text.contains(decl.name())) {
            return List.of();
        }
        boolean own = file.equals(decl.file());
        boolean imported = own;
        List<WebNode> ids = new ArrayList<>();
        List<Integer> imports = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, pattern)) {
            if (row.containsKey("imp")) {
                imported = true;
                imports.add(row.get("imp").start());
            } else if (!(own && row.get("id").line() == decl.line())) {
                ids.add(row.get("id"));
            }
        }
        if (!imported) {
            return List.of();
        }
        FileInfo info = FileInfo.read(syntax, file, text).info();
        List<WebUse> out = new ArrayList<>();
        for (WebNode id : ids) {
            if (!imports.contains(id.start())) {
                out.add(new WebUse(file, id.line(), info.functionAt(id.start())));
            }
        }
        return out;
    }

    private static @Nullable String read(Path root, String file) {
        try {
            return Files.readString(root.resolve(file));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
