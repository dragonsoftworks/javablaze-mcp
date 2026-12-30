package com.dragonsoftworks.javablaze.server;

import java.util.Objects;

/** The tool version, read from the jar manifest; "dev" outside a jar. */
final class Version {

    static final String NUMBER =
            Objects.requireNonNullElse(
                    Version.class.getPackage().getImplementationVersion(), "dev");

    private Version() {}
}
