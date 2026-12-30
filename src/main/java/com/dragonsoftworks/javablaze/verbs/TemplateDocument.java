package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.index.web.ts.TemplateOutline;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.List;

/** The outline and short code of an Angular template written in its own file. */
record TemplateDocument(Source source) {

    /** The component's row, then the template's landmarks, or its code when short. */
    String outline(String file, int[] budget) {
        Symbols symbols = source.lookup().index.symbols();
        List<WebSymbol> owners = symbols.templateOwners(file);
        if (owners.isEmpty()) {
            return "";
        }
        List<Reply.Row> components = componentRows(owners);
        List<String> lines = source.readLines(file);
        if (lines.isEmpty()) {
            return print(components);
        }
        if (lines.size() <= Math.min(Source.SHORT, budget[0])) {
            String header = file + ":1-" + lines.size();
            return print(components) + code(header, file, lines.size(), budget);
        }
        List<Reply.Row> rows = new ArrayList<>(components);
        for (TemplateOutline.Landmark landmark :
                TemplateOutline.of(symbols, String.join("\n", lines))) {
            String subject = "  ".repeat(landmark.depth()) + landmark.label();
            rows.add(new Reply.Row(file, landmark.first(), landmark.last(), subject));
        }
        StringBuilder out = new StringBuilder(print(rows));
        Source.appendCodeCall(out, file, 1, lines.size());
        return out.toString();
    }

    private List<Reply.Row> componentRows(List<WebSymbol> owners) {
        List<Reply.Row> rows = new ArrayList<>();
        for (WebSymbol d : owners) {
            List<Reply.Row> relation = source.webRows(d);
            if (!relation.isEmpty()) {
                rows.add(relation.get(0));
            }
        }
        return rows;
    }

    private static String print(List<Reply.Row> rows) {
        StringBuilder out = new StringBuilder();
        Reply.rows(out, rows);
        return out.toString();
    }

    private String code(String header, String file, int last, int[] budget) {
        StringBuilder out = new StringBuilder();
        source.appendCode(out, header, file, 1, last, budget);
        return out.toString();
    }
}
