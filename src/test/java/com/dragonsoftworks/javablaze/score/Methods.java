package com.dragonsoftworks.javablaze.score;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps a call-site line to the start line of its enclosing method, by the index's own declarations:
 * the innermost type holding the line, then its last method starting at or before the line. A line
 * before every method of its type keeps its own position.
 */
final class Methods {

    private final Map<String, List<FType>> typesByFile = new HashMap<>();

    Methods(SourceIndex index) {
        for (FFile f : index.files()) {
            typesByFile.put(f.path.replace('\\', '/'), f.types);
        }
    }

    /** {@code file:start} of the enclosing method, else the given {@code file:line}. */
    String key(String file, int line) {
        FType inner = null;
        for (FType t : typesByFile.getOrDefault(file, List.of())) {
            if (t.firstLine <= line
                    && line <= t.lastLine
                    && (inner == null || t.firstLine >= inner.firstLine)) {
                inner = t;
            }
        }
        int start = -1;
        if (inner != null) {
            for (FMethod m : inner.methods) {
                if (m.line <= line && m.line > start) {
                    start = m.line;
                }
            }
        }
        return file + ":" + (start < 0 ? line : start);
    }
}
