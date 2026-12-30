package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/** The elements and blocks of a written template, with their lines and nesting. */
final class TemplateTree {

    /** One node of the written template. */
    static final class Region {
        String kind;
        String name;
        String head;
        Template.Element element;
        int first;
        int last;
        int contentStart;
        int contentEnd;
        final List<Region> children = new ArrayList<>();
    }

    final Region root = new Region();
    private final Deque<Region> regions = new ArrayDeque<>();
    private final Deque<Region> blocks = new ArrayDeque<>();
    private int firstLine = 1;

    void start(int line) {
        firstLine = line;
    }

    void openElement(
            String name,
            Template.Element element,
            int first,
            int start,
            int openEnd,
            boolean empty) {
        Region region = new Region();
        region.kind = "element";
        region.name = name;
        region.head = "";
        region.element = element;
        region.first = first;
        region.last = first;
        region.contentStart = start;
        region.contentEnd = start;
        open(region);
        if (empty) {
            region.last = Math.max(first, openEnd);
            regions.pop();
        }
    }

    /** The elements open at this point, the innermost first. */
    List<Template.Element> around() {
        return regions.stream().map(r -> r.element).filter(Objects::nonNull).toList();
    }

    void openBlock(String kind, String head, int first, int start) {
        Region region = new Region();
        region.kind = "block";
        region.name = kind;
        region.head = head;
        region.first = first;
        region.last = first;
        region.contentStart = start;
        region.contentEnd = start;
        open(region);
        blocks.push(region);
    }

    private void open(Region region) {
        Region parent = regions.isEmpty() ? root : regions.peek();
        parent.children.add(region);
        regions.push(region);
    }

    void closeBlock(int at, int line) {
        Region block = blocks.poll();
        if (block == null) {
            return;
        }
        close(block, line, at);
        while (!regions.isEmpty()) {
            Region region = regions.pop();
            if (region.equals(block)) {
                return;
            }
            close(region, line, at);
            blocks.remove(region);
        }
    }

    void closeElement(String name, int last, int at) {
        Region found = find(name);
        if (found == null) {
            return;
        }
        while (!regions.isEmpty()) {
            Region region = regions.pop();
            close(region, last, at);
            if (region.equals(found)) {
                return;
            }
            blocks.remove(region);
        }
    }

    private Region find(String name) {
        for (Region region : regions) {
            if ("element".equals(region.kind) && region.name.equals(name)) {
                return region;
            }
        }
        return null;
    }

    private static void close(Region region, int last, int at) {
        region.last = Math.max(region.first, last);
        region.contentEnd = at;
    }

    void end(String text) {
        int end = firstLine;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n' && i + 1 < text.length()) {
                end++;
            }
        }
        while (!regions.isEmpty()) {
            close(regions.pop(), end, text.length());
        }
        blocks.clear();
    }

    static int newlines(String text, int from, int to) {
        int n = 0;
        for (int i = Math.max(0, from); i < to && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }
}
