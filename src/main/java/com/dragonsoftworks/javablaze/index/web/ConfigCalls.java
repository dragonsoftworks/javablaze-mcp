package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The requests stated as a config object to a project function: {@code useQuery({url: '/api/x'})},
 * {@code send({url, method: 'PUT'})}. A config without a method takes the one the function itself
 * defaults to or sends; when that cannot be read there is no request.
 */
final class ConfigCalls {

    // regex: text tests before the parse
    private static final Pattern HINT = Pattern.compile("\\burl\\s*:");
    // regex: a default for a destructured or declared method, then a method a request states
    private static final Pattern DEFAULT =
            Pattern.compile("\\bmethod\\s*(?::[^=;,)}]{0,80})?=\\s*['\"](\\w+)['\"]");
    private static final Pattern STATED = Pattern.compile("\\bmethod\\s*:\\s*['\"](\\w+)['\"]");

    private final Syntax syntax;
    private final Resolve resolve;
    private final Requests requests;
    private final Map<Resolve.Binding, String> verbs = new ConcurrentHashMap<>();

    ConfigCalls(Syntax syntax, Resolve resolve, Requests requests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = Objects.requireNonNull(requests);
    }

    List<Request> of(String file) {
        Syntax.Lang lang = Syntax.langOf(file);
        String text = lang == null || lang == Syntax.Lang.HTML ? null : requests.text(file);
        if (text == null || !HINT.matcher(text).find()) {
            return List.of();
        }
        List<Request> out = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.configCalls())) {
            WebNode fn = row.get("fn");
            Resolve.Binding callee = resolve.bind(file, fn.text());
            if (callee == null) {
                continue;
            }
            if ("object".equals(row.get("cfg").kind()) && requests.clients().isInstance(callee)) {
                // read with its base URL where the other calls of a client are
                continue;
            }
            for (WebNode config : branches(row.get("cfg"))) {
                read(file, fn, callee, config, out);
            }
        }
        return out;
    }

    /** Adds what one config object sends: a request per path its url may be. */
    private void read(
            String file, WebNode fn, Resolve.Binding callee, WebNode config, List<Request> out) {
        WebNode url = "object".equals(config.kind()) ? Requests.pair(config, "url") : null;
        String verb = url == null ? null : verb(config, callee);
        if (verb == null) {
            return;
        }
        for (WebNode one : branches(url)) {
            String caller = requests.functionAt(file, fn.start());
            Requests.paths(
                            Fold.urls(Fold.foldOpen(one, requests.at(file, one, null))).stream()
                                    .map(u -> Requests.full("", u)))
                    .forEach(p -> out.add(new Request(verb, p, file, one.line(), caller)));
        }
    }

    private @Nullable String verb(WebNode config, Resolve.Binding callee) {
        boolean stated = Requests.pair(config, "method") != null;
        String verb = Requests.verbOf(config);
        // verbOf reads no method as GET; here the function that takes the config decides
        if (stated || verb == null) {
            return verb;
        }
        String own = verbs.computeIfAbsent(callee, this::own);
        return own.isEmpty() ? null : own;
    }

    /** The method a function defaults to, or the only one it states; "" when it is neither. */
    private String own(Resolve.Binding callee) {
        String text = requests.text(callee.file());
        String body = text == null ? null : requests.source(callee.file(), callee.name(), text);
        if (body == null) {
            return "";
        }
        Set<String> found = methods(DEFAULT, body);
        if (found.isEmpty()) {
            found = methods(STATED, body);
        }
        return found.size() == 1 ? found.iterator().next() : "";
    }

    private static Set<String> methods(Pattern pattern, String text) {
        Set<String> out = new HashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            String method = HttpRules.method(m.group(1));
            if (method != null) {
                out.add(method);
            }
        }
        return out;
    }

    /** What an expression may stand for: both sides of a conditional, what an arrow returns. */
    static List<WebNode> branches(WebNode node) {
        List<WebNode> out = new ArrayList<>();
        switch (node.kind()) {
            case "ternary_expression" -> {
                for (String side : List.of("consequence", "alternative")) {
                    WebNode n = node.child(side);
                    if (n != null) {
                        out.addAll(branches(n));
                    }
                }
            }
            case "arrow_function" -> {
                WebNode body = returned(node.child("body"));
                if (body != null) {
                    out.addAll(branches(body));
                }
            }
            case "parenthesized_expression" ->
                    node.children().stream()
                            .filter(WebNode::named)
                            .forEach(c -> out.addAll(branches(c)));
            default -> out.add(node);
        }
        return out;
    }

    /** The one expression a function body returns, or null when it does anything else. */
    private static @Nullable WebNode returned(@Nullable WebNode body) {
        if (body == null || !"statement_block".equals(body.kind())) {
            return body;
        }
        List<WebNode> statements = FileInfo.named(body);
        if (statements.size() != 1 || !"return_statement".equals(statements.get(0).kind())) {
            return null;
        }
        List<WebNode> value = FileInfo.named(statements.get(0));
        return value.size() == 1 ? value.get(0) : null;
    }
}
