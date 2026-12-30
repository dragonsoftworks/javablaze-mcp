package com.dragonsoftworks.javablaze.verbs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** The tools: each one's word in a call, its argument, what it takes and its description. */
public enum Tool {
    SEARCH(
            "search",
            "pattern",
            "A name pattern, case-blind: `*` is any run of characters, `?` one character. Give up"
                    + " to "
                    + Grammar.TARGETS
                    + " patterns separated by commas; each gets its own answer. Examples:"
                    + " `Order*Service`, `Order.*`, `POST /orders`. Send it as the argument"
                    + " `pattern`.",
            null,
            "Where is it: use it instead of `find -name` or a grep for a declaration. It finds a"
                + " type, member, route or config key when you do not know the exact name. `Type.*`"
                + " lists the members of a type, `Outer.Inner.*` of a nested one, test types stand"
                + " in a last section `tests` (their members for a dotted pattern), `app.mail.*`"
                + " the config keys and the fields they bind. `@Scheduled` lists the declarations"
                + " with that annotation, a library's too. Rows are `file:line  name`, or `:line "
                + " name` under their file: read those lines. Use `source` for a name you know,"
                + " grep for a word inside texts and strings. Arguments: `pattern` (required),"
                + " `root`, `page`. Examples: `search` with `pattern`=`Order*Service`;"
                + " `pattern`=`Order.*`."),
    USED_BY(
            "used_by",
            "target",
            "What to find the users of: a type, `Type.field`, `Type.CONSTANT`, a method, a"
                + " constructor such as `Month(LocalDate)`, `Month()` or `Month::new`, a route such"
                + " as `GET /api/items`, or a config key. Give up to "
                    + Grammar.TARGETS
                    + " targets separated by commas (commas inside (), <> or {} do not split); each"
                    + " gets its own answer. `Order.{place,cancel}` names two members. Names are"
                    + " case-sensitive; add parameter types to pick one overload:"
                    + " `Order.place(Order)`. Type arguments on a parameter match as if left out.",
            "How many levels of users to follow, 1 to 5; default 1 (direct users only). A larger"
                    + " number is cut to 5.",
            "Who uses it: use it instead of `grep -rn Name`, and before you change a DTO, entity,"
                + " method or field. For `grep -rn 'new Order('` ask `Order::new`. Tests that use"
                + " it are listed too. A type's users include the code that must carry a new field"
                + " (mappers, export, import). A route such as `GET /api/x` lists the frontend code"
                + " that calls it. Each row is one user, a method or a type (`:line` under its file"
                + " when several share one), with the first line of its use; an `xN` row names its"
                + " other lines as `also :a, :b`. Tags: `[test]` the user is test code; `[depth N]`"
                + " the user is N levels from the target (direct users have no depth tag);"
                + " `[library supertype]` the call goes to a method inherited from a library class,"
                + " matched by name and receiver type; `[by name]` a framework refers to the field"
                + " by a name written in code, not by a call; `[type]` a declaration of the type in"
                + " web code; `[type T]` a web call that names type T; `[path reference]` a string"
                + " in web code equal to the route path, verb unknown. A test type or member"
                + " answers for a name main code lacks, every row `[test]`. A last line counts the"
                + " tests that reach the target. Arguments: `target` (required), `depth`, `root`,"
                + " `page`. Examples: `used_by` with `target`=`Item`; `target`=`Item.title`;"
                + " `target`=`GET /api/items`; `target`=`Item.title` with `depth`=3."),
    CALLS(
            "calls",
            "target",
            "A method, constructor such as `Month(LocalDate)`, `Month()` or `Month::new`, type or a"
                    + " route such as `POST /orders`. Give up to "
                    + Grammar.TARGETS
                    + " targets separated by commas (commas inside (), <> or {} do not split); each"
                    + " gets its own answer. `Order.{place,cancel}` names two members. Names are"
                    + " case-sensitive; add parameter types to pick one overload:"
                    + " `Order.place(Order)`. Type arguments on a parameter match as if left out.",
            "How many levels of calls to follow, 1 to 3; default 3. A larger number is cut to 3.",
            "What it reaches: what a method or route handler calls in the source, then what those"
                + " call, 3 levels by default. A route starts at its handler; an interface method"
                + " lists its implementations. A web name such as `CartPage.save` starts in"
                + " TypeScript, up to the routes its requests reach; a name both sides have adds a"
                + " `web calls` section. Each row is a call with its first line; calls to library"
                + " code are not listed. A test type or member answers for a name main code lacks."
                + " A row more than one level down is tagged `[depth N]`; an `xN` row names its"
                + " other lines as `also :a, :b`. Arguments: `target` (required), `depth`, `root`,"
                + " `page`. Examples: `calls` with `target`=`Order.place()`; `target`=`POST"
                + " /orders`; `target`=`Order.place()` with `depth`=1."),
    SOURCE(
            "source",
            "target",
            "What to read: a method, constructor such as `Month(LocalDate)`, field, type or file"
                + " path, such as `Order.place(Order)`, `shop/Order.java`, `Order`, `Order.status`,"
                + " or lines of a file: `Order.java:120`, `Order.java:120-140`. Give up to "
                    + Grammar.TARGETS
                    + " targets separated by commas (commas inside (), <> or {} do not split);"
                    + " `Order.{place,cancel}` names two members.",
            null,
            "Reads code: use it instead of `cat`, `sed -n`, `head` or a file read of any .java, .ts"
                    + " or .html file, tests and their helpers too. For `cat a/Order.java` ask"
                    + " `a/Order.java`, for `sed -n '10,80p' a/Order.java` ask"
                    + " `a/Order.java:10-80`, for `grep -n 'class Order'` ask `Order`. Ask for all"
                    + " you want to read in one call. Lines are numbered, to edit from. A file or"
                    + " type of up to "
                    + Source.SHORT
                    + " lines comes whole, a file with its imports; a longer one as an outline,"
                    + " members with signatures and doc sentences, and the call that gives all its"
                    + " code. Lines inside one member or template block give all of it, `:120` too."
                    + " In an outline `:3-9` is a declaration of several lines, a nested type is"
                    + " one row. Test code answers, tagged `[test]`, for a name main code lacks or"
                    + " a test file path; a name several types share lists them. A method or"
                    + " constructor gives its lines with annotations and Javadoc, then `uses` rows"
                    + " for its own type's fields; an overload without parameters gives all; an"
                    + " interface method adds implementations. A field gives its lines. A last line"
                    + " counts the tests that reach it. TypeScript works the same. An `.html`"
                    + " template gives its components, blocks and headings with lines. At most "
                    + Source.CODE_LINES
                    + " code lines"
                    + " per reply. Arguments: `target` (required), `root`. Examples: `source` with"
                    + " `target`=`Order.place(Order)`; `target`=`Order`."),
    TESTS(
            "tests",
            "target",
            "What you changed: a method, type, field, route or file path, Java or TypeScript, such"
                    + " as `Order.place`, `POST /orders` or `src/app/cart.page.ts`. Give up to "
                    + Grammar.TARGETS
                    + " targets separated by commas: they get one answer, each test once.",
            null,
            "Which tests to extend and run for a change, instead of a grep through the test"
                + " folders: the test classes and Angular specs that reach the names or files"
                + " given, also through helpers, other code or a route, `[through X]`, the nearest"
                + " first, "
                    + Tests.CLASSES
                    + " a page. It ends with `run` lines, the Maven, Gradle or Angular commands"
                    + " that run the tests listed: copy them. A test asked for itself answers too."
                    + " Arguments: `target` (required), `root`, `page`. Examples: `tests` with"
                    + " `target`=`Order.place, CartPage.save`;"
                    + " `target`=`src/main/java/shop/Order.java`."),
    ENTRY_POINTS(
            "entry_points",
            "filter",
            "Optional. A group name (`routes`, `listeners`, `scheduled`, `ui routes`) shows that"
                + " whole group; any other text is case-sensitive and keeps the routes whose URL"
                + " path contains it, the listeners whose kind or class contains it, and the UI"
                + " routes whose row contains it. Empty shows every group.",
            null,
            "What runs on its own: routes, listeners, scheduled jobs, UI routes. Start here in an"
                + " unfamiliar repo. Rows are `file:line  name`, or `:line  name` under their file:"
                + " read those lines. Angular rows name the guards of the route and its parents:"
                + " `[guard signedInGuard]`, `unread` for one the tool cannot read; `not mounted`"
                + " is a table no app here mounts. Arguments: `filter` (optional), `root`, `page`."
                + " Examples: `entry_points` with no arguments; `filter`=`orders` (routes with"
                + " `orders` in the path).");

    /** The server instructions: how the answers are read and how to ask. */
    public static final String INSTRUCTIONS =
            "Reads and searches the Java, TypeScript and Angular template code of this repository,"
                + " tests included. Before you run `cat`, `sed`, `head`, `grep` or `find` on a"
                + " .java, .ts or .html file, ask here: `source` for `cat F` (`F`) and `sed -n"
                + " '10,80p' F` (`F:10-80`), `used_by` for `grep -rn Name`, `search` for `find"
                + " -name` and a grep for a declaration, `tests` for the tests of a change. Grep"
                + " stays right for a word inside texts and strings, and for other files. Name a"
                + " thing by its name: `Order`, `Order.total`, `Order.place()`, `GET /orders/{id}`."
                + " Arguments: `search(pattern)`, `used_by(target)`, `calls(target)`,"
                + " `source(target)`, `tests(target)`, `entry_points(filter)`, each with optional"
                + " `root`; all but `source` take `page`. Rows are `file:line  name  [tag]`: read"
                + " only those lines. Neighbouring rows of one file stand under one line with its"
                + " path, each as `:line  name  [tag]`. `source` returns code, or the outline of a"
                + " file or type of over "
                    + Source.SHORT
                    + " lines, at most "
                    + Source.CODE_LINES
                    + " code lines per reply. A row with no tag is a plain match. A first `target`"
                    + " row, or several, names the methods a route or an overloaded name resolved"
                    + " to. `x3` means the row stands for 3 lines, and its bracket names the other"
                    + " lines as `also :a, :b`, at most five then `+N`. `Not found: name` means no"
                    + " such name: rows below it starting `did you mean` are real names from the"
                    + " index to try, never answers for the name asked; check the spelling or try"
                    + " `search` with `*`. `used_by`, `calls`, `search`, `source` and `tests` take"
                    + " up to "
                    + Grammar.TARGETS
                    + " comma-separated targets, each answered under `== name`;"
                    + " `Order.{place,cancel}` names two members of one type; a constructor is"
                    + " written `Type(A,B)`, `Type()` or `Type::new`. `label (0)` means the name"
                    + " exists and nothing was found for it: for `used_by` the definition has no"
                    + " users in the source, so grep for string literals before concluding it is"
                    + " unused. Several tags share one bracket, separated by `; `. Each section of"
                    + " a reply holds "
                    + Reply.CAP
                    + " rows (`tests` "
                    + Tests.CLASSES
                    + "); when more are left it ends `+N more (page K)`: ask again with `page K`. A"
                    + " missing row means not found by name, not proof there is none."
                    + " Always pass `root` (the absolute path of the repository, or of the git"
                    + " worktree you edit) when it is not the repository this server was started"
                    + " in; without it you read the wrong code.";

    /** What the page argument of every tool means. */
    public static final String PAGE_HELP =
            "Page number, from 1; a page holds "
                    + Reply.CAP
                    + " rows of each section, "
                    + Tests.CLASSES
                    + " tests. A section that has more"
                    + " rows ends `+N more (page K)`: ask again with that page.";

    private static final String ROOT_HELP =
            "Absolute path of the repository to query. Always pass it when the repository is not"
                + " the one the server was started in (another project, a git worktree); without it"
                + " the server's own repository is read.";

    /** One argument of a tool: its name, its JSON type and what it means. */
    public record Argument(String name, String type, String help, boolean required) {}

    private final String word;
    private final String argument;
    private final String argumentHelp;
    private final String depthHelp;
    private final String description;

    Tool(String word, String argument, String argumentHelp, String depthHelp, String description) {
        this.word = word;
        this.argument = argument;
        this.argumentHelp = argumentHelp;
        this.depthHelp = depthHelp;
        this.description = description;
    }

    public String word() {
        return word;
    }

    /** The name of the argument: a pattern, a target or a filter. */
    public String argument() {
        return argument;
    }

    /** Whether a call must give the argument; only the entry-point filter is optional. */
    public boolean required() {
        return this != ENTRY_POINTS;
    }

    /** What the argument takes. */
    public String argumentHelp() {
        return argumentHelp;
    }

    /** Whether the tool walks levels and so takes a depth. */
    public boolean takesDepth() {
        return depthHelp != null;
    }

    /** Whether the tool takes a page; {@code source} has one shared line budget instead. */
    public boolean takesPage() {
        return this != SOURCE;
    }

    /** What the depth argument means; null when the tool takes none. */
    public String depthHelp() {
        return depthHelp;
    }

    public String description() {
        return description;
    }

    /** Every argument a call of the tool takes, in the order they are listed. */
    public List<Argument> arguments() {
        List<Argument> all = new ArrayList<>();
        all.add(new Argument(argument, "string", argumentHelp, required()));
        if (takesDepth()) {
            all.add(new Argument("depth", "integer", depthHelp, false));
        }
        if (takesPage()) {
            all.add(new Argument("page", "integer", PAGE_HELP, false));
        }
        all.add(new Argument("root", "string", ROOT_HELP, false));
        return all;
    }

    public static Optional<Tool> named(String word) {
        return Arrays.stream(values()).filter(t -> t.word.equals(word)).findFirst();
    }
}
