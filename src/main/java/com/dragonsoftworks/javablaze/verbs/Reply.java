package com.dragonsoftworks.javablaze.verbs;

import java.util.List;

/** The shape every reply shares: paged rows. */
final class Reply {

    /** Rows one page shows. */
    static final int CAP = 100;

    private Reply() {}

    /** A row: a place and what stands there, printed only when the reply is put together. */
    record Row(String file, int line, int last, String text) {

        /** A row that names one line. */
        Row(String file, int line, String text) {
            this(file, line, line, text);
        }

        /** The row of a declaration that ends on that line; one that ends where it starts stays. */
        Row until(int end) {
            return new Row(file, line, Math.max(line, end), text);
        }

        /** The line, or the lines {@code first-last} of a longer declaration. */
        String lines() {
            return last > line ? line + "-" + last : String.valueOf(line);
        }

        /** The row alone on its line: {@code file:line text}. */
        String flat() {
            return "  " + file + ":" + lines() + "  " + text;
        }
    }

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

    /**
     * Appends the rows. Neighbouring rows of one file stand under one line that names it, each
     * without the path; a single row keeps its path.
     */
    static void rows(StringBuilder out, List<Row> rows) {
        int from = 0;
        while (from < rows.size()) {
            String file = rows.get(from).file();
            int to = from + 1;
            while (to < rows.size() && rows.get(to).file().equals(file)) {
                to++;
            }
            if (to - from == 1) {
                out.append(rows.get(from).flat()).append('\n');
            } else {
                out.append("  ").append(file).append('\n');
                rows.subList(from, to)
                        .forEach(r ->
                                out.append("    :")
                                        .append(r.lines())
                                        .append("  ")
                                        .append(r.text())
                                        .append('\n'));
            }
            from = to;
        }
    }

    /** Appends the rows of the page, then the footer when there is one. */
    static void paged(StringBuilder out, List<Row> rows, int page) {
        Page p = Page.of(page, rows.size());
        rows(out, rows.subList(p.from(), p.to()));
        String footer = p.footer(page);
        if (footer != null) {
            out.append(footer).append('\n');
        }
    }

    /**
     * Like {@link #section}, but an empty answer still prints "label (0)": the target resolved, it
     * has no rows.
     */
    static void sectionOrZero(StringBuilder out, String label, List<Row> rows, int page) {
        if (rows.isEmpty()) {
            out.append(label).append(" (0)\n");
        } else {
            section(out, label, rows, page);
        }
    }

    /** A header with the row count, then the paged rows; nothing when there are no rows. */
    static void section(StringBuilder out, String label, List<Row> rows, int page) {
        if (!rows.isEmpty()) {
            out.append(label).append(" (").append(rows.size()).append(")\n");
            paged(out, rows, page);
        }
    }
}
