package com.dragonsoftworks.javablaze.model;

import java.util.List;
import java.util.Map;

/**
 * A declared field, enum constant or record component; the type is null when not one name; args are
 * the simple names of its written type arguments.
 */
public record FMember(
        String name,
        String type,
        int line,
        List<String> args,
        int firstLine,
        int lastLine,
        Map<String, Integer> annotationLines) {}
