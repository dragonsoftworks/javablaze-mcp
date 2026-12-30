package audit;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import com.sun.source.util.Trees;

import java.util.regex.Pattern;

import javax.lang.model.element.Element;
import javax.lang.model.util.Elements;

/** One parsed source file and the places of its trees. */
record Unit(Trees trees, Elements elements, CompilationUnitTree tree, String file, String text) {

    /** The offset a tree starts at, negative when javac made it up. */
    int start(Tree t) {
        return Math.toIntExact(trees.getSourcePositions().getStartPosition(tree, t));
    }

    /** The offset a tree ends at, negative when javac made it up. */
    int end(Tree t) {
        return Math.toIntExact(trees.getSourcePositions().getEndPosition(tree, t));
    }

    int line(int offset) {
        return Math.toIntExact(tree.getLineMap().getLineNumber(offset));
    }

    /** A name as a whole word, {@code after} it as given. */
    static Pattern word(String name, String after) {
        return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + after);
    }

    /**
     * Whether nobody wrote a method: the default constructor and record members javac adds have the
     * position of their class or no end, and Lombok gives its members the place of the annotation
     * or the field.
     */
    boolean generated(TreePath path, MethodTree m) {
        Element e = trees.getElement(path);
        if (e == null
                || elements.getOrigin(e) != Elements.Origin.EXPLICIT
                || start(m) < 0
                || end(m) < 0) {
            return true;
        }
        String name =
                m.getName().contentEquals("<init>")
                        ? e.getEnclosingElement().getSimpleName().toString()
                        : m.getName().toString();
        String own = text.substring(start(m), end(m));
        return !word(name, "\\s*[({]").matcher(own).find()
                || Pattern.compile(
                                "(?<![\\w$])(class|record|enum|interface)\\s+"
                                        + Pattern.quote(name)
                                        + "(?![\\w$])")
                        .matcher(own)
                        .find();
    }
}
