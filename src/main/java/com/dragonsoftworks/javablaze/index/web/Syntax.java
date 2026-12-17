package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.jspecify.annotations.Nullable;
import org.treesitter.TSLanguage;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterHtml;
import org.treesitter.TreeSitterJavascript;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The one importer of tree-sitter. Natives load on the first web file; one parser per thread; the
 * native tree is converted to {@link WebNode} and closed before the call returns. A platform with
 * no native turns the frontend off once, and Java facts are unaffected.
 */
public final class Syntax {

    /** A grammar. */
    public enum Lang {
        TS,
        TSX,
        JS,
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
                        case JS -> new TreeSitterJavascript();
                        case HTML -> new TreeSitterHtml();
                    };

    private final Loader loader;
    private final Map<Lang, TSLanguage> languages = new ConcurrentHashMap<>();
    private final ThreadLocal<Map<Lang, TSParser>> parsers =
            ThreadLocal.withInitial(() -> new EnumMap<>(Lang.class));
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
        if (p.endsWith(".js") || p.endsWith(".jsx") || p.endsWith(".mjs") || p.endsWith(".cjs")) {
            return Lang.JS;
        }
        return p.endsWith(".html") ? Lang.HTML : null;
    }

    /** The overview line once the frontend is off, else null. */
    public @Nullable String off() {
        return off.get();
    }

    /** The tree of one file, or null when the frontend is off or the file cannot be read. */
    public @Nullable WebNode parse(String path, String text) {
        Lang lang = langOf(path);
        if (lang == null || off.get() != null) {
            return null;
        }
        try {
            TSParser parser = parsers.get().get(lang);
            if (parser == null) {
                parser = new TSParser();
                parser.setLanguage(languages.computeIfAbsent(lang, loader::load));
                parsers.get().put(lang, parser);
            }
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            try (TSTree tree = parser.parseString(null, text)) {
                TSNode root = tree.getRootNode();
                WebNode out = convert(root, "", bytes, lineStarts(bytes));
                return root.hasError() ? withError(out) : out;
            }
        } catch (LinkageError e) {
            // UnsatisfiedLinkError, or the class-init error after it: no native on this platform
            off.compareAndSet(
                    null,
                    "no native for "
                            + System.getProperty("os.name").toLowerCase(Locale.ROOT)
                            + "-"
                            + System.getProperty("os.arch"));
            return null;
        } catch (RuntimeException e) {
            return null;
        }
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

    private static WebNode withError(WebNode n) {
        return new WebNode(
                n.kind(),
                n.field(),
                n.named(),
                true,
                n.start(),
                n.end(),
                n.line(),
                n.text(),
                n.children());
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
