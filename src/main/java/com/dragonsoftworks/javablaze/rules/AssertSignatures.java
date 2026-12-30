package com.dragonsoftworks.javablaze.rules;

/**
 * The signatures of AssertJ's assertions of values and of what holds them. A member that returns
 * its own type is written so: AssertJ's self types tell nothing more.
 */
final class AssertSignatures {

    private AssertSignatures() {}

    static final String ASSERTJ =
            """
            org.assertj.core.api.Assertions
              static <E> ObjectAssert<E> assertThat(E)
              static <E> ObjectAssert<E> assertThatObject(E)
              static <E> OptionalAssert<E> assertThat(Optional<E>)
              static <E> ListAssert<E> assertThat(List<E>)
              static <E> ListAssert<E> assertThat(Stream<E>)
              static <E> IterableAssert<E> assertThat(Iterable<E>)
              static <K, V> MapAssert<K, V> assertThat(Map<K, V>)

            org.assertj.core.api.ObjectAssert<T>
              ObjectAssert<T> isNotNull()
              ObjectAssert<T> isEqualTo(Object)
              ObjectAssert<T> isInstanceOf(Class<?>)
              ObjectAssert<T> as(String, Object...)
              ObjectAssert<T> describedAs(String, Object...)
              ObjectAssert<T> satisfies(Consumer<T>...)
              ObjectAssert<T> matches(Predicate<T>)
              ObjectAssert<T> matches(Predicate<T>, String)
              <V> ObjectAssert<V> extracting(Function<T, V>)
              <A> A extracting(Function<T, Object>, InstanceOfAssertFactory<Object, A>)
              <A> A asInstanceOf(InstanceOfAssertFactory<Object, A>)

            org.assertj.core.api.IterableAssert<E>
              IterableAssert<E> isNotNull()
              IterableAssert<E> isNotEmpty()
              IterableAssert<E> hasSize(int)
              IterableAssert<E> as(String, Object...)
              IterableAssert<E> describedAs(String, Object...)
              IterableAssert<E> contains(E...)
              IterableAssert<E> containsExactly(E...)
              IterableAssert<E> containsExactlyInAnyOrder(E...)
              IterableAssert<E> filteredOn(Predicate<E>)
              IterableAssert<E> allMatch(Predicate<E>)
              IterableAssert<E> anyMatch(Predicate<E>)
              IterableAssert<E> noneMatch(Predicate<E>)
              IterableAssert<E> allSatisfy(Consumer<E>)
              IterableAssert<E> anySatisfy(Consumer<E>)
              IterableAssert<E> noneSatisfy(Consumer<E>)
              IterableAssert<E> satisfiesExactly(Consumer<E>...)
              IterableAssert<E> satisfiesExactlyInAnyOrder(Consumer<E>...)
              ObjectAssert<E> singleElement()
              ObjectAssert<E> first()
              ObjectAssert<E> last()
              ObjectAssert<E> element(int)
              <A> A singleElement(InstanceOfAssertFactory<Object, A>)
              <A> A first(InstanceOfAssertFactory<Object, A>)
              <V> ListAssert<V> extracting(Function<E, V>)
              <V> ListAssert<V> map(Function<E, V>)

            org.assertj.core.api.ListAssert<E> : IterableAssert<E>

            org.assertj.core.api.OptionalAssert<V>
              OptionalAssert<V> isNotNull()
              OptionalAssert<V> isPresent()
              OptionalAssert<V> isNotEmpty()
              OptionalAssert<V> as(String, Object...)
              OptionalAssert<V> contains(V)
              OptionalAssert<V> hasValueSatisfying(Consumer<V>)
              ObjectAssert<V> get()
              <A> A get(InstanceOfAssertFactory<Object, A>)

            org.assertj.core.api.MapAssert<K, V>
              MapAssert<K, V> isNotNull()
              MapAssert<K, V> isNotEmpty()
              MapAssert<K, V> hasSize(int)
              MapAssert<K, V> as(String, Object...)
              MapAssert<K, V> allSatisfy(BiConsumer<K, V>)
              MapAssert<K, V> anySatisfy(BiConsumer<K, V>)
              MapAssert<K, V> hasEntrySatisfying(K, Consumer<V>)
              ObjectAssert<V> extractingByKey(K)

            org.assertj.core.api.InstanceOfAssertFactory<T, A>

            org.assertj.core.api.InstanceOfAssertFactories
              static <E> InstanceOfAssertFactory<Object, ObjectAssert<E>> type(Class<E>)
              static <E> InstanceOfAssertFactory<Object, ListAssert<E>> list(Class<E>)
              static <E> InstanceOfAssertFactory<Object, IterableAssert<E>> iterable(Class<E>)
            """;
}
