package com.dragonsoftworks.javablaze.index;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the working tree changed since it left a branch, uncommitted and new files included.
 *
 * @param base the short id of the commit compared with
 * @param name the branch or commit asked for
 * @param files the changed places of each file that still exists, relative to the root
 */
public record GitChanges(String base, String name, Map<String, List<Place>> files) {

    private static final List<String> MAIN =
            List.of("origin/HEAD", "main", "master", "origin/main", "origin/master");

    /**
     * Changed lines as they stand now.
     *
     * @param gap lines were only taken out, between {@code first} and {@code last}
     */
    public record Place(int first, int last, boolean gap) {

        /** Whether a declaration on those lines is changed. */
        public boolean in(int start, int end) {
            return start > 0
                    && (gap ? start <= first && last <= end : first <= end && last >= start);
        }
    }

    /**
     * The changes under a root since the merge base with a branch or commit.
     *
     * @param asked a branch or commit; empty for the main branch
     * @return null when there is no such commit
     */
    public static @Nullable GitChanges read(Path root, String asked) throws IOException {
        for (String name : asked.isEmpty() ? MAIN : List.of(asked)) {
            String commit = commit(root, name);
            if (commit != null) {
                String base = Sources.git(root, "merge-base", commit, "HEAD").strip();
                return new GitChanges(base.substring(0, 8), name, files(root, base));
            }
        }
        return null;
    }

    private static @Nullable String commit(Path root, String name) {
        if (name.startsWith("-")) {
            return null;
        }
        try {
            return Sources.git(root, "rev-parse", "--verify", "--quiet", name + "^{commit}")
                    .strip();
        } catch (IOException e) {
            return null;
        }
    }

    private static Map<String, List<Place>> files(Path root, String base) throws IOException {
        String diff =
                Sources.git(
                        root,
                        "-c",
                        "core.quotePath=false",
                        "diff",
                        "-U0",
                        "--no-color",
                        "--no-ext-diff",
                        "--no-textconv",
                        "--relative",
                        "--src-prefix=a/",
                        "--dst-prefix=b/",
                        base);
        Map<String, List<Place>> files = parse(diff);
        String added = Sources.git(root, "ls-files", "--others", "--exclude-standard", "-z");
        for (String file : added.split("\0")) {
            if (!file.isEmpty()) {
                files.put(file, List.of(new Place(1, Integer.MAX_VALUE, false)));
            }
        }
        return files;
    }

    /** The new side of a diff without context lines. */
    static Map<String, List<Place>> parse(String diff) {
        Map<String, List<Place>> files = new LinkedHashMap<>();
        List<Place> places = new ArrayList<>();
        int body = 0;
        for (String line : diff.split("\n")) {
            if (body > 0 && (line.startsWith("+") || line.startsWith("-"))) {
                body--;
            } else if (line.startsWith("+++ ")) {
                places = new ArrayList<>();
                if (line.startsWith("+++ b/")) {
                    // git ends a name with spaces in it with a tab
                    files.put(line.substring("+++ b/".length()).stripTrailing(), places);
                }
            } else if (line.startsWith("@@ -")) {
                String[] sides = line.split(" ");
                int[] now = range(sides[2]);
                body = range(sides[1])[1] + now[1];
                places.add(
                        now[1] == 0
                                ? new Place(now[0], now[0] + 1, true)
                                : new Place(now[0], now[0] + now[1] - 1, false));
            }
        }
        return files;
    }

    /** The first line and the count of one side of a hunk: {@code +12,3} or {@code +12}. */
    private static int[] range(String side) {
        String[] parts = side.substring(1).split(",");
        return new int[] {
            Integer.parseInt(parts[0]), parts.length > 1 ? Integer.parseInt(parts[1]) : 1
        };
    }
}
