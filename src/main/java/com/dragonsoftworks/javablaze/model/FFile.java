package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** One parsed source file: its imports and types. */
public final class FFile {
    public final String path;

    /** Under /src/test/: kept for call sites only, never in types or routes. */
    public boolean test;

    /** Holds the signatures of library types, no source of the project. */
    public boolean library;

    /** The file imports from {@code io.restassured}. */
    public boolean restAssured;

    public String pkg = "";
    public final Map<String, String> single = new HashMap<>();
    public final Set<String> demand = new LinkedHashSet<>();

    /** The full names of the types a static import on demand names. */
    public final Set<String> staticDemand = new LinkedHashSet<>();

    /** The full names of the types each single static import names, by the member's name. */
    public final Map<String, Set<String>> staticSingles = new HashMap<>();

    public final List<FType> types = new ArrayList<>();

    /** The classes an annotation of this file names by a class literal, as written. */
    public final Set<String> annotationClasses = new LinkedHashSet<>();

    public FFile(String path) {
        this.path = Objects.requireNonNull(path);
    }

    /**
     * The full names of the types a static import can bring the member from: those of its single
     * imports, else all imported on demand.
     */
    public Set<String> staticOwners(String member) {
        return staticSingles.getOrDefault(member, staticDemand);
    }
}
