package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.List;

/** The text of a member in a type's outline: what a caller needs, and its first doc sentence. */
final class Outline {

    /** About how long a signature or a doc sentence may be. */
    static final int LENGTH = 80;

    private Outline() {}

    /** A field, constant or record component: {@code name: Type}. */
    static String field(FType t, FMember f) {
        String type = t.writtenTypes.get(f.name());
        String text = type == null ? f.name() : f.name() + ": " + type;
        return t.statics.contains(f.name()) ? "static " + text : text;
    }

    /** A method or constructor: {@code name(Params): Return}. */
    static String method(FMethod m) {
        List<String> types = m.writtenParams.size() == m.params.size() ? m.writtenParams : m.params;
        String params = String.join(",", types) + (m.varargs ? "..." : "");
        String ret = m.writtenReturn == null ? m.ret : m.writtenReturn;
        String text = m.name + "(" + params + ")" + (ret == null ? "" : ": " + ret);
        return m.isStatic ? "static " + text : text;
    }

    /** The signature, cut, then the doc sentence when there is one. */
    static String line(String signature, String doc) {
        return doc.isEmpty() ? cut(signature) : cut(signature) + "  " + cut(doc);
    }

    /** The first sentence of the doc comment a declaration starting at that line has, or "". */
    static String doc(List<String> lines, int firstLine) {
        int at = firstLine - 1;
        while (at >= 0 && at < lines.size() && skipped(lines.get(at).strip())) {
            at++;
        }
        if (at < 0 || at >= lines.size() || !lines.get(at).strip().startsWith("/**")) {
            return "";
        }
        StringBuilder comment = new StringBuilder();
        for (; at < lines.size(); at++) {
            String text = lines.get(at);
            comment.append(text).append('\n');
            if (text.contains("*/")) {
                break;
            }
        }
        return sentence(comment.toString());
    }

    private static boolean skipped(String line) {
        return line.isEmpty() || line.startsWith("//");
    }

    /** The first sentence of a {@code /** ... *}{@code /} comment on one line, or "". */
    static String sentence(String comment) {
        int open = comment.indexOf("/**");
        if (open < 0) {
            return "";
        }
        int close = comment.indexOf("*/", open + 3);
        String body = comment.substring(open + 3, close < 0 ? comment.length() : close);
        String all = inline(description(body));
        int end = all.indexOf(". ");
        return end < 0 ? all : all.substring(0, end + 1);
    }

    /** The text of a comment body up to its first blank line or block tag. */
    private static String description(String body) {
        StringBuilder out = new StringBuilder();
        for (String raw : body.split("\n")) {
            String text = unstarred(raw);
            if (text.startsWith("@") || (text.isEmpty() && !out.isEmpty())) {
                break;
            }
            if (!text.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(text);
            }
        }
        return out.toString();
    }

    private static String unstarred(String line) {
        String text = line.strip();
        return text.startsWith("*") ? text.substring(1).strip() : text;
    }

    /** {@code {@code x}} and {@code {@link x}} read as x. */
    private static String inline(String text) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        for (int open = text.indexOf("{@"); open >= 0; open = text.indexOf("{@", from)) {
            int space = text.indexOf(' ', open);
            int close = closing(text, open);
            if (space < 0 || close < 0 || space > close) {
                break;
            }
            out.append(text, from, open).append(text, space + 1, close);
            from = close + 1;
        }
        return characters(out.append(text.substring(from)).toString().replace("<p>", "")).strip();
    }

    /** The HTML entities a doc comment writes for characters; {@code &amp;} last. */
    private static String characters(String text) {
        return text.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#64;", "@")
                .replace("&amp;", "&");
    }

    private static int closing(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            depth += text.charAt(i) == '{' ? 1 : text.charAt(i) == '}' ? -1 : 0;
            if (depth == 0) {
                return i;
            }
        }
        return -1;
    }

    static String cut(String text) {
        return text.length() <= LENGTH ? text : text.substring(0, LENGTH - 3) + "...";
    }
}
