package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.jspecify.annotations.Nullable;
import org.treesitter.TSException;
import org.treesitter.TSLanguage;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSQuery;
import org.treesitter.TSQueryCapture;
import org.treesitter.TSQueryCursor;
import org.treesitter.TSQueryMatch;
import org.treesitter.TSTree;
import org.treesitter.TSTreeCursor;
import org.treesitter.TreeSitterHtml;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The one importer of tree-sitter. Natives load on the first web file; one parser per thread; the
 * native tree is queried natively, only captures become {@link WebNode}, and the tree is closed
 * before the call returns. A platform with no native turns the frontend off once, and Java facts
 * are unaffected.
 */
public final class Syntax {

    /** A grammar. */
    public enum Lang {
        TS,
        TSX,
        HTML
    }

    /** Loads a grammar; a test passes one that throws. */
    public interface Loader {
        TSLanguage load(Lang lang);
    }

    private static final Loader DEFAULT =
            lang ->
                    switch (lang) {
                        case TS -> new TreeSitterTypescript();
                        case TSX -> new TreeSitterTsx();
                        case HTML -> new TreeSitterHtml();
                    };

    /** A capture named with this prefix comes back as its range only, with no children. */
    public static final String SPAN = "span_";

    private record Key(Lang lang, String pattern) {}

    /** The last trees by use; the one that falls out is closed. */
    private static final class Trees extends LinkedHashMap<Key, TSTree> {
        private static final long serialVersionUID = 1L;

        Trees() {
            super(8, 0.75f, true);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, TSTree> eldest) {
            if (size() <= KEEP) {
                return false;
            }
            eldest.getValue().close();
            return true;
        }
    }

    private final Loader loader;
    private final Map<Lang, TSLanguage> languages = new ConcurrentHashMap<>();
    private final ThreadLocal<Map<Lang, TSParser>> parsers =
            ThreadLocal.withInitial(() -> new EnumMap<>(Lang.class));

    /**
     * The last few trees a thread parsed: queries over one text, near each other, parse it once.
     */
    private static final int KEEP = 3;

    private final ThreadLocal<Map<Key, TSTree>> last = ThreadLocal.withInitial(Trees::new);
    private final Map<Key, TSQuery> queries = new ConcurrentHashMap<>();
    private final AtomicReference<@Nullable String> off = new AtomicReference<>();

    /** The syntax reader over the bundled grammars. */
    public static Syntax standard() {
        return new Syntax(DEFAULT);
    }

    public Syntax(Loader loader) {
        this.loader = Objects.requireNonNull(loader);
    }

    /** The grammar of a file name, or null when it is not a web file. */
    public static @Nullable Lang langOf(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".tsx")) {
            return Lang.TSX;
        }
        if (p.endsWith(".ts")) {
            return Lang.TS;
        }
        // the tsx grammar also reads plain javascript, and the typed javascript (flow) that the
        // javascript grammar breaks on
        if (p.endsWith(".js") || p.endsWith(".jsx") || p.endsWith(".mjs") || p.endsWith(".cjs")) {
            return Lang.TSX;
        }
        return p.endsWith(".html") ? Lang.HTML : null;
    }

    /** The overview line once the frontend is off, else null. */
    public @Nullable String off() {
        return off.get();
    }

    /**
     * Runs a tree-sitter query over one file natively and converts only the captured nodes (each
     * with its subtree). One map per match, capture name to its first node; empty when the frontend
     * is off, the file is not web, or the query does not compile.
     */
    public List<Map<String, WebNode>> query(String path, String text, String pattern) {
        Lang lang = langOf(path);
        if (lang == null || off.get() != null) {
            return List.of();
        }
        try {
            TSParser parser = parser(lang);
            TSQuery query = queries.computeIfAbsent(new Key(lang, pattern), this::compile);
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            List<Map<String, WebNode>> out = new ArrayList<>();
            TSTree tree = treeOf(parser, lang, text);
            try (TSQueryCursor cursor = new TSQueryCursor()) {
                // the text lets the native evaluate #eq? and #match? predicates
                cursor.exec(query, tree.getRootNode(), text);
                int[] lines = null;
                TSQueryMatch match = new TSQueryMatch();
                while (cursor.nextMatch(match)) {
                    if (lines == null) {
                        lines = lineStarts(bytes);
                    }
                    Map<String, WebNode> row = new LinkedHashMap<>();
                    for (TSQueryCapture c : match.getCaptures()) {
                        String name = query.getCaptureNameForId(c.getIndex());
                        row.putIfAbsent(
                                name,
                                name.startsWith(SPAN)
                                        ? span(c.getNode(), lines)
                                        : convert(c.getNode(), bytes, lines));
                    }
                    out.add(row);
                }
            }
            return out;
        } catch (LinkageError e) {
            // UnsatisfiedLinkError, or the class-init error after it: no native on this platform
            off.compareAndSet(
                    null,
                    "no native for "
                            + System.getProperty("os.name").toLowerCase(Locale.ROOT)
                            + "-"
                            + System.getProperty("os.arch"));
            return List.of();
        } catch (TSException | IllegalStateException | IndexOutOfBoundsException e) {
            return List.of();
        }
    }

    /** What a walk over a whole tree is told: a node opens, its children follow, it closes. */
    public interface Visitor {
        /** Offsets are UTF-8 bytes; {@code text} is null but for a named leaf. */
        void open(
                String kind,
                String field,
                boolean named,
                int start,
                int end,
                int line,
                @Nullable String text);

        void close();
    }

    /**
     * Walks every node of a TypeScript or JavaScript file. Punctuation comes with its kind only:
     * each native question costs, and nobody asks where a comma is.
     */
    public boolean walk(String path, String text, Visitor visitor) {
        Lang lang = langOf(path);
        if (lang == null || lang == Lang.HTML || off.get() != null) {
            return false;
        }
        try {
            TSParser parser = parser(lang);
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            try (TSTree tree = parser.parseString(null, text);
                    TSTreeCursor cursor = new TSTreeCursor(tree.getRootNode())) {
                walk(
                        cursor,
                        kinds.computeIfAbsent(lang, l -> new ConcurrentHashMap<>()),
                        bytes,
                        lineStarts(bytes),
                        visitor);
            }
            return true;
        } catch (LinkageError | TSException | IllegalStateException | IndexOutOfBoundsException e) {
            return false;
        }
    }

    private record Kind(String name, boolean named) {}

    private final Map<Lang, Map<Integer, Kind>> kinds = new ConcurrentHashMap<>();

    private static void walk(
            TSTreeCursor cursor,
            Map<Integer, Kind> kinds,
            byte[] bytes,
            int[] lines,
            Visitor visitor) {
        TSNode n = cursor.currentNode();
        Kind kind = kinds.computeIfAbsent(n.getSymbol(), s -> new Kind(n.getType(), n.isNamed()));
        String field = cursor.currentFieldName();
        int s = kind.named() ? n.getStartByte() : 0;
        int e = kind.named() ? n.getEndByte() : 0;
        boolean inner = cursor.gotoFirstChild();
        String text =
                inner || !kind.named() ? null : new String(bytes, s, e - s, StandardCharsets.UTF_8);
        visitor.open(
                kind.name(),
                field == null ? "" : field,
                kind.named(),
                s,
                e,
                kind.named() ? lineOf(lines, s) : 0,
                text);
        if (inner) {
            do {
                walk(cursor, kinds, bytes, lines, visitor);
            } while (cursor.gotoNextSibling());
            cursor.gotoParent();
        }
        visitor.close();
    }

    /** Compiles a query for the language of {@code path} ahead of its first use; never throws. */
    public void warm(String path, String pattern) {
        Lang lang = langOf(path);
        if (lang == null || off.get() != null) {
            return;
        }
        try {
            queries.computeIfAbsent(new Key(lang, pattern), this::compile);
        } catch (LinkageError | TSException | IllegalStateException ignored) {
            // the first real query reports it
        }
    }

    private TSParser parser(Lang lang) {
        TSParser known = parsers.get().get(lang);
        if (known != null) {
            return known;
        }
        TSParser fresh = new TSParser();
        fresh.setLanguage(language(lang));
        parsers.get().put(lang, fresh);
        return fresh;
    }

    private TSTree treeOf(TSParser parser, Lang lang, String text) {
        Map<Key, TSTree> l = last.get();
        Key key = new Key(lang, text);
        TSTree tree = l.get(key);
        if (tree != null) {
            return tree;
        }
        TSTree fresh = parser.parseString(null, text);
        l.put(key, fresh);
        return fresh;
    }

    private TSLanguage language(Lang lang) {
        return languages.computeIfAbsent(lang, loader::load);
    }

    private TSQuery compile(Key key) {
        return new TSQuery(language(key.lang()), key.pattern());
    }

    /**
     * The byte offset where each line starts: lines come from offsets, not a native call per node.
     */
    private static int[] lineStarts(byte[] bytes) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == '\n') {
                starts.add(i + 1);
            }
        }
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int lineOf(int[] starts, int offset) {
        int at = Arrays.binarySearch(starts, offset);
        return (at >= 0 ? at : -at - 2) + 1;
    }

    private static WebNode span(TSNode n, int[] lines) {
        int s = n.getStartByte();
        return new WebNode(
                n.getType(),
                "",
                n.isNamed(),
                false,
                s,
                n.getEndByte(),
                lineOf(lines, s),
                null,
                List.of());
    }

    private static WebNode convert(TSNode n, byte[] bytes, int[] lines) {
        return convert(n, "", bytes, lines);
    }

    private static WebNode convert(TSNode n, String field, byte[] bytes, int[] lines) {
        int count = n.getChildCount();
        List<WebNode> kids = new ArrayList<>(count);
        boolean broken = false;
        for (int i = 0; i < count; i++) {
            String f = n.getFieldNameForChild(i);
            WebNode kid = convert(n.getChild(i), f == null ? "" : f, bytes, lines);
            broken |= kid.error();
            kids.add(kid);
        }
        int s = n.getStartByte();
        int e = n.getEndByte();
        String text = count == 0 ? new String(bytes, s, e - s, StandardCharsets.UTF_8) : null;
        String kind = n.getType();
        return new WebNode(
                kind,
                field,
                n.isNamed(),
                broken || "ERROR".equals(kind),
                s,
                e,
                lineOf(lines, s),
                text,
                List.copyOf(kids));
    }
}
