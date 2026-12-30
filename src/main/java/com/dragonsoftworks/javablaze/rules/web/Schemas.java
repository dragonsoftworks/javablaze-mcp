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
