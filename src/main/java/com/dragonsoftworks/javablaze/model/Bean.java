package com.dragonsoftworks.javablaze.model;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A type with its type arguments, as a framework reads it by name. Every written type is resolved
 * from the file that writes it; a name that no type or more than one has gives nothing.
 */
public interface Bean {

    /** A property and the bean that declares it: its field, or the accessor when none has it. */
    record Property(Bean holder, FMember member, FMethod accessor) {

        public FType owner() {
            return holder.type();
        }

        public Optional<Bean> type() {
            return holder.typeOf(this);
        }

        /** As #type, but what a collection, a map or another library type holds. */
        public Optional<Bean> held() {
            return holder.heldBy(this);
        }
    }

    /** A method and the bean that declares it. */
    record Declared(Bean holder, FMethod method) {}

    FType type();

    /** The type and all its source supertypes, nearest first. */
    List<Bean> ancestry();

    /** The first type argument the type itself gives to a library supertype of these names. */
    Optional<Bean> libraryArgument(Set<String> supertypes);

    /** The fields of its objects, inherited ones included, less those a nearer one hides. */
    List<Property> fields();

    /** The nearest field, else the nearest accessor, of that name, inherited ones included. */
    Optional<Property> property(String name);

    /** As #property, but a field may differ in case. */
    Optional<Property> propertyIgnoringCase(String name);

    /** Its methods, inherited ones included, less those declared again nearer. */
    List<Declared> methods();

    /**
     * The type a method the type itself declares returns; of an array, a collection or a map, its
     * element.
     */
    Optional<Bean> returned(FMethod method);

    /**
     * The type of a parameter of a method the type itself declares; of an array, a collection or a
     * map, its element.
     */
    Optional<Bean> parameter(FMethod method, int at);

    /** The type of a property the type itself declares; of an array, its element. */
    Optional<Bean> typeOf(Property property);

    /** As #typeOf, but what a collection, a map or another library type holds. */
    Optional<Bean> heldBy(Property property);
}
