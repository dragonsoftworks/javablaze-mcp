package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FMethod.Returned;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Component;
import com.dragonsoftworks.javablaze.model.TExpr.Element;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;
import com.dragonsoftworks.javablaze.rules.support.TypeVisitor;

import org.eclipse.jdt.internal.compiler.CompilationResult;
import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ArrayQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ArrayTypeReference;
import org.eclipse.jdt.internal.compiler.ast.Assignment;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.CaseStatement;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ExplicitConstructorCall;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.ForStatement;
import org.eclipse.jdt.internal.compiler.ast.ForeachStatement;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.LocalDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedSingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedAllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.RecordPattern;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.ReturnStatement;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.SwitchExpression;
import org.eclipse.jdt.internal.compiler.ast.SwitchStatement;
import org.eclipse.jdt.internal.compiler.ast.TryStatement;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypePattern;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.MethodScope;
import org.eclipse.jdt.internal.compiler.parser.Parser;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Reads one file: walks its syntax tree, keeps the scopes, and hands each node to its reader. */
final class Extractor extends TypeVisitor {
    private final Cursor cursor;
    private final DeclarationReader declarations;
    private final ExpressionReader expressions;
    private final CallSites calls;
    private final NameUses names;

    private Extractor(Cursor cursor) {
        this.cursor = Objects.requireNonNull(cursor);
        this.declarations = new DeclarationReader(cursor);
        this.expressions = new ExpressionReader(cursor);
        this.calls = new CallSites(cursor, expressions);
        this.names = new NameUses(cursor, expressions);
    }

    /** One file's source as parsed, with the positions where its lines end. */
    record Unit(CompilationUnitDeclaration tree, char[] chars, int[] lineEnds) {}

    static Unit parse(Parser parser, String path, String source) {
        char[] chars = source.toCharArray();
        CompilationUnit unit = new CompilationUnit(chars, path, "UTF-8");
        CompilationResult result = new CompilationResult(unit, 0, 1, 100);
        CompilationUnitDeclaration tree = parser.parse(unit, result);
        int[] ends = result.lineSeparatorPositions;
        return new Unit(tree, chars, ends == null ? new int[0] : ends);
    }

    /** Parses one file with the JDT compiler parser (no bindings) and extracts its rows. */
    static SourceIndex.Parsed extract(
            Parser parser, String path, String source, Endpoint endpoint) {
        Unit unit = parse(parser, path, source);
        CompilationUnitDeclaration cu = unit.tree();
        FFile file = new FFile(path);
        file.test = Sources.isTest(path);
        if (cu.currentPackage != null) {
            file.pkg = join(cu.currentPackage.tokens);
        }
        readImports(file, cu.imports);
        Extractor ex = new Extractor(new Cursor(file, unit.lineEnds(), unit.chars()));
        cu.traverse(ex, cu.scope);
        String slashed = path.replace('\\', '/');
        return new SourceIndex.Parsed(
                file,
                ex.calls.sites,
                ex.names.types,
                ex.names.members,
                SpringRules.extract(
                        cu, file, slashed, unit.chars(), ex.cursor::line, Map.of(), endpoint),
                ex.calls.argValues,
                ex.cursor.constDefs,
                ex.cursor.localDefs,
                ex.cursor.written,
                ex.cursor.returnDefs);
    }

    private static void readImports(FFile file, ImportReference[] imports) {
        if (imports == null) {
            return;
        }
        for (ImportReference imp : imports) {
            addImport(file, join(imp.tokens), imp.isStatic(), (imp.bits & ASTNode.OnDemand) != 0);
        }
    }

    private static void addImport(FFile file, String name, boolean isStatic, boolean star) {
        file.restAssured |= name.startsWith("io.restassured");
        if (!isStatic) {
            if (star) {
                file.demand.add(name);
            } else {
                file.single.put(Names.simple(name), name);
            }
            return;
        }
        if (star) {
            file.staticDemand.add(name);
            return;
        }
        String owner = name.substring(0, Math.max(0, name.lastIndexOf('.')));
        file.staticSingles
                .computeIfAbsent(Names.simple(name), k -> new LinkedHashSet<>())
                .add(owner);
    }

    static String join(char[][] tokens) {
        StringBuilder b = new StringBuilder();
        for (char[] t : tokens) {
            if (b.length() > 0) {
                b.append('.');
            }
            b.append(t);
        }
        return b.toString();
    }

    @Override
    protected boolean enterType(TypeDeclaration td) {
        declarations.enterType(td);
        FType type = cursor.ctx().type;
        // a default constructor and those Lombok writes
        for (FMethod m : type.methods) {
            if (m.implicit) {
                calls.implicitSuper(type, m.ctx, m.line);
            }
        }
        return true;
    }

    @Override
    protected void exitType() {
        cursor.exitType();
    }

    @Override
    public boolean visit(MethodDeclaration md, ClassScope s) {
        declarations.enterMethod(md);
        TExpr wanted =
                md.returnType == null
                        ? new Unknown()
                        : ExpressionReader.declaredOrArray(md.returnType);
        FMethod m = cursor.ctx().method;
        captureReturn(m, md);
        MapStructExpressions.add(cursor.file, m, calls.sites, names.members);
        boolean bean = m != null && m.annotations.contains(SpringRules.BEAN);
        returned.push(new Body(wanted, bean ? m : null));
        return true;
    }

    /** Keeps the expression of a method whose body is just one return. */
    private void captureReturn(@Nullable FMethod method, MethodDeclaration md) {
        if (method == null
                || md.statements == null
                || md.statements.length != 1
                || !(md.statements[0] instanceof ReturnStatement ret)
                || ret.expression == null) {
            return;
        }
        cursor.returnDefs.put(method, ArgExpr.of(ret.expression, cursor.src));
    }

    /** What the methods and lambdas around the walk give back, the innermost first. */
    private final Deque<Body> returned = new ArrayDeque<>();

    /** The type a body has to give back, and the {@code @Bean} method whose own body it is. */
    private record Body(TExpr wanted, @Nullable FMethod bean) {}

    @Override
    public boolean visit(ReturnStatement r, BlockScope s) {
        Body body = returned.peek();
        if (body != null) {
            calls.want(r.expression, body.wanted());
            if (body.bean() != null && r.expression != null) {
                body.bean()
                        .returned
                        .add(new Returned(expressions.read(r.expression), cursor.ctx()));
            }
        }
        return true;
    }

    @Override
    public boolean visit(CastExpression c, BlockScope s) {
        calls.want(c.expression, ExpressionReader.declaredOrArray(c.type));
        return true;
    }

    @Override
    public void endVisit(MethodDeclaration md, ClassScope s) {
        returned.pop();
        cursor.exitContext();
    }

    @Override
    public boolean visit(ConstructorDeclaration md, ClassScope s) {
        declarations.enterMethod(md);
        boolean superCall = md.constructorCall == null || md.constructorCall.isImplicitSuper();
        // the parser's own default constructor is the implicit one of the type
        if (superCall && !md.isDefaultConstructor()) {
            calls.implicitSuper(cursor.ctx().type, cursor.ctx(), cursor.line(md.sourceStart));
        }
        return true;
    }

    @Override
    public void endVisit(ConstructorDeclaration md, ClassScope s) {
        cursor.exitContext();
    }

    /** Ends of the open scopes: a name declared now is visible to the innermost one's end. */
    final List<Integer> scopeEnds = new ArrayList<>();

    final Set<Argument> catchArgs = Collections.newSetFromMap(new IdentityHashMap<>());
    final Set<Argument> lambdaArgs = Collections.newSetFromMap(new IdentityHashMap<>());

    void local(String name, TExpr type, int from) {
        int end = scopeEnds.isEmpty() ? Integer.MAX_VALUE : scopeEnds.get(scopeEnds.size() - 1);
        if (!openCaseEnds.isEmpty()) {
            end = Math.min(end, openCaseEnds.peek());
        }
        cursor.ctx().declare(name, type, from, end);
    }

    boolean open(ASTNode n) {
        scopeEnds.add(n.sourceEnd);
        return true;
    }

    void close() {
        scopeEnds.remove(scopeEnds.size() - 1);
    }

    @Override
    public boolean visit(Block b, BlockScope s) {
        return open(b);
    }

    @Override
    public void endVisit(Block b, BlockScope s) {
        close();
    }

    @Override
    public boolean visit(LambdaExpression l, BlockScope s) {
        boolean opened = open(l);
        returned.push(new Body(new Unknown(), null));
        TExpr wanted = calls.wanted(l);
        if (wanted != null && l.arguments() != null) {
            for (int i = 0; i < l.arguments().length; i++) {
                Argument a = l.arguments()[i];
                if (a.type == null) {
                    lambdaArgs.add(a);
                    local(new String(a.name), new LambdaParam(wanted, i), a.sourceStart);
                }
            }
        }
        return opened;
    }

    @Override
    public void endVisit(LambdaExpression l, BlockScope s) {
        returned.pop();
        close();
    }

    @Override
    public boolean visit(ForStatement f, BlockScope s) {
        return open(f);
    }

    @Override
    public void endVisit(ForStatement f, BlockScope s) {
        close();
    }

    @Override
    public boolean visit(ForeachStatement f, BlockScope s) {
        eachOf.put(f.elementVariable, f.collection);
        TExpr over = expressions.read(f.collection);
        calls.implicitCall("iterator", over, cursor.ctx(), cursor.line(f.collection.sourceStart));
        return open(f);
    }

    @Override
    public void endVisit(ForeachStatement f, BlockScope s) {
        close();
    }

    private final Map<CaseStatement, Integer> caseBodyEnds = new IdentityHashMap<>();
    private final Deque<Integer> openCaseEnds = new ArrayDeque<>();

    @Override
    public boolean visit(SwitchStatement f, BlockScope s) {
        caseNames(f);
        caseBodies(f);
        return open(f);
    }

    @Override
    public boolean visit(SwitchExpression f, BlockScope s) {
        caseNames(f);
        caseBodies(f);
        return open(f);
    }

    @Override
    public void endVisit(SwitchExpression f, BlockScope s) {
        close();
    }

    /** A case's binding runs to the end of that case's body, before the next case label. */
    private void caseBodies(SwitchStatement f) {
        if (f.statements == null) {
            return;
        }
        for (int i = 0; i < f.statements.length; i++) {
            if (!(f.statements[i] instanceof CaseStatement c)) {
                continue;
            }
            int end = c.sourceEnd;
            for (int j = i + 1; j < f.statements.length; j++) {
                if (f.statements[j] instanceof CaseStatement) {
                    break;
                }
                end = f.statements[j].sourceEnd;
            }
            caseBodyEnds.put(c, end);
        }
    }

    @Override
    public boolean visit(CaseStatement c, BlockScope s) {
        openCaseEnds.push(caseBodyEnds.getOrDefault(c, c.sourceEnd));
        return true;
    }

    @Override
    public void endVisit(CaseStatement c, BlockScope s) {
        openCaseEnds.pop();
    }

    /** A bare case label names a member of the selector's type: remember it with that owner. */
    private void caseNames(SwitchStatement f) {
        if (f.statements == null) {
            return;
        }
        for (var st : f.statements) {
            if (st instanceof CaseStatement c && c.constantExpressions != null) {
                for (Expression e : c.constantExpressions) {
                    if (e instanceof SingleNameReference n) {
                        names.caseLabel(n, f.expression);
                    }
                }
            }
        }
    }

    @Override
    public void endVisit(SwitchStatement f, BlockScope s) {
        close();
    }

    @Override
    public boolean visit(TryStatement t, BlockScope s) {
        tryResources(t);
        if (t.catchArguments != null) {
            for (int i = 0; i < t.catchArguments.length; i++) {
                Argument a = t.catchArguments[i];
                catchArgs.add(a);
                TExpr ty = a.type == null ? new Unknown() : ExpressionReader.declared(a.type);
                cursor.ctx()
                        .declare(new String(a.name), ty, a.sourceStart, t.catchBlocks[i].sourceEnd);
            }
        }
        return open(t);
    }

    /** Each resource of a try-with-resources is closed when it ends. */
    private void tryResources(TryStatement t) {
        if (t.resources == null) {
            return;
        }
        int line = cursor.line(t.sourceStart);
        for (Object entry : t.resources) {
            Expression value =
                    entry instanceof LocalDeclaration ld
                            ? ld.initialization
                            : entry instanceof Expression e ? e : null;
            calls.implicitCall("close", expressions.read(value), cursor.ctx(), line);
        }
    }

    @Override
    public void endVisit(TryStatement t, BlockScope s) {
        close();
    }

    @Override
    public boolean visit(LocalDeclaration ld, BlockScope s) {
        String t = Names.typeName(ld.type);
        Expression over = eachOf.get(ld);
        TExpr te;
        if (ld.type == null) {
            te = new Unknown();
        } else if (ld.type.dimensions() > 0) {
            te = ExpressionReader.declaredOrArray(ld.type);
        } else if ("var".equals(t)) {
            // nothing is expected of its initializer: that gives the type
            te =
                    over == null
                            ? componentOf.getOrDefault(ld, expressions.read(ld.initialization))
                            : new Element(expressions.read(over));
        } else {
            te = ExpressionReader.declared(ld.type);
        }
        if (!"var".equals(t)) {
            calls.want(ld.initialization, te);
        }
        // a loop variable is in scope from the body on, not in what the loop goes over
        local(new String(ld.name), te, over == null ? ld.sourceStart : over.sourceEnd + 1);
        RequestBases.captureLocal(cursor, ld);
        return true;
    }

    @Override
    public boolean visit(Argument a, BlockScope s) {
        if (catchArgs.contains(a) || lambdaArgs.contains(a)) {
            return true;
        }
        if (a.type == null) {
            local(new String(a.name), new Unknown(), a.sourceStart);
        } else {
            local(new String(a.name), ExpressionReader.declaredOrArray(a.type), a.sourceStart);
        }
        return true;
    }

    /** The component each variable of a record pattern takes. */
    private final Map<LocalDeclaration, TExpr> componentOf = new IdentityHashMap<>();

    @Override
    public boolean visit(RecordPattern r, BlockScope s) {
        TExpr type = ExpressionReader.declared(r.type);
        String written = Names.typePath(r.type);
        calls.recordPattern(
                new TExpr.Named(written), r.patterns.length, cursor.line(r.sourceStart));
        for (int i = 0; i < r.patterns.length; i++) {
            if (r.patterns[i] instanceof TypePattern p && p.local != null) {
                componentOf.put(p.local, new Component(type, i));
            }
        }
        return true;
    }

    /** What a for-each goes over, by its variable. */
    private final Map<LocalDeclaration, Expression> eachOf = new IdentityHashMap<>();

    @Override
    public boolean visit(AllocationExpression a, BlockScope s) {
        allocated(a);
        return true;
    }

    private void allocated(AllocationExpression a) {
        if (cursor.inside()) {
            calls.allocation(a);
        }
    }

    /** One with a class body, an enum constant's too, or created from an outer instance. */
    @Override
    public boolean visit(QualifiedAllocationExpression a, BlockScope s) {
        allocated(a);
        return true;
    }

    @Override
    public boolean visit(ExplicitConstructorCall c, BlockScope s) {
        if (!c.isImplicitSuper()) {
            calls.constructorCall(c);
        }
        return true;
    }

    @Override
    public boolean visit(MessageSend ms, BlockScope s) {
        calls.messageSend(ms);
        declarations.stringCall(ms);
        return true;
    }

    /**
     * Keeps what a test writes to {@code RestAssured.basePath}, among the constants of the class.
     */
    @Override
    public boolean visit(Assignment a, BlockScope s) {
        calls.want(a.expression, expressions.read(a.lhs));
        InjectedFields.assigned(cursor.ctx().method, a);
        if (cursor.file.test
                && a.lhs instanceof QualifiedNameReference q
                && RequestRules.BASE_PATH.equals(join(q.tokens))
                && !"".equals(Literals.literal(a.expression, cursor.src))) {
            cursor.constDefs
                    .computeIfAbsent(
                            cursor.types.get(cursor.types.size() - 1), k -> new HashMap<>())
                    .putIfAbsent(RequestRules.BASE_PATH, ArgExpr.of(a.expression, cursor.src));
        }
        RequestBases.captureAssignment(cursor, a);
        return true;
    }

    @Override
    public boolean visit(ReferenceExpression re, BlockScope s) {
        calls.methodReference(re);
        return true;
    }

    @Override
    public boolean visit(SingleTypeReference tr, BlockScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(SingleTypeReference tr, ClassScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(QualifiedTypeReference tr, BlockScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(QualifiedTypeReference tr, ClassScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ParameterizedSingleTypeReference tr, BlockScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ParameterizedSingleTypeReference tr, ClassScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ParameterizedQualifiedTypeReference tr, BlockScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ParameterizedQualifiedTypeReference tr, ClassScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ArrayTypeReference tr, BlockScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ArrayTypeReference tr, ClassScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ArrayQualifiedTypeReference tr, BlockScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(ArrayQualifiedTypeReference tr, ClassScope s) {
        names.type(tr);
        return true;
    }

    @Override
    public boolean visit(SingleNameReference n, BlockScope s) {
        names.single(n);
        return true;
    }

    @Override
    public boolean visit(SingleNameReference n, ClassScope s) {
        names.single(n);
        return true;
    }

    @Override
    public boolean visit(QualifiedNameReference q, BlockScope s) {
        names.qualified(q);
        return true;
    }

    @Override
    public boolean visit(QualifiedNameReference q, ClassScope s) {
        names.qualified(q);
        return true;
    }

    @Override
    public boolean visit(FieldReference f, BlockScope s) {
        names.field(f);
        return true;
    }

    @Override
    public boolean visit(FieldReference f, ClassScope s) {
        names.field(f);
        return true;
    }

    @Override
    public boolean visit(FieldDeclaration fd, MethodScope s) {
        if (fd.type != null) {
            calls.want(fd.initialization, ExpressionReader.declaredOrArray(fd.type));
        }
        RequestBases.captureField(cursor, fd);
        return true;
    }
}
