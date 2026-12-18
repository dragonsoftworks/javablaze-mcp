package com.dragonsoftworks.javablaze.rules.support;

import java.util.Set;

/** The one list of folder names that hold generated code (build output and API clients). */
public final class GeneratedFolders {

    private static final Set<String> NAMES =
            Set.of(
                    "generated",
                    "generated-sources",
                    "generated-test-sources",
                    "__generated__",
                    "gen",
                    "openapi-client");

    private GeneratedFolders() {}

    public static boolean isName(String folderName) {
        return NAMES.contains(folderName);
    }
}
