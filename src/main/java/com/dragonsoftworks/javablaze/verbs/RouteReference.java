package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.rules.spring.SpringFunctional;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.List;

/** The method a functional route's {@code receiver::handler} resolves to. */
final class RouteReference {

    private RouteReference() {}

    /** The one method the route's reference surely means, or none. */
    static List<FMethod> methods(SourceIndex index, ReceiverTyping typing, Route r) {
        List<Site> sites =
                index.sites(r.handler()).stream()
                        .filter(s ->
                                s.methodRef
                                        && Lookup.rel(s.ctx.file.path).equals(Lookup.rel(r.file()))
                                        && (SpringFunctional.OUTSIDE.equals(r.enclosing())
                                                ? s.ctx.method == null
                                                : s.ctx.method != null
                                                        && r.enclosing().equals(s.ctx.method.name))
                                        && matchesReceiver(r.recv(), s.recv))
                        .toList();
        List<FMethod> found = new ArrayList<>();
        for (Site s : sites) {
            ReceiverTyping.Res res = typing.resolve(s);
            if (typing.receiverTypes(s).isEmpty() || !Lookup.sure(res)) {
                return List.of();
            }
            found.add(res.candidates().get(0));
        }
        found = found.stream().distinct().toList();
        return found.size() == 1 ? found : List.of();
    }

    private static boolean matchesReceiver(String wanted, TExpr recv) {
        return wanted.equals(
                switch (recv) {
                    case TExpr.Name n -> n.id();
                    case TExpr.QName q -> q.ids().get(q.ids().size() - 1);
                    case TExpr.Named n -> Names.simple(n.simple());
                    default -> null;
                });
    }
}
