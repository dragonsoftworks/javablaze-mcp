package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.rules.support.Literals;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** String constants of a file, resolved in the scope of the type that names them. */
final class SpringConstants {
    private final FFile file;
    private final List<TypeDeclaration> types;
    private final Map<String, SpringRules.TypeFacts> ctx;
    private final List<StaticImport> imports;
    private final Map<TypeDeclaration, List<String>> supers = new HashMap<>();
    final Map<TypeDeclaration, Map<String, String>> own = new HashMap<>();
    final Set<String> staticTypes = new HashSet<>();

    private record StaticImport(String type, String member) {}

    SpringConstants(
            CompilationUnitDeclaration cu,
            FFile file,
            List<TypeDeclaration> types,
            Map<String, SpringRules.TypeFacts> ctx) {
        this.file = file;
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

    String fqn(TypeDeclaration td) {
        String owner = SpringRules.ownerName(td);
        return file.pkg.isEmpty() ? owner : file.pkg + "." + owner;
    }

    List<String> superFqns(TypeDeclaration td) {
        return supers.computeIfAbsent(
                td,
                k -> {
                    List<String> out = new ArrayList<>();
                    for (String sup : SpringRules.supersOf(td)) {
                        String fqn = qualifyType(td, sup);
                        if (fqn != null) {
                            out.add(fqn);
                        }
                    }
                    return out;
                });
    }

    String resolve(TypeDeclaration td, String name) {
        if (name.indexOf('.') >= 0) {
            return qualified(td, name);
        }
        String value = inScope(td, name);
        if (value != null) {
            return value;
        }
        String single = staticValue(td, name, false);
        return single != null ? single : staticValue(td, name, true);
    }

    private String staticValue(TypeDeclaration td, String name, boolean demand) {
        for (StaticImport imp : imports) {
            boolean onDemand = imp.member() == null;
            if (onDemand == demand && (onDemand || imp.member().equals(name))) {
                String value = valueOnType(td, imp.type(), name);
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
    private String inScope(TypeDeclaration td, String name) {
        Set<TypeDeclaration> seenTypes = new HashSet<>();
        Set<String> seenCtx = new HashSet<>();
        for (TypeDeclaration t = td; t != null; t = t.enclosingType) {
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
        for (String sup : superFqns(td)) {
            TypeDeclaration same = sameFileType(td, sup);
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

    private String qualified(TypeDeclaration td, String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return null;
        }
        String type = qualifyType(td, name.substring(0, dot));
        return type == null ? null : valueOnType(td, type, name.substring(dot + 1));
    }

    private String valueOnType(TypeDeclaration td, String type, String member) {
        TypeDeclaration same = sameFileType(td, type);
        return same == null
                ? inContext(type, member, new HashSet<>())
                : inType(same, member, new HashSet<>(), new HashSet<>());
    }

    private String qualifyType(TypeDeclaration scope, String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        TypeDeclaration same = sameFileType(scope, name);
        if (same != null) {
            return fqn(same);
        }
        if (name.indexOf('.') < 0) {
            return simpleTypeFqn(scope, name);
        }
        if (ctx.containsKey(name) || Character.isLowerCase(name.charAt(0))) {
            return name;
        }
        int dot = name.indexOf('.');
        String head = simpleTypeFqn(scope, name.substring(0, dot));
        return head == null ? name : head + name.substring(dot);
    }

    private String simpleTypeFqn(TypeDeclaration scope, String name) {
        TypeDeclaration same = sameFileType(scope, name);
        if (same != null) {
            return fqn(same);
        }
        String imported = file.single.get(name);
        if (imported != null) {
            return imported;
        }
        String inPackage = file.pkg.isEmpty() ? name : file.pkg + "." + name;
        if (ctx.containsKey(inPackage)) {
            return inPackage;
        }
        List<String> demand = new ArrayList<>();
        for (String pkg : file.demand) {
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            String candidate = pkg + "." + name;
            if (ctx.containsKey(candidate)) {
                demand.add(candidate);
            }
        }
        return demand.size() == 1 ? demand.get(0) : inPackage;
    }

    private TypeDeclaration sameFileType(TypeDeclaration scope, String name) {
        TypeDeclaration near = name.indexOf('.') < 0 ? nestedInScope(scope, name) : null;
        return near != null ? near : uniqueSameFile(name);
    }

    private TypeDeclaration nestedInScope(TypeDeclaration scope, String name) {
        for (TypeDeclaration t = scope; t != null; t = t.enclosingType) {
            for (TypeDeclaration x : types) {
                if (x.enclosingType == t && x.name != null && name.equals(new String(x.name))) {
                    return x;
                }
            }
        }
        return null;
    }

    private TypeDeclaration uniqueSameFile(String name) {
        TypeDeclaration found = null;
        for (TypeDeclaration td : types) {
            if (td.name == null || td.name.length == 0 || !matchesType(td, name)) {
                continue;
            }
            if (found != null && found != td) {
                return null;
            }
            found = td;
        }
        return found;
    }

    private boolean matchesType(TypeDeclaration td, String name) {
        return name.equals(new String(td.name))
                || name.equals(SpringRules.ownerName(td))
                || name.equals(fqn(td));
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
            boolean onDemand = onDemand(imp);
            if (onDemand && "*".equals(new String(imp.tokens[n - 1]))) {
                n--;
            }
            if (onDemand) {
                if (n < 1) {
                    continue;
                }
                String type = join(imp.tokens, 0, n);
                staticTypes.add(type);
                refs.add(new StaticImport(type, null));
            } else if (n >= 2) {
                String type = join(imp.tokens, 0, n - 1);
                String member = new String(imp.tokens[n - 1]);
                staticTypes.add(type);
                refs.add(new StaticImport(type, member));
            }
        }
        return refs;
    }

    private static String join(char[][] tokens, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (b.length() > 0) {
                b.append('.');
            }
            b.append(tokens[i]);
        }
        return b.toString();
    }

    private static boolean onDemand(ImportReference imp) {
        return (imp.bits & ASTNode.OnDemand) != 0;
    }
}
