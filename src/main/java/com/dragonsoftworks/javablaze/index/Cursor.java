package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import org.eclipse.jdt.internal.compiler.util.Util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Where the walk of one file stands: the enclosing types and lexical contexts. */
final class Cursor {
    final FFile file;
    final char[] src;
    private final int[] lineEnds;
    final Map<String, String> consts = new HashMap<>();
    final Map<FType, Map<String, ArgExpr>> constDefs = new HashMap<>();
    final Map<FMethod, Map<String, ArgExpr>> localDefs = new HashMap<>();
    final List<WrittenUses.Written> written = new ArrayList<>();
    final Map<FMethod, ArgExpr> returnDefs = new HashMap<>();
    final List<FType> types = new ArrayList<>();
    final List<Ctx> contexts = new ArrayList<>();

    Cursor(FFile file, int[] lineEnds, char[] src) {
        this.file = Objects.requireNonNull(file);
        this.lineEnds = Objects.requireNonNull(lineEnds);
        this.src = Objects.requireNonNull(src);
    }

    int line(int pos) {
        return Util.getLineNumber(pos, lineEnds, 0, lineEnds.length - 1);
    }

    Ctx ctx() {
        return contexts.get(contexts.size() - 1);
    }

    /** Whether the walk is inside a type: outside, there is no context to record in. */
    boolean inside() {
        return !contexts.isEmpty();
    }

    void exitType() {
        types.remove(types.size() - 1);
        exitContext();
    }

    void exitContext() {
        contexts.remove(contexts.size() - 1);
    }
}
