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
    }

    FType type();

    /** The type and all its source supertypes, nearest first. */
    List<Bean> ancestry();

    /** The first type argument the type itself gives to a library supertype of these names. */
    Optional<Bean> libraryArgument(Set<String> supertypes);

    /** The fields of its objects. */
    List<Property> fields();

    /** The field, else the accessor, of that name. */
    Optional<Property> property(String name);

    /** As #property, but a field may differ in case. */
    Optional<Property> propertyIgnoringCase(String name);

    /** The type a method the type itself declares returns; of an array, its element. */
    Optional<Bean> returned(FMethod method);

    /** The type of a parameter of a method the type itself declares; of an array, its element. */
    Optional<Bean> parameter(FMethod method, int at);

    /** The type of a property the type itself declares; of an array, its element. */
    Optional<Bean> typeOf(Property property);
}
