package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What an injection token holds: the value its factory returns, else the ones providers give it.
 */
final class Tokens {

    private final Syntax syntax;
    private final Resolve resolve;
    private final Requests requests;
    private final Set<String> providing = ConcurrentHashMap.newKeySet();
    private final Map<Resolve.Binding, List<Nodes.At>> known = new ConcurrentHashMap<>();

    Tokens(Syntax syntax, Resolve resolve, Requests requests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = Objects.requireNonNull(requests);
    }

    /** Takes note of a file that may provide a value, before any request is read. */
    void prepare(String file, String text) {
        if (text.contains(HttpRules.PROVIDER_HINT)) {
            providing.add(file);
        }
    }

    /** Whether a constant is declared as a token. */
    static boolean isToken(@Nullable WebNode declared) {
        WebNode type =
                declared != null && "new_expression".equals(declared.kind())
                        ? declared.child("constructor")
                        : null;
        return type != null && HttpRules.TOKEN.equals(type.text());
    }

    /** The values of a token and its declaration; empty when nothing gives it one. */
    List<Nodes.At> of(Resolve.Binding token, WebNode declared) {
        List<Nodes.At> held = known.get(token);
        if (held == null) {
            WebNode made = factory(declared);
            held =
                    made == null
                            ? provided(token)
                            : List.of(new Nodes.At(token.file(), made, null, false));
            known.put(token, held);
        }
        return held;
    }

    /** What the factory in the options of a token returns, or null. */
    private static @Nullable WebNode factory(WebNode declared) {
        WebNode arguments = declared.child("arguments");
        if (arguments == null || FileInfo.named(arguments).size() < 2) {
            return null;
        }
        WebNode value = Requests.pair(FileInfo.named(arguments).get(1), "factory");
        FileInfo.Function made = value == null ? null : FileInfo.function(value);
        if (made == null) {
            return null;
        }
        return made.body();
    }

    private List<Nodes.At> provided(Resolve.Binding token) {
        List<Nodes.At> out = new ArrayList<>();
        for (String file : providing) {
            String text = requests.text(file);
            if (text == null) {
                continue;
            }
            for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.providers())) {
                if (token.equals(resolve.bind(file, row.get("token").text()))) {
                    out.add(new Nodes.At(file, row.get("given"), null, false));
                }
            }
        }
        return out;
    }
}
