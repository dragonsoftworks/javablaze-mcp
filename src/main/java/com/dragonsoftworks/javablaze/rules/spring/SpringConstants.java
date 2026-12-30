package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** String constants of one file, resolved in the scope of the type that names them. */
final class SpringConstants {
    private final List<TypeDeclaration> types;
    private final Map<String, SpringRules.TypeFacts> ctx;
    private final List<StaticImport> imports;
    final Map<TypeDeclaration, Map<String, String>> own = new HashMap<>();
    final Set<String> staticTypes = new HashSet<>();

    private record StaticImport(String type, String member) {}

    SpringConstants(
            CompilationUnitDeclaration cu,
            List<TypeDeclaration> types,
            Map<String, SpringRules.TypeFacts> ctx) {
        this.types = types;
        this.ctx = ctx;
        this.imports = imports(cu);
    }

    /** Resolves own constants in passes until a constant built from another settles. */
    void resolveAll(char[] src) {
        for (int pass = 0; pass < 16; pass++) {
            boolean changed = false;
            for (TypeDeclaration td : types) {
                Map<String, String> fresh = Literals.consts(td, src, name -> resolve(td, name));
                if (!fresh.equals(own.get(td))) {
                    own.put(td, fresh);
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }
    }

    boolean pending(TypeDeclaration td, char[] src) {
        return Literals.pending(td, src, name -> resolve(td, name));
    }

    String resolve(TypeDeclaration td, String name) {
        if (name.indexOf('.') >= 0) {
            return qualified(name);
        }
        String value = inHierarchy(td, name, new HashSet<>(), new HashSet<>(), true);
        if (value != null) {
            return value;
        }
        String single = staticValue(name, false);
        return single != null ? single : staticValue(name, true);
    }

    private String staticValue(String name, boolean demand) {
        for (StaticImport imp : imports) {
            boolean onDemand = imp.member() == null;
            if (onDemand == demand && (onDemand || imp.member().equals(name))) {
                String value = qualified(imp.type() + "." + name);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    /**
     * The type itself, its supertypes, then the enclosing types, each before the next. Own
     * constants win over inherited ones.
     */
    private String inHierarchy(
            TypeDeclaration td,
            String name,
            Set<TypeDeclaration> seenTypes,
            Set<String> seenCtx,
            boolean enclosing) {
        for (TypeDeclaration t = td; t != null; t = enclosing ? t.enclosingType : null) {
            String value = inType(t, name, seenTypes, seenCtx);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String inType(
            TypeDeclaration td, String name, Set<TypeDeclaration> seenTypes, Set<String> seenCtx) {
        if (!seenTypes.add(td)) {
            return null;
        }
        Map<String, String> declared = own.get(td);
        if (declared != null && declared.containsKey(name)) {
            return declared.get(name);
        }
        for (String sup : supers(td)) {
            TypeDeclaration same = sameFileType(sup);
            String value =
                    same == null
                            ? inContext(sup, name, seenCtx)
                            : inType(same, name, seenTypes, seenCtx);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String inContext(String type, String name, Set<String> seen) {
        if (!seen.add(type)) {
            return null;
        }
        SpringRules.TypeFacts facts = ctx.get(type);
        if (facts == null) {
            return null;
        }
        if (facts.consts().containsKey(name)) {
            return facts.consts().get(name);
        }
        for (String sup : facts.supers()) {
            String value = inContext(sup, name, seen);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String qualified(String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return null;
        }
        String type = name.substring(0, dot);
        String member = name.substring(dot + 1);
        TypeDeclaration same = sameFileType(type);
        String value =
                same == null
                        ? inContext(type, member, new HashSet<>())
                        : inType(same, member, new HashSet<>(), new HashSet<>());
        if (value != null) {
            return value;
        }
        String simple = type.substring(type.lastIndexOf('.') + 1);
        return inContext(simple, member, new HashSet<>());
    }

    private TypeDeclaration sameFileType(String name) {
        TypeDeclaration found = null;
        for (TypeDeclaration td : types) {
            if (td.name == null || td.name.length == 0) {
                continue;
            }
            String simple = new String(td.name);
            if (!name.equals(simple) && !name.equals(ownerName(td))) {
                continue;
            }
            if (found != null && found != td) {
                return null;
            }
            found = td;
        }
        return found;
    }

    private List<StaticImport> imports(CompilationUnitDeclaration cu) {
        List<StaticImport> refs = new ArrayList<>();
        if (cu.imports == null) {
            return refs;
        }
        for (ImportReference imp : cu.imports) {
            if (!imp.isStatic() || imp.tokens == null || imp.tokens.length == 0) {
                continue;
            }
            int n = imp.tokens.length;
            if (onDemand(imp)) {
                char[] last = imp.tokens[n - 1];
                int typeAt = n - 1;
                if (last.length == 1 && last[0] == '*' && n >= 2) {
                    typeAt = n - 2;
                }
                String type = new String(imp.tokens[typeAt]);
                staticTypes.add(type);
                refs.add(new StaticImport(type, null));
            } else if (n >= 2) {
                String type = new String(imp.tokens[n - 2]);
                String member = new String(imp.tokens[n - 1]);
                staticTypes.add(type);
                refs.add(new StaticImport(type, member));
            }
        }
        return refs;
    }

    private static boolean onDemand(ImportReference imp) {
        return (imp.bits & ASTNode.OnDemand) != 0;
    }

    private static List<String> supers(TypeDeclaration td) {
        List<String> out = new ArrayList<>();
        if (td.superclass != null) {
            out.add(Names.typeName(td.superclass));
        }
        if (td.superInterfaces != null) {
            for (TypeReference t : td.superInterfaces) {
                out.add(Names.typeName(t));
            }
        }
        out.removeIf(Objects::isNull);
        return out;
    }

    private static String ownerName(TypeDeclaration td) {
        StringBuilder b = new StringBuilder(new String(td.name));
        for (TypeDeclaration t = td.enclosingType; t != null; t = t.enclosingType) {
            b.insert(0, new String(t.name) + ".");
        }
        return b.toString();
    }
}
