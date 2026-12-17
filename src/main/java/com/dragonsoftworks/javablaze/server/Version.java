package com.dragonsoftworks.javablaze.server;

import java.util.Optional;

/** The tool version, read from the jar manifest; "dev" outside a jar. */
final class Version {

    static final String NUMBER =
            Optional.ofNullable(Version.class.getPackage().getImplementationVersion())
                    .orElse("dev");

    private Version() {}
}
