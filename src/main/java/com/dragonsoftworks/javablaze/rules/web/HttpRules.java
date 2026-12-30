package com.dragonsoftworks.javablaze.rules.web;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** What a web file calls to send a request: the names and the queries that find the calls. */
public final class HttpRules {

    /** The method names of an HTTP client and the verb each sends. */
    public static final Map<String, String> VERBS = verbs();

    private static Map<String, String> verbs() {
        Map<String, String> verbs = new LinkedHashMap<>();
        verbs.put("get", "GET");
        verbs.put("post", "POST");
        verbs.put("put", "PUT");
        verbs.put("delete", "DELETE");
        verbs.put("patch", "PATCH");
        verbs.put("head", "HEAD");
        verbs.put("options", "OPTIONS");
        return Collections.unmodifiableMap(verbs);
    }

    /** The HTTP methods a {@code method} property may state. */
    public static final Set<String> METHODS = Set.copyOf(VERBS.values());

    /** The HTTP method a text names (any case), or null. */
    public static @Nullable String method(@Nullable String text) {
        String upper = text == null ? null : text.toUpperCase(Locale.ROOT);
        return upper != null && METHODS.contains(upper) ? upper : null;
    }

    /** Parameter names that carry a request's options object through a helper call. */
    public static final Set<String> OPTION_PARAMS =
            Set.of("init", "options", "opts", "config", "requestInit");

    /** The global request function. */
    public static final String FETCH = "fetch";

    /** The axios default export: a call, and the receiver of the verb methods. */
    public static final String AXIOS = "axios";

    /** The angular client type, found by the type a field or parameter states. */
    public static final String HTTP_CLIENT = "HttpClient";

    /** The angular function that sends what the function it is given returns: a URL or a config. */
    public static final String HTTP_RESOURCE = "httpResource";

    /** A request given as one config object: {@code axios({url, method})}, {@code x.request}. */
    public static final String REQUEST = "request";

    /** The hosts that mean the same machine as the page: their scheme and host are dropped. */
    public static final Set<String> LOCAL_HOSTS = Set.of("localhost");

    /** Whether a URL states its host. */
    public static boolean isAbsolute(String url) {
        return url.startsWith("http://") || url.startsWith("https://");
    }

    /** The path of an absolute URL on this machine, the string itself when not absolute. */
    public static @Nullable String sameOrigin(String url) {
        if (!isAbsolute(url)) {
            return url;
        }
        int hostStart = url.indexOf("//") + 2;
        int slash = url.indexOf('/', hostStart);
        String host = slash < 0 ? url.substring(hostStart) : url.substring(hostStart, slash);
        int colon = host.indexOf(':');
        String name = colon < 0 ? host : host.substring(0, colon);
        return LOCAL_HOSTS.contains(name) ? (slash < 0 ? "/" : url.substring(slash)) : null;
    }

    private static final String ARGUMENT =
            "[(string) (template_string) (binary_expression) (identifier) (member_expression)"
                    + " (parenthesized_expression) (call_expression) (object)"
                    + " (subscript_expression) (ternary_expression) (new_expression)%s]";

    private static final String CLIENT_CALLS = FETCH + "|" + AXIOS;

    private static final String VERB_METHODS = String.join("|", VERBS.keySet()) + "|" + REQUEST;

    /** The start of a member pattern called on a name or a field of this. */
    private static final String RECEIVER =
            "(member_expression object: [(identifier) @recv (member_expression object: (this)"
                    + " property: [(property_identifier) (private_property_identifier)] @field)]";

    private static final String CALLS =
            "(call_expression "
                    + called("(identifier) @fn (#match? @fn \"^(" + CLIENT_CALLS + ")$\")")
                    + " arguments: (arguments . %1$s @url . (_)? @opts))"
                    + " (call_expression "
                    + called(
                            RECEIVER
                                    + " property: (property_identifier) @verb (#match? @verb \"^("
                                    + VERB_METHODS
                                    + ")$\")) @span_fn")
                    + " arguments: (arguments . %1$s @url))"
                    + " (call_expression "
                    + called(
                            RECEIVER
                                    + " property: (property_identifier) @verb (#eq? @verb \""
                                    + REQUEST
                                    + "\")) @span_fn")
                    + " arguments: (arguments . [(string) (identifier)] @rm . %1$s @url))"
                    // httpResource(() => url), httpResource.text(() => url)
                    + resource("(identifier) @fn")
                    + resource("(member_expression object: (identifier) @fn)")
                    // request by object: this.request({path, method, ...}) in a client class
                    + " (call_expression "
                    + called(
                            "(member_expression object: (this) @self property:"
                                    + " (property_identifier) @verb (#eq? @verb \""
                                    + REQUEST
                                    + "\")) @span_fn")
                    + " arguments: (arguments . (object) @url))";

    private static String resource(String function) {
        return " (call_expression "
                + called(function + " (#eq? @fn \"" + HTTP_RESOURCE + "\")")
                + " arguments: (arguments . [(arrow_function) (function_expression)] @url))";
    }

    /**
     * A generated client method: its {@code localVarPath}, the verb in its options or in {@code
     * request('verb', ...)}, and the operation that encloses them: an object-literal arrow of
     * typescript-axios or a class method of typescript-angular.
     */
    private static final String GENERATED =
            "(variable_declarator name: (identifier) @gname (#eq? @gname \"localVarPath\") value:"
                + " [(string) @gurl (template_string) @gurl (call_expression function:"
                + " (member_expression object: (template_string) @gurl))]) (pair key:"
                + " (property_identifier) @gkey (#eq? @gkey \"method\") value: (string) @gverb)"
                + " (call_expression function: (member_expression object: [(identifier)"
                + " (member_expression object: (this) property: (property_identifier))] property:"
                + " (property_identifier) @greq (#eq? @greq \""
                    + REQUEST
                    + "\")) arguments: (arguments ."
                    + " (string) @gverb))"
                    // the operation an object-literal arrow stands for: its key and its extent
                    + " (pair key: (property_identifier) @gop value: (arrow_function) @span_g)"
                    // the operation a generated class method stands for
                    + " (method_definition name: (property_identifier) @gop body: (statement_block)"
                    + " @span_g)";

    /**
     * A generated ng-openapi-gen function: {@code new RequestBuilder(root, PATH, 'verb')}, the path
     * constants {@code fn.PATH = ...} and static fields {@code Service.XPath = ...}.
     */
    public static String requestBuilders() {
        return "(new_expression constructor: (identifier) @rbctor (#eq? @rbctor \"RequestBuilder\")"
                + " arguments: (arguments . (_) . (_) @rbpath . (string) @rbverb)) @rb"
                + " (assignment_expression left: (member_expression object: (identifier) @pobj"
                + " property: (property_identifier) @pprop (#eq? @pprop \"PATH\"))"
                + " right: [(string) (template_string)] @pset)"
                + " (class_declaration name: (type_identifier) @cname body: (class_body"
                + " (public_field_definition \"static\" name: (property_identifier) @cfname"
                + " value: [(string) (template_string)] @cval)))";
    }

    /** A name a constant or local may stand for, in the arguments of a wrapper call. */
    private static final String VALUES =
            "[(string) (template_string) (binary_expression) (call_expression) (identifier)"
                    + " (member_expression) (parenthesized_expression) (as_expression)"
                    + " (non_null_expression) (ternary_expression) (subscript_expression)]";

    /** What a function value is: an arrow or function expression, with its parameters. */
    private static final String FN_VALUE =
            "[(arrow_function parameters: (formal_parameters) @params) (arrow_function parameter:"
                    + " (identifier) @params) (function_expression parameters: (formal_parameters)"
                    + " @params)]";

    /** The named functions of a file with range, name and parameters. */
    private static final String FUNCTIONS =
            "(function_declaration name: (identifier) @name parameters: (formal_parameters)"
                    + " @params) @span_f"
                    + " (method_definition name: (_) @name parameters: (formal_parameters) @params)"
                    + " @span_f"
                    + " (variable_declarator name: (identifier) @name value: "
                    + FN_VALUE
                    + " @span_f)"
                    + " (pair key: (_) @name value: "
                    + FN_VALUE
                    + " @span_f)"
                    + " (public_field_definition name: (_) @name value: "
                    + FN_VALUE
                    + " @span_f)"
                    + " [(class_declaration name: (type_identifier) @cname)"
                    + " (abstract_class_declaration name: (type_identifier) @cname)] @span_c";

    /**
     * What names a value inside a body: its constants, its functions with a body and assignments to
     * a name. Rows with {@code ln}, {@code on} (a name or a pattern), {@code tn} or {@code an};
     * {@code un} is a name declared without a value, {@code dn} one assigned in a statement of the
     * block {@code span_d} itself, {@code gn} an array that a call changes.
     */
    private static final String BODY =
            "(variable_declarator name: (identifier) @ln value: "
                    + VALUES
                    + " @lv)"
                    + " (variable_declarator name: (identifier) @un !value)"
                    + " (variable_declarator name: (identifier) @un value: [(null) (undefined)])"
                    + " (variable_declarator name: (identifier) @on value: [(object) (array)"
                    + " (satisfies_expression)] @ov)"
                    + " (variable_declarator name: (object_pattern) @on value: [(object)"
                    + " (satisfies_expression) (this) "
                    + VALUES
                    + "] @ov)"
                    + " (call_expression function: (member_expression object: (identifier) @gn"
                    + " property: (property_identifier) @gp) (#match? @gp"
                    + " \"^(push|pop|shift|unshift|splice|reverse|sort|fill)$\"))"
                    + " (function_declaration name: (identifier) @tn parameters:"
                    + " (formal_parameters) @tp body: (statement_block) @tb)"
                    + " (variable_declarator name: (identifier) @tn value: (arrow_function"
                    + " parameters: (formal_parameters) @tp body: (_) @tb))"
                    + " (variable_declarator name: (identifier) @tn value: (arrow_function"
                    + " parameter: (identifier) @tp body: (_) @tb))"
                    + " (assignment_expression left: (identifier) @an right: (_) @av)"
                    + " (augmented_assignment_expression left: (identifier) @an operator: \"+=\""
                    + " right: (_) @pv)"
                    + " (statement_block (expression_statement [(assignment_expression left:"
                    + " (identifier) @dn) (augmented_assignment_expression left: (identifier)"
                    + " @dn)])) @span_d";

    private static final String PROPERTY = "[(property_identifier) (private_property_identifier)]";

    private static final String THIS_FIELD =
            "left: (member_expression object: (this) property: " + PROPERTY + " %s)";

    private static final String IN_CONSTRUCTOR =
            " (method_definition name: (property_identifier) @k (#eq? @k \"constructor\") body:"
                    + " (statement_block (expression_statement %s)))";

    /**
     * What gives a class member its value: a field's initializer ({@code fd}, {@code fv}), a
     * statement of the constructor ({@code ca}, {@code cv}), a constructor parameter ({@code cp}),
     * the arguments of {@code super} ({@code sa}), and the one returned expression of a getter or
     * method ({@code mn}, {@code mp}, {@code mv}). {@code fa} is any assignment to a field, {@code
     * static} and {@code getter} name a member that is one, {@code method} any method.
     */
    private static final String CLASSES =
            "[(class_declaration name: (type_identifier) @cname) (abstract_class_declaration name:"
                    + " (type_identifier) @cname)] @span_c"
                    + " (extends_clause value: (identifier) @base)"
                    + " (public_field_definition name: "
                    + PROPERTY
                    + " @fd value: (_) @fv)"
                    + " (public_field_definition \"static\" name: (_) @static)"
                    + " (method_definition \"static\" name: (_) @static)"
                    + " (method_definition \"get\" name: (_) @getter)"
                    + " (method_definition name: "
                    + PROPERTY
                    + " @mn parameters: (formal_parameters) @mp body: (statement_block ."
                    + " (lexical_declaration)* . (return_statement (_) @mv) .))"
                    + " (method_definition name: (_) @method)"
                    + " (method_definition name: (property_identifier) @k (#eq? @k"
                    + " \"constructor\") parameters: (formal_parameters) @cp)"
                    + IN_CONSTRUCTOR.replace(
                            "%s",
                            "(assignment_expression "
                                    + THIS_FIELD.replace("%s", "@ca")
                                    + " right: (_) @cv)")
                    + IN_CONSTRUCTOR.replace(
                            "%s", "(call_expression function: (super) arguments: (arguments) @sa)")
                    + " (assignment_expression "
                    + THIS_FIELD.replace("%s", "@fa")
                    + ") (augmented_assignment_expression "
                    + THIS_FIELD.replace("%s", "@fa")
                    + ")";

    private static final String CREATED =
            "(call_expression function: (member_expression object: (identifier) @o property:"
                    + " (property_identifier) @p) (#eq? @o \""
                    + AXIOS
                    + "\") (#eq? @p \"create\") arguments: (arguments"
                    + " (object)? @config))";

    /**
     * {@code const x = axios.create({...})}: the instance and its config; {@code anon} is one
     * exported as the default without a name.
     */
    private static final String INSTANCES =
            "(variable_declarator name: (identifier) @name value: "
                    + CREATED
                    + ") (export_statement \"default\" value: "
                    + CREATED
                    + " @anon)";

    /** An instance that is the default export of its file and has no other name. */
    public static String defaultInstance() {
        return "(program (export_statement \"default\" value: " + CREATED + "))";
    }

    /** The type of an axios instance. */
    public static final String AXIOS_INSTANCE = "AxiosInstance";

    private static final String CLIENT_TYPES = HTTP_CLIENT + "|" + AXIOS_INSTANCE;

    /** Fields, parameters and injected names whose stated type is a client (typescript only). */
    private static final String HTTP_CLIENTS =
            "(required_parameter pattern: (identifier) @name type: (type_annotation"
                    + " (type_identifier) @t (#match? @t \"^("
                    + CLIENT_TYPES
                    + ")$\")))"
                    + " (public_field_definition name: [(property_identifier)"
                    + " (private_property_identifier)] @name type:"
                    + " (type_annotation (type_identifier) @t (#match? @t \"^("
                    + CLIENT_TYPES
                    + ")$\")))"
                    + " (public_field_definition name: [(property_identifier)"
                    + " (private_property_identifier)] @name value:"
                    + " (call_expression function: (identifier) @inj (#eq? @inj \"inject\")"
                    + " arguments: (arguments (identifier) @t (#eq? @t \""
                    + HTTP_CLIENT
                    + "\"))))"
                    + " (variable_declarator name: (identifier) @name value:"
                    + " (call_expression function: (identifier) @inj (#eq? @inj \"inject\")"
                    + " arguments: (arguments . (identifier) @t (#eq? @t \""
                    + HTTP_CLIENT
                    + "\"))))";

    /**
     * A text a file must hold to send a request: a client word or the name of an axios instance. No
     * parse is spent on a file without it.
     */
    public static Pattern hint(Collection<String> instanceNames) {
        String names =
                instanceNames.stream()
                        .sorted()
                        .map(Pattern::quote)
                        .collect(Collectors.joining("|"));
        // regex: a text test before the parse, not code reading
        return Pattern.compile(
                FETCH
                        + "|"
                        + AXIOS
                        + "|this\\."
                        + REQUEST
                        + "\\b|"
                        + HTTP_CLIENT
                        + "|"
                        + HTTP_RESOURCE
                        + (names.isEmpty() ? "" : "|\\b(?:" + names + ")\\b"));
    }

    /** The angular class of an injection token. */
    public static final String TOKEN = "InjectionToken";

    /** The angular function that gives what a token or class holds. */
    public static final String INJECT = "inject";

    /** A text a file holds that provides the value of a token. */
    public static final String PROVIDER_HINT = "useValue";

    /** The tokens a file provides a value for: {@code token} and {@code given}. */
    public static String providers() {
        return "(object (pair key: (property_identifier) @k (#eq? @k \"provide\") value:"
                + " (identifier) @token) (pair key: (property_identifier) @u (#eq? @u \""
                + PROVIDER_HINT
                + "\") value: (_) @given))";
    }

    /** What starts an angular app. */
    public static final List<String> BOOTSTRAPS =
            List.of("bootstrapApplication(", "bootstrapModule(");

    /** The angular function that registers interceptor functions. */
    public static final String WITH_INTERCEPTORS = "withInterceptors";

    /** The angular token that interceptor classes are provided for. */
    public static final String HTTP_INTERCEPTORS = "HTTP_INTERCEPTORS";

    /** The angular type a client that passes by the interceptors is made with. */
    public static final String HTTP_BACKEND = "HttpBackend";

    /** The angular type of a request, as an interceptor may make one. */
    public static final String HTTP_REQUEST = "HttpRequest";

    /**
     * The interceptors a file registers: {@code given}, a class or the arguments that list them.
     */
    public static String interceptors() {
        return "(call_expression function: (identifier) @w (#eq? @w \""
                + WITH_INTERCEPTORS
                + "\") arguments: (arguments) @given)"
                + " (object (pair key: (property_identifier) @k (#eq? @k \"provide\") value:"
                + " (identifier) @token (#eq? @token \""
                + HTTP_INTERCEPTORS
                + "\")) (pair key: (property_identifier) @u (#match? @u \"^use\") value: (_)"
                + " @given))";
    }

    /**
     * The functions and {@code intercept} methods of a file: name, {@code params}, {@code body}.
     */
    public static String interceptorBodies() {
        return "(function_declaration name: (identifier) @name parameters: (formal_parameters)"
                + " @params body: (_) @body)"
                + " (variable_declarator name: (identifier) @name value: [(arrow_function"
                + " parameters: (formal_parameters) @params body: (_) @body) (function_expression"
                + " parameters: (formal_parameters) @params body: (_) @body)])"
                + " (class_declaration name: (type_identifier) @name body: (class_body"
                + " (method_definition name: (property_identifier) @m (#eq? @m \"intercept\")"
                + " parameters: (formal_parameters) @params body: (_) @body)))";
    }

    /** A text a class must hold to send a request through a client its base class declares. */
    public static final Pattern INHERITED_CLIENT =
            // regex: a text test before the parse, not code reading
            Pattern.compile("\\bthis\\s*\\.\\s*#?[\\w$]+\\s*\\.\\s*(" + VERB_METHODS + ")\\b");

    /** A call of a verb method on a name, {@code api.get(}: the name is group 1. */
    public static final Pattern VERB_CALL =
            // regex: a text test before the parse, not code reading
            Pattern.compile("([\\p{L}_$][\\w$]*)\\s*\\.\\s*(?:" + VERB_METHODS + ")\\s*[(<]");

    /** A text an axios instance is declared with. */
    public static final String INSTANCE_HINT = AXIOS + ".create";

    private HttpRules() {}

    /**
     * The one query a web file is read with: its calls that may send a request, its functions,
     * axios instances and angular client names. A row with {@code url} is a call, with {@code
     * span_f} a function, with {@code config} or {@code o} an instance, with {@code gurl}, {@code
     * gverb} or {@code gop} a generated method, else a client.
     */
    public static String scan() {
        String calls =
                CALLS.replace(
                        "%1$s", ARGUMENT.replace("%s", " (as_expression) (non_null_expression)"));
        return calls + " " + FUNCTIONS + " " + INSTANCES + " " + HTTP_CLIENTS + " " + GENERATED;
    }

    /** The calls of a plain name, as {@link #scan} has them: an axios instance called itself. */
    public static String instanceCalls() {
        return "(call_expression "
                + called("(identifier) @fn (#not-match? @fn \"^(" + CLIENT_CALLS + ")$\")")
                + " arguments: (arguments . "
                + ARGUMENT.replace("%s", " (as_expression) (non_null_expression)")
                + " @url . (_)? @opts))";
    }

    /** The instances a file makes: the class {@code made} and the arguments {@code given}. */
    public static String makings() {
        return "(new_expression constructor: (identifier) @made arguments: (arguments) @given)";
    }

    /** The classes of a file and what gives their members a value. */
    public static String classes() {
        return CLASSES;
    }

    /** The values and assignments of names in a file, read only when a URL needs them. */
    public static String body() {
        return BODY;
    }

    /** The declared type of a field or parameter, or what {@code inject(T)} gives a field. */
    private static final String TYPED =
            "(required_parameter pattern: (identifier) @pn type: (type_annotation"
                    + " (type_identifier) @pt))"
                    + " (public_field_definition name: [(property_identifier)"
                    + " (private_property_identifier)] @pn type:"
                    + " (type_annotation (type_identifier) @pt))"
                    + " (public_field_definition name: [(property_identifier)"
                    + " (private_property_identifier)] @pn value:"
                    + " (call_expression function: (identifier) @inj (#eq? @inj \"inject\")"
                    + " arguments: (arguments . (identifier) @pt)))"
                    + " (variable_declarator name: (identifier) @pn value:"
                    + " (call_expression function: (identifier) @inj (#eq? @inj \"inject\")"
                    + " arguments: (arguments . (identifier) @pt)))"
                    + " (variable_declarator name: (identifier) @pn value:"
                    + " (call_expression function: (member_expression object: (identifier) @obj"
                    + " property: (property_identifier) @get)"
                    + " (#eq? @obj \"injector\") (#eq? @get \"get\")"
                    + " arguments: (arguments . (identifier) @pt)))";

    /**
     * The query of a file that calls wrappers: the calls of the named functions with {@code fn} and
     * {@code args}, the calls of the named methods on a field or name ({@code mr} or {@code mf},
     * {@code mn}, {@code margs}), the declared types, the functions of the file, and what folds a
     * name.
     */
    public static String wrapperCalls(Collection<String> names, Collection<String> methods) {
        String plain = alternatives(names);
        return "(call_expression "
                + called("(identifier) @fn (#match? @fn \"^(" + plain + ")$\")")
                + " arguments: (arguments) @args)"
                + (methods.isEmpty() ? "" : " " + memberCalls(methods));
    }

    /** The calls of a plain name with a config object, or a conditional one, as their argument. */
    public static String configCalls() {
        return "(call_expression "
                + called("(identifier) @fn (#not-match? @fn \"^(" + CLIENT_CALLS + ")$\")")
                + " arguments: (arguments . [(object) (ternary_expression)] @cfg))";
    }

    /** The functions around wrapper calls: fixed text, so compiled once ahead of use. */
    public static String wrapperContext() {
        return FUNCTIONS;
    }

    /** The declared types a member call is typed by; fixed text. */
    public static String wrapperTypes() {
        return TYPED;
    }

    /**
     * The calls of the named methods on a name, a field, this or a property chain, and the declared
     * types.
     */
    private static String memberCalls(Collection<String> methods) {
        String names = alternatives(methods);
        return "(call_expression "
                + called(
                        "(member_expression object: [(identifier) @mr (this) @mt"
                                + " (member_expression object: (this) property:"
                                + " [(property_identifier) (private_property_identifier)] @mf)]"
                                + " property: (property_identifier) @mn (#match? @mn \"^("
                                + names
                                + ")$\")) @span_fn")
                + " arguments: (arguments) @margs) "
                // a property chain on a name: a.b.m()
                + "(call_expression "
                + called(
                        "(member_expression object: (member_expression) @mc property:"
                                + " (property_identifier) @mn (#match? @mn \"^("
                                + names
                                + ")$\")) @span_fn")
                + " arguments: (arguments) @margs) "
                // inject(A).m()
                + "(call_expression "
                + called(
                        "(member_expression object: (call_expression function: (identifier) @inj"
                                + " (#eq? @inj \"inject\") arguments: (arguments . (identifier)"
                                + " @mi)) property: (property_identifier) @mn (#match? @mn \"^("
                                + names
                                + ")$\")) @span_fn")
                + " arguments: (arguments) @margs)";
    }

    /**
     * The {@code function} field of a call pattern: the function itself, or inside the await that
     * {@code await f<T>(x)} is wrongly parsed with. Captures belong on the function.
     */
    public static String called(String function) {
        // grouped: a predicate may not stand directly in an alternation
        String group = "(" + function + ")";
        return "function: [" + group + " (await_expression " + group + ")]";
    }

    private static String alternatives(Collection<String> names) {
        return names.stream()
                .sorted()
                .map(n -> n.replace("$", "\\\\$"))
                .collect(Collectors.joining("|"));
    }
}
