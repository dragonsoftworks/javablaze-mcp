package com.dragonsoftworks.javablaze.model;

import java.util.List;

/** A type expression kept unresolved until a query needs it. */
public sealed interface TExpr {

    /** The receiver of a call with none written. */
    record Implicit() implements TExpr {}

    /** {@code this}. */
    record This() implements TExpr {}

    /** {@code super}. */
    record Super() implements TExpr {}

    /** A declared type's simple name. */
    record Named(String simple) implements TExpr {}

    /** A single identifier: a variable, field or type, not yet told apart. */
    record Name(String id, int pos) implements TExpr {}

    /** A dotted name. */
    record QName(List<String> ids, int pos) implements TExpr {}

    /** A field read off a receiver. */
    record FieldOf(TExpr recv, String field) implements TExpr {}

    /** The result of a call. */
    record CallOf(Site site) implements TExpr {}

    /** A type that cannot be told. */
    record Unknown() implements TExpr {}
}
