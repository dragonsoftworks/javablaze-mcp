package com.dragonsoftworks.javablaze.verbs;

import java.util.List;

/** The shape every reply shares: paged rows. */
final class Reply {

    /** Rows one page shows. */
    static final int CAP = 100;

    private Reply() {}

    /** The slice of a row list one page shows. */
    record Page(int from, int to, int total) {

        static Page of(int page, int total) {
            int from = Math.min((Math.max(page, 1) - 1) * CAP, total);
            return new Page(from, Math.min(from + CAP, total), total);
        }

        /**
         * The line that tells what is left (and the page to ask for) or that the page is empty;
         * null when neither.
         */
        String footer(int page) {
            if (to < total) {
                return "  +" + (total - to) + " more (page " + (Math.max(page, 1) + 1) + ")";
            }
            if (page > 1 && from == to && total > 0) {
                return "  page " + page + " is past the end (" + total + " rows)";
            }
            return null;
        }
    }

    /** Appends the rows of the page, then the footer when there is one. */
    static void paged(StringBuilder out, List<String> rows, int page) {
        Page p = Page.of(page, rows.size());
        rows.subList(p.from(), p.to()).forEach(r -> out.append(r).append('\n'));
        String footer = p.footer(page);
        if (footer != null) {
            out.append(footer).append('\n');
        }
    }

    /**
     * Like {@link #section}, but an empty answer still prints "label (0)": the target resolved, it
     * has no rows.
     */
    static void sectionOrZero(StringBuilder out, String label, List<String> rows, int page) {
        if (rows.isEmpty()) {
            out.append(label).append(" (0)\n");
        } else {
            section(out, label, rows, page);
        }
    }

    /** A header with the row count, then the paged rows; nothing when there are no rows. */
    static void section(StringBuilder out, String label, List<String> rows, int page) {
        if (!rows.isEmpty()) {
            out.append(label).append(" (").append(rows.size()).append(")\n");
            paged(out, rows, page);
        }
    }
}
