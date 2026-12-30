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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * The one importer of tree-sitter. Natives load on the first web file; one parser per thread; the
 * native tree is queried natively, only captures become {@link WebNode}, and the tree is closed
 * before the call returns. A platform with no native turns the frontend off once, and Java facts
 * are unaffected. A query's result depends only on the language, pattern and file text, so it is
 * kept per file while that text stands and handed to the next index of the same tree.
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

    private static final ThreadLocal<MessageDigest> DIGESTS =
            ThreadLocal.withInitial(() -> {
                try {
                    return MessageDigest.getInstance("SHA-256");
                } catch (NoSuchAlgorithmException e) {
                    throw new IllegalStateException(e);
                }
            });

    /** The digest of a file's text: the cache's proof that the text still stands. */
    private static byte[] digest(String text) {
        return DIGESTS.get().digest(text.getBytes(StandardCharsets.UTF_8));
    }

    /** One file's text digest and the query results already read from that text. */
    private record FileQueries(byte[] hash, Map<String, List<Map<String, WebNode>>> rows) {
        FileQueries(byte[] hash) {
            this(hash, new ConcurrentHashMap<>());
        }
    }

    /** What each file's current text has answered, by file and pattern. */
    private final Map<String, FileQueries> results = new ConcurrentHashMap<>();

    /** One shared instance for each leaf text, so many rows of a file hold one copy. */
    private final Map<String, String> leafTexts = new ConcurrentHashMap<>();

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
        byte[] hash = digest(text);
        FileQueries file =
                results.compute(
                        path,
                        (p, old) ->
                                old != null && Arrays.equals(old.hash(), hash)
                                        ? old
                                        : new FileQueries(hash));
        List<Map<String, WebNode>> hit = file.rows().get(pattern);
        if (hit != null) {
            return hit;
        }
        List<Map<String, WebNode>> made = compute(lang, text, pattern);
        List<Map<String, WebNode>> prior = file.rows().putIfAbsent(pattern, made);
        return prior != null ? prior : made;
    }

    /** Drops what was read of files that are gone or whose text has changed. */
    public void keep(Collection<String> files, Collection<String> changed) {
        Set<String> kept = new HashSet<>(files);
        kept.removeAll(changed);
        results.keySet().retainAll(kept);
        leafTexts.clear();
    }

    private List<Map<String, WebNode>> compute(Lang lang, String text, String pattern) {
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
                    out.add(Map.copyOf(row));
                }
            }
            return List.copyOf(out);
        } catch (LinkageError e) {
            turnOff();
            return List.of();
        } catch (TSException | IllegalStateException | IndexOutOfBoundsException e) {
            return List.of();
        }
    }

    private void turnOff() {
        // UnsatisfiedLinkError, or the class-init error after it: no native on this platform
        off.compareAndSet(
                null,
                "no native for "
                        + System.getProperty("os.name").toLowerCase(Locale.ROOT)
                        + "-"
                        + System.getProperty("os.arch"));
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
            try (TSTree tree = parse(parser, lang, text);
                    TSTreeCursor cursor = new TSTreeCursor(tree.getRootNode())) {
                walk(
                        cursor,
                        kinds.computeIfAbsent(lang, l -> new ConcurrentHashMap<>()),
                        bytes,
                        lineStarts(bytes),
                        visitor);
            }
            return true;
        } catch (LinkageError e) {
            turnOff();
            return false;
        } catch (TSException | IllegalStateException | IndexOutOfBoundsException e) {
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
        TSTree fresh = parse(parser, lang, text);
        l.put(key, fresh);
        return fresh;
    }

    // regex: a ! right after an operand, as in name!.x, call()!, list[0]!; not a != b
    private static final Pattern POSTFIX = Pattern.compile("[\\w$)\\]]!(?!=)");

    /**
     * Parses a file, correcting the grammar's reading of a postfix {@code !} after a binary or
     * unary expression: there the {@code !} belongs to the expression's last operand. Replacing it
     * by a space keeps every byte offset.
     */
    private static TSTree parse(TSParser parser, Lang lang, String text) {
        if (lang == Lang.HTML || !POSTFIX.matcher(text).find()) {
            return parser.parseString(null, text);
        }
        String source = text;
        for (int pass = 0; pass < 3; pass++) {
            TSTree tree = parser.parseString(null, source);
            List<Integer> marks = new ArrayList<>();
            misplaced(tree.getRootNode(), marks);
            if (marks.isEmpty()) {
                return tree;
            }
            tree.close();
            source = spaces(source, marks);
        }
        return parser.parseString(null, source);
    }

    /**
     * The byte offsets of the postfix {@code !} tokens that wrapped a binary or unary expression.
     */
    private static void misplaced(TSNode n, List<Integer> marks) {
        if ("non_null_expression".equals(n.getType()) && wrapsOperator(n)) {
            TSNode bang = n.getChild(n.getChildCount() - 1);
            if ("!".equals(bang.getType())) {
                marks.add(bang.getStartByte());
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            misplaced(n.getChild(i), marks);
        }
    }

    private static boolean wrapsOperator(TSNode n) {
        if (n.getNamedChildCount() == 0) {
            return false;
        }
        String kind = n.getNamedChild(0).getType();
        return "binary_expression".equals(kind) || "unary_expression".equals(kind);
    }

    /** The text with the marked bytes replaced by spaces; each byte offset stays the same. */
    private static String spaces(String text, List<Integer> marks) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        for (int at : marks) {
            if (at >= 0 && at < bytes.length && bytes[at] == '!') {
                bytes[at] = ' ';
            }
        }
        return new String(bytes, StandardCharsets.UTF_8);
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

    private WebNode convert(TSNode n, byte[] bytes, int[] lines) {
        return convert(n, "", bytes, lines);
    }

    private WebNode convert(TSNode n, String field, byte[] bytes, int[] lines) {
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
        String text = null;
        if (count == 0) {
            text = new String(bytes, s, e - s, StandardCharsets.UTF_8);
            text = leafTexts.computeIfAbsent(text, k -> k);
        }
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
