package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * What libraries declare, written as TypeScript in one resource per library. A new library is a new
 * resource and a new row here.
 */
final class Declarations {

    /** Stands before the name of a resource in the path of its source; no checkout has it. */
    private static final String PATH = "library:/";

    /** What JavaScript declares for every file. */
    static final String GLOBALS = PATH + "js.d.ts";

    private static final String ANGULAR = PATH + "angular.d.ts";
    private static final String MATERIAL = PATH + "angular-material.d.ts";
    private static final String NGRX = PATH + "ngrx.d.ts";
    private static final String QUERY = PATH + "tanstack-query.d.ts";
    private static final String RXJS = PATH + "rxjs.d.ts";

    private static final Map<String, String> PIPES =
            Map.of(
                    PipeCalls.PIPE + "async", "AsyncPipe",
                    PipeCalls.PIPE + "keyvalue", "KeyValuePipe",
                    PipeCalls.PIPE + "slice", "SlicePipe");

    /** The resource by the module a file imports; "" is what needs no import. */
    private static final Map<String, String> MODULES =
            Map.ofEntries(
                    Map.entry("", GLOBALS),
                    Map.entry("@angular/cdk/collections", MATERIAL),
                    Map.entry("@angular/cdk/table", MATERIAL),
                    Map.entry("@angular/common", ANGULAR),
                    Map.entry("@angular/common/http", ANGULAR),
                    Map.entry("@angular/core", ANGULAR),
                    Map.entry("@angular/core/rxjs-interop", ANGULAR),
                    Map.entry("@angular/forms", PATH + "angular-forms.d.ts"),
                    Map.entry("@angular/material/dialog", MATERIAL),
                    Map.entry("@angular/material/table", MATERIAL),
                    Map.entry("@angular/router", PATH + "angular-router.d.ts"),
                    Map.entry("@ngrx/component-store", NGRX),
                    Map.entry("@ngrx/effects", NGRX),
                    Map.entry("@ngrx/entity", NGRX),
                    Map.entry("@ngrx/operators", NGRX),
                    Map.entry("@ngrx/signals", NGRX),
                    Map.entry("@ngrx/signals/entities", NGRX),
                    Map.entry("@ngrx/signals/rxjs-interop", NGRX),
                    Map.entry("@ngrx/store", NGRX),
                    Map.entry("@tanstack/react-query", QUERY),
                    Map.entry("axios", PATH + "axios.d.ts"),
                    Map.entry("react", PATH + "react.d.ts"),
                    Map.entry("rxjs", RXJS),
                    Map.entry("rxjs/operators", RXJS));

    /** The types known by name whose members an interface of their name and this ending holds. */
    private static final String MEMBERS = "Members";

    private static final Map<String, String> DESCRIBED =
            Map.of(
                    "Array", "",
                    "Map", "",
                    "Set", "",
                    "Promise", "",
                    "Signal", "@angular/core",
                    "QueryList", "@angular/core",
                    "ElementRef", "@angular/core",
                    "ComponentRef", "@angular/core",
                    "ComponentFixture", "@angular/core");

    /** The interface that holds the members of a type known by name, or null. */
    static @Nullable Symbol members(String type) {
        String module = DESCRIBED.get(type);
        return module == null ? null : new Symbol(module, type + MEMBERS, true);
    }

    /** The class of the pipes every template may use, by the name it has in the written text. */
    static @Nullable Symbol pipe(String name) {
        String type = PIPES.get(name);
        return type == null ? null : new Symbol("@angular/common", type, true);
    }

    /** The function that gives the context of a row template from the source of its table. */
    static final Symbol ROW_CONTEXT = new Symbol("@angular/material/table", "rowContext", true);

    private Declarations() {}

    /** The path of the source that declares a module, or null when none does. */
    static @Nullable String of(String module) {
        return MODULES.get(module);
    }

    /** Whether a name comes from RxJS. */
    static boolean rxjs(@Nullable Symbol s) {
        return s != null && s.library() && RXJS.equals(of(s.file()));
    }

    /** Whether a path names a library's declarations rather than a file of the project. */
    static boolean holds(String path) {
        return path.startsWith(PATH);
    }

    static String text(String path) {
        String name = path.substring(PATH.length());
        try (InputStream in = Declarations.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("no resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
