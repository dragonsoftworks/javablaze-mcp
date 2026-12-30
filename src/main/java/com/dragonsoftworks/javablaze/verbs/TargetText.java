package com.dragonsoftworks.javablaze.verbs;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** A target text split into its owner part, member and optional parameter text. */
record TargetText(String owner, String member, String sig) {

    /** An annotation with its arguments, which may hold strings and one level of parentheses. */
    private static final Pattern ANNOTATION =
            Pattern.compile(
                    "@[\\w.$]+(\\s*\\((?:\"(?:\\\\.|[^\"\\\\])*\"|\\((?:\"[^\"]*\"|[^()\"])*\\)"
                            + "|[^()\"])*\\))?");

    private static final Pattern FINAL = Pattern.compile("\\bfinal\\s");

    /** A type, then the name of the parameter, then brackets written after the name. */
    private static final Pattern NAMED =
            Pattern.compile(
                    "(?s)^(.*(?:[\\w$>\\]]|\\.\\.\\.))(?:\\s+|(?<=\\.\\.\\.|[>\\]]))"
                            + "[\\p{javaJavaIdentifierStart}]\\p{javaJavaIdentifierPart}*"
                            + "((?:\\s*\\[\\s*\\])*)$");

    /** The target split at its last dot; null when it has no owner part or an open parenthesis. */
    static TargetText split(String target) {
        if (target.endsWith("::new")) {
            String head = target.substring(0, target.length() - "::new".length()).strip();
            if (!head.isEmpty() && !head.contains("(")) {
                return new TargetText(head, "<init>", null);
            }
        }
        int paren = target.indexOf('(');
        if (paren >= 0 && !target.endsWith(")")) {
            return null;
        }
        String sig = paren < 0 ? null : target.substring(paren + 1, target.lastIndexOf(')'));
        String head = paren < 0 ? target : target.substring(0, paren);
        // Type#member is the Javadoc way of writing Type.member
        int dot = Math.max(head.lastIndexOf('.'), head.lastIndexOf('#'));
        if (dot < 0) {
            return null;
        }
        String cleaned = sig == null ? null : normalizeSig(sig);
        return new TargetText(head.substring(0, dot), head.substring(dot + 1), cleaned);
    }

    /**
     * A signature without spaces or type arguments; {@code Collection<String>} reads Collection.
     */
    private static String normalizeSig(String sig) {
        String types = unnamed(sig);
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < types.length(); i++) {
            char c = types.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (c == '<') {
                depth++;
            } else if (c == '>' && depth > 0) {
                depth--;
            } else if (depth == 0) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** A typed method name with {@code #} read as a dot and only the types of its parameters. */
    static String plain(String typed) {
        String dotted = typed.replace('#', '.');
        int paren = dotted.indexOf('(');
        if (paren < 0 || !dotted.endsWith(")")) {
            return dotted;
        }
        String sig = dotted.substring(paren + 1, dotted.length() - 1);
        return dotted.substring(0, paren + 1) + unnamed(sig) + ")";
    }

    /** The parameters as written, without their annotations, {@code final} and names. */
    private static String unnamed(String sig) {
        String bare = FINAL.matcher(ANNOTATION.matcher(sig).replaceAll("")).replaceAll("");
        List<String> params = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i <= bare.length(); i++) {
            char c = i < bare.length() ? bare.charAt(i) : ',';
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && (depth <= 0 || i == bare.length())) {
                String param = bare.substring(start, i).strip();
                params.add(NAMED.matcher(param).replaceFirst("$1$2"));
                start = i + 1;
            }
        }
        return String.join(",", params);
    }

    /** {@code Type(A)} and {@code Outer.Inner(A)} name the constructor as {@code <init>(A)}. */
    static TargetText constructor(String target) {
        int paren = target.indexOf('(');
        if (paren <= 0 || !target.endsWith(")")) {
            return null;
        }
        String head = target.substring(0, paren).strip();
        if (head.isEmpty() || head.contains(" ")) {
            return null;
        }
        String sig = normalizeSig(target.substring(paren + 1, target.length() - 1));
        return new TargetText(head, "<init>", sig);
    }
}
