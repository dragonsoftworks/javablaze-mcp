package com.dragonsoftworks.javablaze.rules.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.List;

/** Folding {@code new URL(path, base)} and its {@code pathname} and {@code href} properties. */
final class UrlFold {

    private UrlFold() {}

    static List<String> member(WebNode object, String property, Fold.Values scope, boolean open) {
        if (!isUrl(object)) {
            return List.of();
        }
        List<String> urls = constructed(Fold.unwrap(object), scope, open);
        if ("pathname".equals(property)) {
            return Fold.limited(urls.stream().map(UrlFold::pathOf).filter(path -> path != null));
        }
        return "href".equals(property) ? urls : List.of();
    }

    static List<String> values(WebNode object, Fold.Values scope, boolean open) {
        return isUrl(object) ? constructed(Fold.unwrap(object), scope, open) : List.of();
    }

    private static boolean isUrl(WebNode object) {
        WebNode at = Fold.unwrap(object);
        WebNode constructor = at.child("constructor");
        return "new_expression".equals(at.kind())
                && constructor != null
                && "URL".equals(constructor.text());
    }

    private static List<String> constructed(WebNode node, Fold.Values scope, boolean open) {
        WebNode constructor = node.child("constructor");
        WebNode arguments = node.child("arguments");
        if (constructor == null || arguments == null || !"URL".equals(constructor.text())) {
            return List.of();
        }
        List<WebNode> given =
                arguments.children().stream()
                        .filter(a -> a.named() && !"comment".equals(a.kind()))
                        .toList();
        if (given.isEmpty() || given.size() > 2) {
            return List.of();
        }
        List<List<String>> ways =
                Fold.ways(given.stream().map(a -> Fold.fold(a, scope, open)).toList());
        return Fold.limited(ways.stream().map(UrlFold::urlText).filter(url -> url != null));
    }

    private static @Nullable String urlText(List<String> args) {
        try {
            URI uri =
                    args.size() == 2
                            ? URI.create(args.get(1)).resolve(args.get(0))
                            : URI.create(args.get(0));
            return uri.isAbsolute() ? uri.toString() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static @Nullable String pathOf(String url) {
        try {
            return URI.create(url).getPath();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
