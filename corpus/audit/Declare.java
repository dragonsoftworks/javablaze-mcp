package audit;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePathScanner;

import java.util.Objects;
import java.util.regex.Matcher;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;

/** Every named declaration of a file with its lines. */
final class Declare extends TreePathScanner<Void, Void> {

    private final Truth truth;
    private final Unit unit;
    private final String[] rows;

    Declare(Truth truth, Unit unit) {
        this.truth = Objects.requireNonNull(truth);
        this.unit = Objects.requireNonNull(unit);
        this.rows = unit.text().split("\n", -1);
    }

    @Override
    public Void visitClass(ClassTree c, Void v) {
        if (unit.trees().getElement(getCurrentPath()) instanceof TypeElement t
                && !c.getSimpleName().isEmpty()) {
            String word = c.getSimpleName().toString();
            add(c, c.getModifiers(), word, Truth.display(t), true);
        }
        return super.visitClass(c, v);
    }

    @Override
    public Void visitMethod(MethodTree m, Void v) {
        if (unit.trees().getElement(getCurrentPath()) instanceof ExecutableElement x
                && !unit.generated(getCurrentPath(), m)) {
            TypeElement owner = Truth.owner(x);
            Element named = x.getKind() == ElementKind.CONSTRUCTOR ? owner : x;
            String word = named.getSimpleName().toString();
            add(m, m.getModifiers(), word, Truth.display(owner) + "." + x.getSimpleName(), true);
        }
        return super.visitMethod(m, v);
    }

    @Override
    public Void visitVariable(VariableTree f, Void v) {
        Element e = unit.trees().getElement(getCurrentPath());
        if (e != null
                && e.getKind().isField()
                && e.getEnclosingElement() instanceof TypeElement owner) {
            String word = f.getName().toString();
            add(f, f.getModifiers(), word, Truth.display(owner) + "." + word, false);
        }
        return super.visitVariable(f, v);
    }

    private void add(Tree tree, ModifiersTree mods, String word, String name, boolean span) {
        Element e = unit.trees().getElement(getCurrentPath());
        int start = unit.start(tree);
        int end = unit.end(tree);
        if (e == null || start < 0 || end < 0 || !Truth.named(e)) {
            return;
        }
        int last = unit.line(end);
        String whole = top(start) + "-" + last;
        Truth.Decl d = new Truth.Decl(unit.file(), nameLine(tree, mods, word), last, name, whole);
        truth.declare(e, d);
        if (span) {
            truth.span(unit.line(start), d);
        }
    }

    /** The line of the declared name: the first time it stands as a word after the modifiers. */
    private int nameLine(Tree tree, ModifiersTree mods, String name) {
        int from = Math.max(unit.start(tree), unit.end(mods));
        Matcher m = Unit.word(name, "(?![\\w$])").matcher(unit.text());
        return unit.line(m.find(from) ? m.start() : from);
    }

    /** The first line of a declaration, its Javadoc and the line comments above it included. */
    private int top(int start) {
        boolean documented = unit.trees().getDocComment(getCurrentPath()) != null;
        int line = unit.line(documented ? unit.text().lastIndexOf("/**", start) : start);
        while (line > 1 && rows[line - 2].strip().startsWith("//")) {
            line--;
        }
        return line;
    }
}
