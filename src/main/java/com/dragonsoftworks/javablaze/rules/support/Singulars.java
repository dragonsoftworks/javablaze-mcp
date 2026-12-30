package com.dragonsoftworks.javablaze.rules.support;

/** Lombok's automatic singular names for {@code @Singular} fields. */
public final class Singulars {

    private Singulars() {}

    /** The same rules as Lombok's Singulars table, specific words before suffixes. */
    private static final String RULES =
            """
            quizzes = quiz
            matrices = matrix
            indices = index
            vertices = vertex
            statuses = status
            aliases = alias
            alias = !
            species = !
            axes = axe
            sexes = sex
            testes = testis
            movies = movie
            octopodes = octopus
            buses = bus
            mice = mouse
            lice = louse
            news = !
            men = man
            women = woman
            minutiae = minutia
            shoes = shoe
            synopses = synopsis
            prognoses = prognosis
            theses = thesis
            diagnoses = diagnosis
            bases = base
            analyses = analysis
            crises = crisis
            children = child
            moves = move
            zombies = zombie
            -quies = quy
            -us = !
            -is = !
            series = !
            -ies = y
            -oes = o
            hives = hive
            -tives = tive
            -sses = ss
            -ches = ch
            -xes = x
            -shes = sh
            -lves = lf
            -rves = rf
            saves = save
            leaves = leaf
            -ves = !
            -ss = !
            -s =
            """;

    /** The singular of an English plural, or null when Lombok would ask for it explicitly. */
    public static String singularize(String plural) {
        if (plural == null || plural.isEmpty()) {
            return null;
        }
        for (String line : RULES.split("\n")) {
            int eq = line.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String pattern = line.substring(0, eq).trim();
            String replacement = line.substring(eq + 1).trim();
            if (pattern.isEmpty()) {
                continue;
            }
            if (pattern.startsWith("-")) {
                String suffix = pattern.substring(1);
                if (plural.length() > suffix.length()
                        && plural.regionMatches(
                                true,
                                plural.length() - suffix.length(),
                                suffix,
                                0,
                                suffix.length())) {
                    return finish(
                            plural.substring(0, plural.length() - suffix.length()), replacement);
                }
            } else if (plural.equalsIgnoreCase(pattern)) {
                return finish("", replacement);
            }
        }
        return plural;
    }

    private static String finish(String head, String replacement) {
        if ("!".equals(replacement)) {
            return null;
        }
        return head + replacement;
    }
}
