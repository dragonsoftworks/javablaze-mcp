package com.dragonsoftworks.javablaze.verbs;

/** A target text split into its owner part, member and optional parameter text. */
record TargetText(String owner, String member, String sig) {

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
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < sig.length(); i++) {
            char c = sig.charAt(i);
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
