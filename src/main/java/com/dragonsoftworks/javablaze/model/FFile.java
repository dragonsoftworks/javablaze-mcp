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

    /** The file imports from {@code io.restassured}. */
    public boolean restAssured;

    public String pkg = "";
    public final Map<String, String> single = new HashMap<>();
    public final Set<String> demand = new LinkedHashSet<>();
    public final Set<String> staticOwners = new LinkedHashSet<>();
    public final Map<String, String> staticMembers = new HashMap<>();
    public final List<FType> types = new ArrayList<>();

    public FFile(String path) {
        this.path = Objects.requireNonNull(path);
    }
}
