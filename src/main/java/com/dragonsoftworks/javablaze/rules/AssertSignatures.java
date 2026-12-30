package com.dragonsoftworks.javablaze.rules;

/**
 * The signatures of AssertJ's assertions of values, of what holds them and of exceptions. As in
 * AssertJ, {@code S} is the assertion's own type: what a chain goes on with. {@code extracting} of
 * any number of functions is written with two or more, as Java prefers the one of a single
 * function.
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
              static ThrowableAssert assertThatThrownBy(ThrowableAssert.ThrowingCallable)
              static ThrowableAssert assertThatThrownBy(ThrowableAssert.ThrowingCallable, String, Object...)
              static ThrowableAssert assertThatCode(ThrowableAssert.ThrowingCallable)
              static <X> ThrowableTypeAssert<X> assertThatExceptionOfType(Class<X>)
              static <X> X catchThrowableOfType(Class<X>, ThrowableAssert.ThrowingCallable)
              static <X> X catchThrowableOfType(ThrowableAssert.ThrowingCallable, Class<X>)

            org.assertj.core.api.ThrowableAssert.ThrowingCallable
              abstract void call()

            org.assertj.core.api.AbstractAssert<S, A>
              S as(String, Object...)
              S describedAs(String, Object...)
              S withFailMessage(String, Object...)
              S overridingErrorMessage(String, Object...)
              S isNotNull()
              S isEqualTo(Object)
              S isNotEqualTo(Object)
              S isSameAs(Object)
              S isNotSameAs(Object)
              S isIn(Object...)
              S isInstanceOf(Class<?>)
              S isExactlyInstanceOf(Class<?>)
              S isNotInstanceOf(Class<?>)
              S hasToString(String)
              S satisfies(Consumer<A>...)
              S satisfiesAnyOf(Consumer<A>...)
              S matches(Predicate<A>)
              S matches(Predicate<A>, String)
              <X> S isInstanceOfSatisfying(Class<X>, Consumer<X>)
              <X> X asInstanceOf(InstanceOfAssertFactory<Object, X>)
              A actual()

            org.assertj.core.api.AbstractObjectAssert<S, A> : AbstractAssert<S, A>
              S returns(Object, Function<A, Object>)
              S doesNotReturn(Object, Function<A, Object>)
              S hasNoNullFieldsOrProperties()
              S hasFieldOrPropertyWithValue(String, Object)
              <V> ObjectAssert<V> extracting(Function<A, V>)
              <X> X extracting(Function<A, Object>, InstanceOfAssertFactory<Object, X>)
              ListAssert<Object> extracting(Function<A, Object>, Function<A, Object>, Function<A, Object>...)

            org.assertj.core.api.ObjectAssert<T> : AbstractObjectAssert<ObjectAssert<T>, T>

            org.assertj.core.api.ThrowableAssert : AbstractAssert<ThrowableAssert, Throwable>
              ThrowableAssert hasMessage(String, Object...)
              ThrowableAssert hasMessageContaining(String, Object...)
              ThrowableAssert hasMessageStartingWith(String, Object...)
              ThrowableAssert hasNoCause()
              ThrowableAssert hasCauseInstanceOf(Class<?>)
              ThrowableAssert hasRootCauseInstanceOf(Class<?>)
              ThrowableAssert cause()
              ThrowableAssert rootCause()

            org.assertj.core.api.ThrowableTypeAssert<T>
              ThrowableAssertAlternative<T> isThrownBy(ThrowableAssert.ThrowingCallable)

            org.assertj.core.api.ThrowableAssertAlternative<T> : AbstractObjectAssert<ThrowableAssertAlternative<T>, T>
              ThrowableAssertAlternative<T> withMessage(String, Object...)
              ThrowableAssertAlternative<T> withMessageContaining(String, Object...)
              ThrowableAssertAlternative<T> withMessageStartingWith(String, Object...)
              ThrowableAssertAlternative<T> withNoCause()
              ThrowableAssertAlternative<T> withCauseInstanceOf(Class<?>)

            org.assertj.core.api.AbstractIterableAssert<S, A, E> : AbstractAssert<S, A>
              S isNotEmpty()
              S hasSize(int)
              S hasSizeGreaterThan(int)
              S hasSizeGreaterThanOrEqualTo(int)
              S hasSizeLessThan(int)
              S hasSameSizeAs(Iterable<?>)
              S contains(E...)
              S containsOnly(E...)
              S containsExactly(E...)
              S containsExactlyInAnyOrder(E...)
              S containsAll(Iterable<E>)
              S containsExactlyElementsOf(Iterable<E>)
              S doesNotContain(E...)
              S doesNotContainNull()
              S doesNotHaveDuplicates()
              S startsWith(E...)
              S filteredOn(Predicate<E>)
              S allMatch(Predicate<E>)
              S allMatch(Predicate<E>, String)
              S anyMatch(Predicate<E>)
              S noneMatch(Predicate<E>)
              S allSatisfy(Consumer<E>)
              S anySatisfy(Consumer<E>)
              S noneSatisfy(Consumer<E>)
              S satisfiesOnlyOnce(Consumer<E>)
              S satisfiesExactly(Consumer<E>...)
              S satisfiesExactlyInAnyOrder(Consumer<E>...)
              <O> S zipSatisfy(Iterable<O>, BiConsumer<E, O>)
              S usingRecursiveFieldByFieldElementComparator()
              S usingRecursiveFieldByFieldElementComparatorIgnoringFields(String...)
              ObjectAssert<E> singleElement()
              ObjectAssert<E> first()
              ObjectAssert<E> last()
              ObjectAssert<E> element(int)
              <X> X singleElement(InstanceOfAssertFactory<Object, X>)
              <X> X first(InstanceOfAssertFactory<Object, X>)
              <V> ListAssert<V> extracting(Function<E, V>)
              ListAssert<Object> extracting(Function<E, Object>, Function<E, Object>, Function<E, Object>...)
              <V> ListAssert<V> map(Function<E, V>)
              <V> ListAssert<V> flatExtracting(Function<E, Collection<V>>)
              <V> ListAssert<V> flatMap(Function<E, Collection<V>>)

            org.assertj.core.api.IterableAssert<E> : AbstractIterableAssert<IterableAssert<E>, Iterable<E>, E>

            org.assertj.core.api.ListAssert<E> : AbstractIterableAssert<ListAssert<E>, List<E>, E>
              ListAssert<E> isSortedAccordingTo(Comparator<E>)

            org.assertj.core.api.OptionalAssert<V> : AbstractAssert<OptionalAssert<V>, Optional<V>>
              OptionalAssert<V> isPresent()
              OptionalAssert<V> isNotEmpty()
              OptionalAssert<V> contains(V)
              OptionalAssert<V> hasValue(V)
              OptionalAssert<V> hasValueSatisfying(Consumer<V>)
              ObjectAssert<V> get()
              <X> X get(InstanceOfAssertFactory<Object, X>)
              <W> OptionalAssert<W> map(Function<V, W>)

            org.assertj.core.api.MapAssert<K, V> : AbstractAssert<MapAssert<K, V>, Map<K, V>>
              MapAssert<K, V> isNotEmpty()
              MapAssert<K, V> hasSize(int)
              MapAssert<K, V> containsKey(K)
              MapAssert<K, V> containsKeys(K...)
              MapAssert<K, V> containsOnlyKeys(K...)
              MapAssert<K, V> containsEntry(K, V)
              MapAssert<K, V> allSatisfy(BiConsumer<K, V>)
              MapAssert<K, V> anySatisfy(BiConsumer<K, V>)
              MapAssert<K, V> hasEntrySatisfying(K, Consumer<V>)
              ObjectAssert<V> extractingByKey(K)

            org.assertj.core.api.InstanceOfAssertFactory<T, A>

            org.assertj.core.api.InstanceOfAssertFactories
              static <E> InstanceOfAssertFactory<Object, ObjectAssert<E>> type(Class<E>)
              static <E> InstanceOfAssertFactory<Object, ListAssert<E>> list(Class<E>)
              static <E> InstanceOfAssertFactory<Object, IterableAssert<E>> iterable(Class<E>)

            org.assertj.core.api.SoftAssertions
              void <init>()
              static void assertSoftly(Consumer<SoftAssertions>)
              void assertAll()
              <E> ObjectAssert<E> assertThat(E)
              <E> ObjectAssert<E> assertThatObject(E)
              <E> OptionalAssert<E> assertThat(Optional<E>)
              <E> ListAssert<E> assertThat(List<E>)
              <E> ListAssert<E> assertThat(Stream<E>)
              <E> IterableAssert<E> assertThat(Iterable<E>)
              <K, V> MapAssert<K, V> assertThat(Map<K, V>)
            """;

    static final String JUNIT =
            """
            org.junit.jupiter.api.Assertions
              static <T extends Throwable> T assertThrows(Class<T>, Executable)
              static <T extends Throwable> T assertThrows(Class<T>, Executable, String)
              static <T extends Throwable> T assertThrows(Class<T>, Executable, Supplier<String>)
              static <T extends Throwable> T assertThrowsExactly(Class<T>, Executable)
              static <T extends Throwable> T assertThrowsExactly(Class<T>, Executable, String)
              static <T extends Throwable> T assertThrowsExactly(Class<T>, Executable, Supplier<String>)
              static <T> T assertInstanceOf(Class<T>, Object)
              static <T> T assertInstanceOf(Class<T>, Object, String)
              static <T> T assertInstanceOf(Class<T>, Object, Supplier<String>)
              static void assertDoesNotThrow(Executable)
              static void assertDoesNotThrow(Executable, String)
              static void assertDoesNotThrow(Executable, Supplier<String>)
              static <T> T assertDoesNotThrow(ThrowingSupplier<T>)
              static <T> T assertDoesNotThrow(ThrowingSupplier<T>, String)
              static <T> T assertDoesNotThrow(ThrowingSupplier<T>, Supplier<String>)
              static void assertAll(Executable...)
              static void assertAll(String, Executable...)
              static void assertAll(Collection<Executable>)
              static void assertAll(String, Collection<Executable>)
              static void assertAll(Stream<Executable>)
              static void assertAll(String, Stream<Executable>)
              static void assertTimeout(Duration, Executable)
              static void assertTimeout(Duration, Executable, String)
              static void assertTimeout(Duration, Executable, Supplier<String>)
              static <T> T assertTimeout(Duration, ThrowingSupplier<T>)
              static <T> T assertTimeout(Duration, ThrowingSupplier<T>, String)
              static <T> T assertTimeout(Duration, ThrowingSupplier<T>, Supplier<String>)
              static void assertTimeoutPreemptively(Duration, Executable)
              static void assertTimeoutPreemptively(Duration, Executable, String)
              static void assertTimeoutPreemptively(Duration, Executable, Supplier<String>)
              static <T> T assertTimeoutPreemptively(Duration, ThrowingSupplier<T>)
              static <T> T assertTimeoutPreemptively(Duration, ThrowingSupplier<T>, String)
              static <T> T assertTimeoutPreemptively(Duration, ThrowingSupplier<T>, Supplier<String>)

            org.junit.jupiter.api.function.Executable
              abstract void execute()

            org.junit.jupiter.api.function.ThrowingSupplier<T>
              abstract T get()
            """;
}
