package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.UiRoute;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** The web facts of a project: built once from the listed web files, on demand. */
public record WebIndex(List<Request> requests, List<UiRoute> uiRoutes) {

    /** Reads the web files and gathers what they say; empty when there are none. */
    public static WebIndex build(Syntax syntax, Path root, List<String> files) {
        Resolve resolve = new Resolve(syntax, root, files);
        Routes routes = new Routes(syntax, resolve, root);
        CompletableFuture<Void> warm =
                CompletableFuture.runAsync(() -> {
                    resolve.warm(files);
                    routes.warm(files);
                });
        Requests reader = new Requests(syntax, resolve, root);
        reader.prepare(files);
        ConfigCalls configs = new ConfigCalls(syntax, resolve, reader);
        List<Request> literal = files.parallelStream().flatMap(f -> reader.of(f).stream()).toList();
        List<Request> found =
                Stream.of(
                                literal,
                                reader.wrappers().rows(files),
                                files.parallelStream()
                                        .flatMap(f -> configs.of(f).stream())
                                        .toList())
                        .flatMap(List::stream)
                        .distinct()
                        .sorted(
                                Comparator.comparing(Request::file)
                                        .thenComparingInt(Request::line)
                                        .thenComparing(Request::verb)
                                        .thenComparing(Request::url))
                        .toList();
        warm.join();
        List<UiRoute> screens =
                routes.all(files).stream()
                        .distinct()
                        .sorted(
                                Comparator.comparing(UiRoute::file)
                                        .thenComparingInt(UiRoute::line)
                                        .thenComparing(UiRoute::path))
                        .toList();
        return new WebIndex(found, screens);
    }
}
