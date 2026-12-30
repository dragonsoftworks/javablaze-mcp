package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the names at the top level of one web file stand for: imports, exports and declared names,
 * and for a file read with its values also constants, constants made by a call, and functions.
 */
record FileFacts(
        Map<String, Imp> imports,
        Map<String, Exp> exports,
        List<String> stars,
        Set<String> decls,
        Map<String, WebNode> consts,
        Map<String, WebNode> calls,
        Map<String, WebNode> functions) {

    /** The name of an import or export that is the whole file. */
    static final String NAMESPACE = "*";

    /** The name of a default export, and of one that has no name of its own. */
    static final String DEFAULT = "default";

    private static final String FOLDABLE =
            "(string) (template_string) (binary_expression) (identifier) (member_expression)"
                    + " (parenthesized_expression) (as_expression) (satisfies_expression)"
                    + " (non_null_expression) (object) (new_expression)"
                    + " (ternary_expression) (array) (regex)"
                    + " (call_expression function: [(member_expression) (identifier)])";

    /** An import of {@code name} from {@code spec}. */
    record Imp(String spec, String name) {}

    /** A re-export of {@code name} from {@code spec}, or a local export when spec is null. */
    record Exp(@Nullable String spec, String name) {}

    /** Imports, exports and top-level names: cheap, no bodies. */
    static FileFacts names(Syntax syntax, Path root, String file) {
        FileFacts facts = empty();
        rows(syntax, root, file, lightPatterns()).forEach(facts::addName);
        return facts;
    }

    /** The constants and function bodies of a file. */
    static FileFacts values(Syntax syntax, Path root, String file) {
        FileFacts facts = empty();
        rows(syntax, root, file, heavyPatterns()).forEach(facts::addValue);
        return facts;
    }

    private static FileFacts empty() {
        return new FileFacts(
                new HashMap<>(),
                new HashMap<>(),
                new ArrayList<>(),
                new HashSet<>(),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>());
    }

    private static List<Map<String, WebNode>> rows(
            Syntax syntax, Path root, String file, String pattern) {
        Syntax.Lang lang = Syntax.langOf(file);
        String text = lang == null || lang == Syntax.Lang.HTML ? null : RepoFiles.read(root, file);
        return text == null ? List.of() : syntax.query(file, text, pattern);
    }

    private void addName(Map<String, WebNode> row) {
        if (row.containsKey("i")) {
            readImport(row.get("i"));
        } else if (row.containsKey("e")) {
            readExport(row.get("e"));
        } else if (row.containsKey("xn")) {
            String name = row.get("xn").text();
            exports.put(name, new Exp(null, name));
            decls.add(name);
        } else if (row.containsKey("xd")) {
            WebNode name = row.get("xd");
            exports.put(DEFAULT, new Exp(null, name.text()));
            if (row.containsKey("xf")) {
                decls.add(name.text());
            }
        } else if (row.containsKey("o")) {
            exports.put(DEFAULT, new Exp(null, DEFAULT));
            decls.add(DEFAULT);
        } else if (row.containsKey("pp") || row.containsKey("epp")) {
            readPattern(row);
        } else if (row.containsKey("n")) {
            decls.add(row.get("n").text());
        }
    }

    private void readPattern(Map<String, WebNode> row) {
        boolean exported = row.containsKey("epp");
        for (String name : patternNames(row.get(exported ? "epp" : "pp"))) {
            if (exported) {
                exports.put(name, new Exp(null, name));
            }
            decls.add(name);
        }
    }

    private void addValue(Map<String, WebNode> row) {
        if (row.containsKey("kn")) {
            calls.put(row.get("kn").text(), row.get("kv"));
        } else if (row.containsKey("dn")) {
            functions.put(row.get("dn").text(), row.get("db"));
        } else if (row.containsKey("pn")) {
            WebNode value = row.get("cv");
            if (stored(value)) {
                consts.putAll(bound(row.get("pn"), value));
            }
        } else if (row.containsKey("cn")) {
            WebNode value = row.get("cv");
            if (stored(value)) {
                consts.put(row.get("cn").text(), value);
            }
        }
    }

    /** How many nodes a call that is kept as a value may have. */
    private static final int CALL_NODES = 200;

    /**
     * Whether a value is one this file keeps: any foldable one, and a call that may give a value,
     * which is an {@code Object.freeze} or a small one that is handed no function.
     */
    private static boolean stored(WebNode value) {
        return !"call_expression".equals(value.kind())
                || frozen(value)
                || left(value, CALL_NODES) >= 0;
    }

    /** What is left of a budget of nodes after this tree: below zero when it holds a function. */
    private static int left(WebNode node, int budget) {
        if (FileInfo.isFunction(node)) {
            return -1;
        }
        int rest = budget - 1;
        for (int i = 0; rest >= 0 && i < node.children().size(); i++) {
            rest = left(node.children().get(i), rest);
        }
        return rest;
    }

    private static boolean frozen(WebNode value) {
        WebNode function = value.child("function");
        if (function == null) {
            return false;
        }
        WebNode object = function.child("object");
        WebNode property = function.child("property");
        return object != null
                && "identifier".equals(object.kind())
                && "Object".equals(object.text())
                && property != null
                && "freeze".equals(property.text());
    }

    static String lightPatterns() {
        return "(program (import_statement) @i)"
                // what is exported without a declaration or a value (those carry bodies)
                + " (program (export_statement !declaration !value) @e) (program (export_statement"
                + " declaration: (lexical_declaration (variable_declarator name: (identifier)"
                + " @xn)))) (program (export_statement declaration: [(function_declaration name:"
                + " (_) @xn) (class_declaration name: (_) @xn) (abstract_class_declaration name:"
                + " (_) @xn)])) (program (lexical_declaration (variable_declarator name:"
                + " (identifier) @n))) (program (lexical_declaration (variable_declarator"
                + " name: [(object_pattern) (array_pattern)] @pp))) (program (export_statement"
                + " declaration: (lexical_declaration (variable_declarator name:"
                + " [(object_pattern) (array_pattern)] @epp)))) (program [(function_declaration"
                + " name: (_) @n) (class_declaration name: (_) @n) (abstract_class_declaration"
                + " name: (_) @n)])"
                + " (program (enum_declaration name: (_) @n)) (program (export_statement"
                + " declaration: (enum_declaration name: (_) @xn)))"
                // the default export by the name it declares or names; of other values only an
                // axios
                // instance is kept
                + " (program (export_statement value: (identifier) @xd)) (program"
                + " (export_statement \"default\" declaration: [(function_declaration name: (_)"
                + " @xd) (generator_function_declaration name: (_) @xd) (class_declaration name:"
                + " (_) @xd) (abstract_class_declaration name: (_) @xd)] @xf)) "
                + HttpRules.defaultInstance();
    }

    /** The values and bodies of a file, read only for a file whose values are asked. */
    private static String heavyPatterns() {
        return "(program (lexical_declaration kind: \"const\" (variable_declarator"
                + " name: (identifier) @cn value: ["
                + FOLDABLE
                + "] @cv)))"
                + " (program (export_statement declaration: (lexical_declaration kind: \"const\""
                + " (variable_declarator name: (identifier) @cn value: ["
                + FOLDABLE
                + "] @cv))))"
                + " (program (lexical_declaration kind: \"const\" (variable_declarator name:"
                + " [(object_pattern) (array_pattern)] @pn value: ["
                + FOLDABLE
                + "] @cv)))"
                + " (program (export_statement declaration: (lexical_declaration kind: \"const\""
                + " (variable_declarator name: [(object_pattern) (array_pattern)] @pn value: ["
                + FOLDABLE
                + "] @cv))))"
                + " (program (enum_declaration name: (_) @cn) @cv) (program (export_statement"
                + " declaration: (enum_declaration name: (_) @cn) @cv))"
                // a constant made by calling a function by name, and the functions with a body
                + " (program (lexical_declaration kind: \"const\" (variable_declarator"
                + " name: (identifier) @kn value: (call_expression function: (identifier))"
                + " @kv)))"
                + " (program (function_declaration name: (identifier) @dn body: (statement_block)"
                + " @db))"
                + " (program (export_statement declaration: (function_declaration"
                + " name: (identifier) @dn body: (statement_block) @db)))";
    }

    /** The names a destructuring pattern binds, in source order. */
    private static List<String> patternNames(WebNode pattern) {
        List<String> out = new ArrayList<>();
        addPatternNames(pattern, out);
        return out;
    }

    private static void addPatternNames(WebNode pattern, List<String> out) {
        switch (pattern.kind()) {
            case "identifier", "shorthand_property_identifier_pattern" -> {
                if (pattern.text() != null) {
                    out.add(pattern.text());
                }
            }
            case "pair_pattern" -> {
                WebNode value = pattern.child("value");
                if (value != null) {
                    addPatternNames(value, out);
                }
            }
            case "object_assignment_pattern", "assignment_pattern" -> {
                WebNode left = pattern.child("left");
                if (left != null) {
                    addPatternNames(left, out);
                }
            }
            case "object_pattern", "array_pattern" ->
                    FileInfo.named(pattern).forEach(c -> addPatternNames(c, out));
            default -> {}
        }
    }

    /** Each name a destructuring pattern binds, and the expression it takes from {@code value}. */
    private static Map<String, WebNode> bound(WebNode pattern, WebNode value) {
        Map<String, WebNode> out = new HashMap<>();
        bindPattern(pattern, value, out);
        return out;
    }

    private static void bindPattern(WebNode pattern, WebNode value, Map<String, WebNode> out) {
        switch (pattern.kind()) {
            case "identifier", "shorthand_property_identifier_pattern" -> {
                if (pattern.text() != null) {
                    out.put(pattern.text(), value);
                }
            }
            case "pair_pattern" -> bindPair(pattern, value, out);
            case "object_assignment_pattern", "assignment_pattern" ->
                    bindDefault(pattern, value, out);
            case "object_pattern" -> bindObject(pattern, value, out);
            default -> {}
        }
    }

    private static void bindPair(WebNode pattern, WebNode value, Map<String, WebNode> out) {
        WebNode key = pattern.child("key");
        WebNode target = pattern.child("value");
        String name = key == null ? null : Requests.keyOf(key);
        if (name != null && target != null) {
            bindPattern(target, access(value, name), out);
        }
    }

    private static void bindDefault(WebNode pattern, WebNode value, Map<String, WebNode> out) {
        WebNode left = pattern.child("left");
        if (left == null) {
            return;
        }
        WebNode right = pattern.child("right");
        if ("assignment_pattern".equals(pattern.kind())) {
            bindPattern(left, right == null ? value : Defaults.of(value, right), out);
        } else if (left.text() != null
                && ("shorthand_property_identifier_pattern".equals(left.kind())
                        || "identifier".equals(left.kind()))) {
            WebNode read = access(value, left.text());
            bindPattern(left, right == null ? read : Defaults.of(read, right), out);
        }
    }

    private static void bindObject(WebNode pattern, WebNode value, Map<String, WebNode> out) {
        for (WebNode c : FileInfo.named(pattern)) {
            if ("shorthand_property_identifier_pattern".equals(c.kind()) && c.text() != null) {
                bindPattern(c, access(value, c.text()), out);
            } else if (!"rest_pattern".equals(c.kind())) {
                bindPattern(c, value, out);
            }
        }
    }

    /** A member expression reading {@code property} from {@code object}. */
    private static WebNode access(WebNode object, String property) {
        WebNode holder =
                new WebNode(
                        object.kind(),
                        "object",
                        object.named(),
                        object.error(),
                        object.start(),
                        object.end(),
                        object.line(),
                        object.text(),
                        object.children());
        WebNode key =
                new WebNode(
                        "property_identifier",
                        "property",
                        true,
                        false,
                        object.start(),
                        object.end(),
                        object.line(),
                        property,
                        List.of());
        return new WebNode(
                "member_expression",
                "",
                true,
                false,
                object.start(),
                object.end(),
                object.line(),
                null,
                List.of(holder, key));
    }

    private static @Nullable String source(WebNode statement) {
        WebNode source = statement.child("source");
        return source == null ? null : Fold.fold(source, Fold.Scope.NONE);
    }

    private void readImport(WebNode statement) {
        String spec = source(statement);
        if (spec == null) {
            return;
        }
        for (WebNode clause : statement.children()) {
            if ("import_clause".equals(clause.kind())) {
                clause.children().forEach(part -> importPart(part, spec));
            }
        }
    }

    private void importPart(WebNode part, String spec) {
        switch (part.kind()) {
            case "identifier" -> imports.put(part.text(), new Imp(spec, DEFAULT));
            case "namespace_import" -> {
                for (WebNode id : part.children()) {
                    if ("identifier".equals(id.kind())) {
                        imports.put(id.text(), new Imp(spec, NAMESPACE));
                    }
                }
            }
            case "named_imports" -> part.children().forEach(s -> importSpecifier(s, spec));
            default -> {}
        }
    }

    private void importSpecifier(WebNode s, String spec) {
        WebNode name = s.child("name");
        WebNode alias = s.child("alias");
        if ("import_specifier".equals(s.kind())
                && name != null
                && "identifier".equals(name.kind())) {
            imports.put(alias == null ? name.text() : alias.text(), new Imp(spec, name.text()));
        }
    }

    private void readExport(WebNode statement) {
        String spec = source(statement);
        for (WebNode part : statement.children()) {
            if ("*".equals(part.kind()) && spec != null) {
                stars.add(spec);
            } else if ("namespace_export".equals(part.kind()) && spec != null) {
                for (WebNode id : part.children()) {
                    if ("identifier".equals(id.kind())) {
                        exports.put(id.text(), new Exp(spec, NAMESPACE));
                    }
                }
            } else if ("export_clause".equals(part.kind())) {
                part.children().forEach(s -> exportSpecifier(s, spec));
            }
        }
    }

    private void exportSpecifier(WebNode s, @Nullable String spec) {
        WebNode name = s.child("name");
        WebNode alias = s.child("alias");
        if ("export_specifier".equals(s.kind()) && name != null && name.text() != null) {
            exports.put(alias == null ? name.text() : alias.text(), new Exp(spec, name.text()));
        }
    }
}
