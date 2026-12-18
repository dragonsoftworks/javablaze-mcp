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

    /** A declared type with the simple names of its type arguments (null = none named). */
    record Applied(String simple, List<String> args) implements TExpr {}

    /**
     * An implicitly typed lambda parameter: parameter {@code param} of the lambda that is argument
     * {@code arg} of a call.
     */
    record LambdaParam(Site call, int arg, int param) implements TExpr {}

    /** A single identifier: a variable, field or type, not yet told apart. */
    record Name(String id, int pos) implements TExpr {}

    /** A dotted name. */
    record QName(List<String> ids, int pos) implements TExpr {}

    /** A field read off a receiver. */
    record FieldOf(TExpr recv, String field) implements TExpr {}

    /** The result of a call. */
    record CallOf(Site site) implements TExpr {}

    /** An array whose elements are of the type {@code elem} (nested for more dimensions). */
    record Array(TExpr elem) implements TExpr {}

    /** An element read off an array expression. */
    record Element(TExpr array) implements TExpr {}

    /** A type that cannot be told. */
    record Unknown() implements TExpr {}
}
