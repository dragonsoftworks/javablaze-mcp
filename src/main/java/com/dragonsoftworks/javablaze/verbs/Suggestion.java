package com.dragonsoftworks.javablaze.verbs;

/**
 * One real name from the index that a misspelling could mean; {@code member} and the owner names
 * are null for a type, a route or a key.
 */
record Suggestion(
        String name,
        String file,
        int line,
        boolean type,
        String simple,
        String member,
        String owner,
        String ownerFqn) {

    /** A suggestion that is only a name and a place: a route or a config key. */
    static Suggestion plain(String name, String file, int line) {
        return new Suggestion(name, file, line, false, "", null, null, null);
    }

    boolean ownedBy(String asked) {
        if (asked == null || ownerFqn == null) {
            return false;
        }
        return ownerFqn.equals(asked)
                || ownerFqn.endsWith("." + asked)
                || owner.equals(asked)
                || owner.endsWith("." + asked);
    }
}
