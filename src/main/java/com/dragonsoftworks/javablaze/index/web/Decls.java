package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebDecl;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Schemas;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Top-level TypeScript {@code type} and {@code interface} declarations and schema consts ({@code
 * const X = z.object(...)}). Names only: no type is resolved.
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

    private static final String ALIAS =
            "(type_alias_declaration name: (type_identifier) @n value: (generic_type name: (_) @g"
                    + " type_arguments: (type_arguments (type_query (identifier) @q))))";

    /** {@code type X = z.infer<typeof S>}, at the top of the file: the alias and its schema. */
    private static final String ALIASES =
            "(program " + ALIAS + ") (program (export_statement declaration: " + ALIAS + "))";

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
        String text = RepoFiles.read(root, file);
        Syntax.Lang lang = Syntax.langOf(file);
        if (text == null || lang == null || lang == Syntax.Lang.HTML || !mayDeclare(text)) {
            return List.of();
        }
        List<WebDecl> out = new ArrayList<>();
        Set<String> builders = null;
        Set<String> bare = null;
        Map<String, String> aliases = aliases(syntax, file, text);
        for (Map<String, WebNode> row : syntax.query(file, text, DECLS)) {
            WebNode fn = row.get("fn");
            if (fn != null && builders == null) {
                builders = builders(syntax, file, text);
                bare = bareBuilders(syntax, file, text);
            }
            // a call of a name itself must be a builder; a chain only starts from the library
            Set<String> from = fn != null && "identifier".equals(fn.kind()) ? bare : builders;
            if (fn == null || from.contains(root(fn))) {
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

    /** The local names of the builder functions this file imports by name. */
    private static Set<String> bareBuilders(Syntax syntax, String file, String text) {
        Set<String> names = new HashSet<>();
        for (Map<String, WebNode> row : syntax.query(file, text, IMPORTS)) {
            if (Schemas.LIBRARIES.contains(row.get("src").text().split("/")[0])) {
                named(row.get("c"), names);
            }
        }
        return names;
    }

    private static void named(WebNode n, Set<String> out) {
        if ("import_specifier".equals(n.kind())) {
            WebNode name = n.child("name");
            if (name != null && Schemas.BUILDERS.contains(name.text())) {
                locals(n, out);
            }
        } else {
            n.children().forEach(c -> named(c, out));
        }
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

    /**
     * The identifier a call chain starts from ({@code z} in {@code z.object({}).strict}), or "".
     */
    private static String root(WebNode n) {
        WebNode at = n;
        while (at != null) {
            if ("identifier".equals(at.kind())) {
                return at.text();
            }
            at = "member_expression".equals(at.kind()) ? at.child("object") : at.child("function");
        }
        return "";
    }
}
