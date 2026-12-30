package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.web.Decls;
import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.index.web.WebIndex;
import com.dragonsoftworks.javablaze.index.web.ts.Parses;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.web.WebDecl;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * What the web files say, each part read on the first ask for it. Nothing here comes from Java
 * code, so it stands as long as the web files and the settings do.
 */
final class WebFacts {
    private final Syntax syntax;
    private final Parses parses;
    private final Path root;
    private final List<String> files;
    private final List<String> tests;

    private WebIndex index;
    private List<WebDecl> decls;
    private Symbols symbols;

    WebFacts(Syntax syntax, Parses parses, Path root, List<String> files, List<String> tests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.parses = Objects.requireNonNull(parses);
        this.root = Objects.requireNonNull(root);
        this.files = List.copyOf(files);
        this.tests = List.copyOf(tests);
    }

    /** The query reader and its per-file results, kept by the next index of the same tree. */
    Syntax syntax() {
        return syntax;
    }

    /** The parsed files, kept by the next index of the same tree. */
    Parses parses() {
        return parses;
    }

    /** The web files listed, tests aside, relative to the root. */
    List<String> files() {
        return files;
    }

    /** The requests and screens. */
    synchronized WebIndex index() {
        if (index == null) {
            index = WebIndex.build(syntax, root, files);
        }
        return index;
    }

    /** The type declarations and schema consts. */
    synchronized List<WebDecl> decls() {
        if (decls == null) {
            decls = Decls.find(syntax, root, files);
        }
        return decls;
    }

    /** The names and what uses them; files are parsed as questions reach them. */
    synchronized Symbols symbols() {
        if (symbols == null) {
            symbols = new Symbols(syntax, parses, root, files, tests);
        }
        return symbols;
    }
}
