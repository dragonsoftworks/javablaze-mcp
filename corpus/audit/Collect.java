package audit;

import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.PackageTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.util.ElementFilter;

/** Every use javac resolved in a file. */
final class Collect extends TreePathScanner<Void, Void> {

    private final Truth truth;
    private final Unit unit;

    Collect(Truth truth, Unit unit) {
        this.truth = Objects.requireNonNull(truth);
        this.unit = Objects.requireNonNull(unit);
    }

    @Override
    public @Nullable Void visitImport(ImportTree i, Void v) {
        return null;
    }

    @Override
    public @Nullable Void visitPackage(PackageTree p, Void v) {
        return null;
    }

    @Override
    public @Nullable Void visitMethod(MethodTree m, Void v) {
        return unit.generated(getCurrentPath(), m) ? null : super.visitMethod(m, v);
    }

    @Override
    public Void visitIdentifier(IdentifierTree i, Void v) {
        int start = unit.start(i);
        // an implicit super() and an inferred type have no text of their own
        if (start >= 0 && unit.text().startsWith(i.getName().toString(), start)) {
            named(i);
        }
        return super.visitIdentifier(i, v);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree s, Void v) {
        named(s);
        return super.visitMemberSelect(s, v);
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree r, Void v) {
        use(unit.trees().getElement(getCurrentPath()), r);
        return super.visitMemberReference(r, v);
    }

    @Override
    public Void visitNewClass(NewClassTree n, Void v) {
        Element e = unit.trees().getElement(getCurrentPath());
        boolean anonymous =
                n.getClassBody() != null && e instanceof ExecutableElement && !Truth.named(e);
        use(anonymous ? superConstructor(e, n) : e, n);
        return super.visitNewClass(n, v);
    }

    /** The constructor of its superclass that an anonymous class calls. */
    private static @Nullable Element superConstructor(Element own, NewClassTree n) {
        if (!(Truth.owner(own).getSuperclass() instanceof DeclaredType parent)) {
            return own;
        }
        for (ExecutableElement c :
                ElementFilter.constructorsIn(parent.asElement().getEnclosedElements())) {
            if (c.getParameters().size() == n.getArguments().size()) {
                return c;
            }
        }
        return null;
    }

    private void named(Tree at) {
        Element e = unit.trees().getElement(getCurrentPath());
        if (e instanceof TypeElement
                || e instanceof ExecutableElement
                || e != null && e.getKind().isField()) {
            use(e, at);
        }
    }

    private void use(@Nullable Element e, Tree at) {
        int start = unit.start(at);
        int end = unit.end(at);
        if (e == null || start < 0 || end < 0) {
            return;
        }
        // the name closes a member select
        boolean last = at instanceof MemberSelectTree || at instanceof MemberReferenceTree;
        int line = unit.line(last ? Math.max(start, end - 1) : start);
        truth.use(e, new Truth.Use(unit.file(), line));
        if (e instanceof ExecutableElement) {
            Element caller = caller();
            if (caller != null) {
                truth.call(caller, e);
            }
        }
    }

    /** The nearest method around the current tree that has a name of its own. */
    private @Nullable Element caller() {
        for (TreePath p = getCurrentPath(); p != null; p = p.getParentPath()) {
            Element by = p.getLeaf() instanceof MethodTree ? unit.trees().getElement(p) : null;
            if (by != null && Truth.named(by)) {
                return by;
            }
        }
        return null;
    }
}
