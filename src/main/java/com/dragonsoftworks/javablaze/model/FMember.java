package com.dragonsoftworks.javablaze.model;

import java.util.List;

/**
 * A declared field, enum constant or record component; the type is null when not one name; args are
 * the simple names of its written type arguments.
 */
public record FMember(
        String name, String type, int line, List<String> args, int firstLine, int lastLine) {

    public FMember(String name, String type, int line, List<String> args) {
        this(name, type, line, args, line, line);
    }

    public FMember(String name, String type, int line) {
        this(name, type, line, List.of());
    }
}
