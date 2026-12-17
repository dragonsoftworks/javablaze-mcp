package com.dragonsoftworks.javablaze.model;

import java.util.List;

/** What a pack may read of the indexed project and the routes it may add to. */
public interface Corpus {

    List<FFile> files();

    /** Project types of this simple name. */
    List<FType> types(String simple);

    /** Every project type. */
    List<FType> allTypes();

    List<TypeUse> typeUses(String simple);

    /** The routes found so far; packs add to and reorder them. */
    List<Route> routes();
}
