package com.dragonsoftworks.javablaze.verbs;

import java.util.function.Supplier;

/** The crash boundary of one reply: a throwing unit becomes an unknown row and is counted. */
final class Guard {

    private int failed;

    /** Runs the unit; a throw gives the unknown row and the reply goes on. */
    String unit(String what, Supplier<String> body) {
        try {
            return body.get();
        } catch (RuntimeException e) {
            failed++;
            return "  unknown: " + what + " (analysis failed)\n";
        }
    }

    /** Counts a unit the caller skipped after catching. */
    void fail() {
        failed++;
    }

    /** The closing line, with the failed units named when there are some. */
    String close(String found) {
        return failed == 0 ? found : found + " Unknown: " + failed + " unit(s) failed.";
    }
}
