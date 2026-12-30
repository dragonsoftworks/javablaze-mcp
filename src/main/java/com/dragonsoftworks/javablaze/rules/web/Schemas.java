package com.dragonsoftworks.javablaze.rules.web;

import java.util.Set;

/**
 * Names of the schema libraries and of the type wrappers that web type declarations see through.
 */
public final class Schemas {

    /**
     * Schema libraries: a call chain whose root is imported from one of them ({@code
     * z.object(...)}, under any local name) declares a schema.
     */
    public static final Set<String> LIBRARIES = Set.of("zod", "yup", "joi", "valibot");

    /**
     * The functions of the libraries that build a schema, by the name they are exported under. A
     * bare call of one imported by name declares a schema; other bare calls ({@code parse}) do not.
     */
    public static final Set<String> BUILDERS =
            Set.of(
                    "array",
                    "bigint",
                    "boolean",
                    "custom",
                    "date",
                    "discriminatedUnion",
                    "enum",
                    "instance",
                    "intersect",
                    "intersection",
                    "lazy",
                    "literal",
                    "looseObject",
                    "map",
                    "mixed",
                    "nativeEnum",
                    "nullable",
                    "nullish",
                    "number",
                    "object",
                    "optional",
                    "picklist",
                    "pipe",
                    "record",
                    "set",
                    "strictObject",
                    "string",
                    "tuple",
                    "union",
                    "variant");

    /** Generic types that only wrap the type a call names: the name is inside. */
    public static final Set<String> WRAPPERS =
            Set.of(
                    "Array",
                    "ReadonlyArray",
                    "Promise",
                    "Partial",
                    "Readonly",
                    "Required",
                    "NonNullable",
                    "Awaited",
                    "AxiosResponse");

    /**
     * Type helpers of a schema library that turn a schema into its value type: {@code
     * z.infer<typeof S>}.
     */
    public static final Set<String> INFERS =
            Set.of("infer", "input", "output", "TypeOf", "Infer", "InferInput", "InferOutput");

    private Schemas() {}
}
