package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.LibrarySignatures;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.jspecify.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The public types of the JDK, read from the one that runs, and the types {@link LibrarySignatures}
 * writes down: a type when a question first names it, its methods when a question first calls one.
 * Only the signatures as text stay.
 */
final class LibraryTypes {

    private LibraryTypes() {}

    /** Where every library type is declared: its names are full names. */
    private static final FFile LIBRARY = libraryFile();

    private static final Map<String, FType> TYPES = new ConcurrentHashMap<>();

    /** Stands for a name that no type has. */
    private static final FType NONE = new FType();

    private static final Map<FType, Map<String, List<FMethod>>> METHODS = new ConcurrentHashMap<>();

    private static FFile libraryFile() {
        FFile file = new FFile("");
        file.library = true;
        return file;
    }

    /** The library type of that full name, a nested one dotted; null when none is known. */
    static @Nullable FType named(String fullName) {
        if (!fullName.startsWith("java.") && !LibrarySignatures.has(fullName)) {
            return null;
        }
        FType known = TYPES.computeIfAbsent(fullName, LibraryTypes::read);
        return known == NONE ? null : known;
    }

    private static FType read(String fullName) {
        if (LibrarySignatures.has(fullName)) {
            FType written = new FType();
            written.file = LIBRARY;
            written.isInterface = true;
            SignatureReader.type(fullName, written);
            return written;
        }
        Optional<Class<?>> found = loaded(fullName);
        return found.isEmpty() ? NONE : type(found.orElseThrow());
    }

    /** The methods of that name the library type itself declares; {@code <init>} constructs. */
    static List<FMethod> methods(FType type, String name) {
        return METHODS.computeIfAbsent(type, LibraryTypes::declared).getOrDefault(name, List.of());
    }

    /** Every method the library type itself declares. */
    static Stream<FMethod> methods(FType type) {
        return METHODS.computeIfAbsent(type, LibraryTypes::declared).values().stream()
                .flatMap(List::stream);
    }

    /** The written type of a public or protected field the library type itself declares. */
    static Optional<String> field(FType type, String name) {
        if (LibrarySignatures.has(type.fqn)) {
            return Optional.empty();
        }
        return loaded(type.fqn).stream()
                .flatMap(c -> Arrays.stream(c.getDeclaredFields()))
                .filter(f -> f.getName().equals(name) && inherited(f.getModifiers()))
                .map(Field::getGenericType)
                .map(LibraryTypes::written)
                .findFirst();
    }

    private static boolean inherited(int modifiers) {
        return (modifiers & (Modifier.PUBLIC | Modifier.PROTECTED)) != 0;
    }

    private static Optional<Class<?>> loaded(String fullName) {
        // a nested type's binary name has a dollar behind each type around it
        StringBuilder binary = new StringBuilder();
        boolean inType = false;
        for (String part : fullName.split("\\.")) {
            binary.append(binary.isEmpty() ? "" : inType ? "$" : ".").append(part);
            inType |= !part.isEmpty() && Character.isUpperCase(part.charAt(0));
        }
        if (!inType) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    Class.forName(binary.toString(), false, ClassLoader.getPlatformClassLoader()));
        } catch (ClassNotFoundException e) {
            return Optional.empty();
        }
    }

    private static FType type(Class<?> from) {
        FType t = new FType();
        t.simple = from.getSimpleName();
        t.fqn = from.getCanonicalName();
        t.file = LIBRARY;
        t.isInterface = from.isInterface();
        t.typeParams.putAll(variables(from.getTypeParameters()));
        Stream.concat(
                        Stream.ofNullable(from.getGenericSuperclass()),
                        Arrays.stream(from.getGenericInterfaces()))
                .map(LibraryTypes::written)
                .forEach(up -> {
                    String path = WrittenTypes.head(up);
                    t.supers.add(Names.simple(path));
                    t.superPaths.add(path);
                    t.superArgs.add(WrittenTypes.arguments(up));
                });
        return t;
    }

    private static Map<String, List<FMethod>> declared(FType type) {
        if (LibrarySignatures.has(type.fqn)) {
            return SignatureReader.methods(type);
        }
        Class<?> from = loaded(type.fqn).orElseThrow();
        return Stream.<Executable>concat(
                        Arrays.stream(from.getDeclaredConstructors()),
                        Arrays.stream(from.getDeclaredMethods()))
                .filter(m -> !m.isSynthetic())
                .filter(m -> inherited(m.getModifiers()))
                .map(m -> method(m, type))
                .collect(Collectors.groupingBy(m -> m.name));
    }

    private static FMethod method(Executable from, FType owner) {
        FMethod m = new FMethod();
        m.owner = owner;
        m.name = from instanceof Constructor ? "<init>" : from.getName();
        m.typeParams.putAll(variables(from.getTypeParameters()));
        m.varargs = from.isVarArgs();
        m.isStatic = Modifier.isStatic(from.getModifiers());
        m.isAbstract = Modifier.isAbstract(from.getModifiers());
        Type[] params = from.getGenericParameterTypes();
        for (int i = 0; i < params.length; i++) {
            String param = written(params[i]);
            if (m.varargs && i == params.length - 1) {
                param = param.substring(0, param.length() - 2);
            }
            m.params.add(WrittenTypes.head(param));
            m.paramArgs.add(WrittenTypes.arguments(param));
        }
        if (from instanceof Method method) {
            String ret = written(method.getGenericReturnType());
            m.ret = WrittenTypes.head(ret);
            m.retArgs = WrittenTypes.arguments(ret);
        }
        m.ctx = new Ctx(owner.file, owner, m);
        return m;
    }

    private static Map<String, List<String>> variables(TypeVariable<?>[] from) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (TypeVariable<?> v : from) {
            List<String> bounds = new ArrayList<>();
            for (Type bound : v.getBounds()) {
                bounds.add(written(bound));
            }
            out.put(v.getName(), bounds.isEmpty() ? null : bounds);
        }
        return out;
    }

    /** A type as a source would write it, in full names; a bounded wildcard is its bound. */
    private static String written(Type type) {
        return switch (type) {
            case Class<?> c -> c.getCanonicalName();
            case GenericArrayType a -> written(a.getGenericComponentType()) + "[]";
            case WildcardType w -> {
                Type bound =
                        w.getLowerBounds().length > 0
                                ? w.getLowerBounds()[0]
                                : w.getUpperBounds()[0];
                yield Object.class.equals(bound) ? "?" : written(bound);
            }
            case ParameterizedType p -> {
                List<String> args = new ArrayList<>();
                for (Type arg : p.getActualTypeArguments()) {
                    args.add(written(arg));
                }
                yield written(p.getRawType()) + "<" + String.join(",", args) + ">";
            }
            default -> type.getTypeName();
        };
    }
}
