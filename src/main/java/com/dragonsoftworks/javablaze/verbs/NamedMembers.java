package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.verbs.Lookup.Member;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * What a {@code Type.member} target names: a member the type declares, else one it inherits, else
 * one of the types nested in it.
 */
final class NamedMembers {

    private final ReceiverTyping typing;
    private final FullParams full;
    private final BiPredicate<List<FType>, TargetText> onLibrary;

    /** {@code onLibrary}: whether the name is a library method called on one of the types. */
    NamedMembers(
            SourceIndex index,
            ReceiverTyping typing,
            BiPredicate<List<FType>, TargetText> onLibrary) {
        this.full = new FullParams(index);
        this.typing = typing;
        this.onLibrary = onLibrary;
    }

    /** The methods a target names, on the types the function gives for its owner. */
    List<FMethod> methods(String target, Function<String, List<FType>> types) {
        TargetText t = TargetText.split(target);
        List<FMethod> out = new ArrayList<>();
        if (t != null) {
            for (FType type : types.apply(t.owner())) {
                addDeclared(out, type, t);
                addInherited(out, type, t);
            }
        }
        if (out.isEmpty()) {
            TargetText c = TargetText.constructor(target);
            if (c != null) {
                for (FType type : types.apply(c.owner())) {
                    addNamed(out, type, c);
                }
            }
        }
        if (out.isEmpty() && t != null) {
            for (FType nested : nestedOwners(t, types)) {
                addNamed(out, nested, t);
            }
        }
        return out;
    }

    /**
     * For a name no owner type has, inherited or not: the types nested in the owners, at any depth,
     * that declare it; a generated type is in no source and stays out. None for a constructor,
     * which is its own type's alone, and when the name stands for a type or a library call.
     */
    private List<FType> nestedOwners(TargetText t, Function<String, List<FType>> types) {
        List<FType> owners = types.apply(t.owner());
        if (t.member().equals("<init>")
                || owners.isEmpty()
                || !types.apply(t.owner() + "." + t.member()).isEmpty()) {
            return List.of();
        }
        if (owners.stream().anyMatch(o -> has(o, t.member())) || onLibrary.test(owners, t)) {
            return List.of();
        }
        return owners.stream()
                .flatMap(o -> o.file.types.stream().filter(n -> isNestedIn(n, o)))
                .distinct()
                .filter(n -> n.member(t.member()) != null || declares(n, t))
                .toList();
    }

    private boolean has(FType type, String name) {
        TargetText bare = new TargetText("", name, null);
        List<FMethod> methods = new ArrayList<>();
        addDeclared(methods, type, bare);
        addInherited(methods, type, bare);
        return !methods.isEmpty()
                || typing.ancestry(type).stream().anyMatch(a -> a.member(name) != null);
    }

    private static boolean isNestedIn(FType nested, FType outer) {
        if (nested.local || nested.synthetic) {
            return false;
        }
        for (FType o = nested.outer; o != null; o = o.outer) {
            if (o == outer) {
                return true;
            }
        }
        return false;
    }

    /**
     * The members a {@code Type.NAME} target names, on the types the function gives for its owner.
     */
    List<Member> members(String target, Function<String, List<FType>> types) {
        TargetText t = TargetText.split(target);
        if (t == null || t.sig() != null) {
            return List.of();
        }
        List<Member> out =
                types.apply(t.owner()).stream()
                        .flatMap(type -> member(type, t.member()).stream())
                        .toList();
        return out.isEmpty()
                ? nestedOwners(t, types).stream()
                        .flatMap(nested -> member(nested, t.member()).stream())
                        .toList()
                : out;
    }

    /** The type's member of the name, or that of the nearest supertype that has it. */
    private Optional<Member> member(FType type, String name) {
        return Stream.concat(Stream.of(type), typing.ancestry(type).stream().skip(1))
                .filter(owner -> owner.member(name) != null)
                .findFirst()
                .map(owner -> new Member(owner, owner.member(name)));
    }

    /** The types a target names that only inherit its method. */
    List<FType> inheritingOwners(String target, Function<String, List<FType>> types) {
        TargetText t = TargetText.split(target);
        if (t == null) {
            return List.of();
        }
        return types.apply(t.owner()).stream()
                .filter(ty -> !declares(ty, t) && ancestorDeclares(ty, t))
                .toList();
    }

    /**
     * The type's methods of the target's name; anonymous classes answer under the named type only
     * when it declares no such method itself.
     */
    private void addDeclared(List<FMethod> out, FType type, TargetText t) {
        int before = out.size();
        addNamed(out, type, t);
        if (out.size() > before) {
            return;
        }
        for (FType anon : type.file.types) {
            if (anon.simple.startsWith("<anon") && Lookup.enclosingNamed(anon) == type) {
                addNamed(out, anon, t);
            }
        }
    }

    /** The type declares no such method: the nearest supertype that does answers. */
    private void addInherited(List<FMethod> out, FType type, TargetText t) {
        if (declares(type, t)) {
            return;
        }
        List<FType> up = typing.ancestry(type);
        for (FType a : up.subList(1, up.size())) {
            addNamed(out, a, t);
            if (declares(a, t)) {
                return;
            }
        }
    }

    private boolean ancestorDeclares(FType type, TargetText t) {
        List<FType> up = typing.ancestry(type);
        return up.subList(1, up.size()).stream().anyMatch(a -> declares(a, t));
    }

    private boolean declares(FType type, TargetText t) {
        List<FMethod> own = new ArrayList<>();
        addNamed(own, type, t);
        return !own.isEmpty();
    }

    private void addNamed(List<FMethod> out, FType type, TargetText t) {
        List<FMethod> named = type.methods.stream().filter(m -> m.name.equals(t.member())).toList();
        if (t.sig() == null) {
            out.addAll(named);
            return;
        }
        List<FMethod> same = named.stream().filter(m -> written(m, t.sig())).toList();
        // types written with their package match only where no method is written as asked
        out.addAll(
                same.isEmpty() ? named.stream().filter(m -> full.are(m, t.sig())).toList() : same);
    }

    /**
     * Whether the signature is the method's; its varargs type may be written {@code T[]} or {@code
     * T...}.
     */
    private static boolean written(FMethod m, String sig) {
        return FMethod.signatureOf(m.params).equals(FMethod.signatureParam(sig));
    }
}
