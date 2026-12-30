package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * A name that was not found, read as the parts a real name is compared with; {@code bare} is a
 * method or field asked without its type.
 */
record AskedName(
        String text,
        String head,
        boolean hasParameters,
        String bare,
        String owner,
        String member,
        String headSimple,
        String ownerSimple,
        String type,
        String typeQuery,
        Set<String> typeNames) {

    static AskedName read(String written) {
        String asked = written;
        if (asked.endsWith("::new")) {
            asked = asked.substring(0, asked.length() - "::new".length()) + "()";
        }
        int paren = asked.indexOf('(');
        String head = paren >= 0 ? asked.substring(0, paren) : asked;
        int dot = head.lastIndexOf('.');
        String bare = dot < 0 && !head.isEmpty() ? head : null;
        String simple = Names.simple(head);
        if (paren > 0 && !simple.isEmpty() && Character.isUpperCase(simple.charAt(0))) {
            return of(asked, head, paren, bare, head, "<init>", head);
        }
        if (dot > 0) {
            String owner = head.substring(0, dot);
            return of(asked, head, paren, bare, owner, head.substring(dot + 1), owner);
        }
        return of(asked, head, paren, bare, null, null, head);
    }

    private static AskedName of(
            String asked,
            String head,
            int paren,
            String bare,
            String owner,
            String member,
            String typeQuery) {
        String headSimple = Names.simple(head);
        String ownerSimple = owner == null ? null : Names.simple(owner);
        return new AskedName(
                asked,
                head,
                paren >= 0,
                bare,
                owner,
                member,
                headSimple,
                ownerSimple,
                owner != null ? ownerSimple : headSimple,
                typeQuery,
                new HashSet<>());
    }

    /** Whether the asked type is a real one, so its own members come before types. */
    boolean typeExists() {
        return !typeNames.isEmpty();
    }

    String typeLow() {
        return type.toLowerCase(Locale.ROOT);
    }

    String ownerLow() {
        return ownerSimple == null ? null : ownerSimple.toLowerCase(Locale.ROOT);
    }

    String memberLow() {
        return member == null ? null : member.toLowerCase(Locale.ROOT);
    }
}
