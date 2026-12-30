package com.dragonsoftworks.javablaze.model;

import java.util.List;

/** A type expression kept unresolved until a query needs it. */
public sealed interface TExpr {

    /** The receiver of a call with none written. */
    record Implicit() implements TExpr {}

    /** {@code this}, or {@code X.this} with X as written; null when bare. */
    record This(String qualifier) implements TExpr {}

    /** {@code super}, or {@code X.super} with X as written; null when bare. */
    record Super(String qualifier) implements TExpr {}

    /** A declared type's name as written, without its type arguments. */
    record Named(String simple) implements TExpr {}

    /** A declared type with its type arguments as written (null = none named). */
    record Applied(String simple, List<String> args) implements TExpr {}

    /** The type a call takes at an argument: what it wants of the expression written there. */
    record Taken(Site call, int arg) implements TExpr {}

    /**
     * An implicitly typed lambda parameter: parameter {@code param} of a lambda written where the
     * type {@code wanted} is expected.
     */
    record LambdaParam(TExpr wanted, int param) implements TExpr {}

    /** A single identifier: a variable, field or type, not yet told apart. */
    record Name(String id, int pos) implements TExpr {}

    /** A dotted name. */
    record QName(List<String> ids, int pos) implements TExpr {}

    /** A field read off a receiver. */
    record FieldOf(TExpr recv, String field) implements TExpr {}

    /** An inner type of the receiver's type, with its own written type arguments. */
    record Nested(TExpr outer, String name, List<String> args) implements TExpr {}

    /** The result of a call. */
    record CallOf(Site site) implements TExpr {}

    /** An array whose elements are of the type {@code elem} (nested for more dimensions). */
    record Array(TExpr elem) implements TExpr {}

    /** An element of an array, or of the collection a for-each goes over. */
    record Element(TExpr array) implements TExpr {}

    /** The component at a place of a record: what a record pattern takes out of it. */
    record Component(TExpr of, int index) implements TExpr {}

    /**
     * A lambda or a reference that gives back {@code result}: the named type {@code void} when it
     * gives back nothing. {@code params} has the type written on each parameter of a lambda,
     * Unknown for none written; it is null for a reference.
     */
    record Function(TExpr result, List<TExpr> params, Gives gives) implements TExpr {}

    /** Whether the written body of a lambda gives a value, nothing, or fits both. */
    enum Gives {
        VALUE,
        NOTHING,
        EITHER
    }

    /** What {@code new T<>(..)} builds: its arguments tell the type arguments. */
    record Diamond(Site site) implements TExpr {}

    /**
     * One of several expressions: {@code c ? a : b}, which narrows an int constant to the type of
     * the other, or a switch expression's results, which as an argument does not.
     */
    record Choice(List<TExpr> options, boolean narrows) implements TExpr {}

    /** An int literal with its value, for constant narrowing. */
    record IntConst(long value) implements TExpr {}

    /** A unary expression, kept for its operand type and promotion. */
    record Unary(String op, TExpr operand) implements TExpr {}

    /** A binary expression, kept for its operand types and promotion. */
    record Binary(String op, TExpr left, TExpr right) implements TExpr {}

    /** The null literal. */
    record Null() implements TExpr {}

    /** A type that cannot be told. */
    record Unknown() implements TExpr {}
}
