package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/** Angular route tables that code builds: their paths and which routes are in them. */
class AngularBuiltRoutesTest {

    private static final String HEAD =
            """
            import { Routes } from '@angular/router';
            import { HomePage } from './home.page';
            import { OrdersPage } from './orders.page';
            import { environment, unknown, DEBUG } from 'some-lib';
            """;

    @Test
    void aPathIsPutTogetherFromStrings(@TempDir Path root) throws Exception {
        assertEquals(
                List.of(
                        "/chosen -> HomePage",
                        "/fallback -> HomePage",
                        "/given -> HomePage",
                        "/left -> HomePage",
                        "/right -> HomePage",
                        "/shop/one -> HomePage",
                        "/shop/orders/42/edit -> OrdersPage",
                        "/shop/orders/:id/edit -> OrdersPage",
                        "/shop/orders/list -> OrdersPage",
                        "/shop/two -> HomePage",
                        "/shop/v2 -> HomePage"),
                rows(
                        root,
                        """
                        const BASE = 'shop';
                        const EDIT = BASE + '/orders/' + ':id' + '/edit';
                        const PATHS = { list: `${BASE}/orders/list`, given: 'given' };
                        const optional: { path?: string } = {};
                        const { list, given: renamed } = PATHS;
                        const [first, , third] = ['one', 'skipped', 'two'];
                        export const routes: Routes = [
                          { path: EDIT, component: OrdersPage },
                          { path: EDIT.replace(':id', '42'), component: OrdersPage },
                          { path: list, component: OrdersPage },
                          { path: renamed ?? 'never', component: HomePage },
                          { path: optional.path ?? 'fallback', component: HomePage },
                          { path: PATHS.none || 'chosen', component: HomePage },
                          { path: BASE + '/' + first, component: HomePage },
                          { path: BASE + '/' + third, component: HomePage },
                          { path: `${BASE}/v${2}`, component: HomePage },
                          { path: unknown.kind ? 'left' : 'right', component: HomePage },
                          { path: BASE + unknown, component: HomePage },
                          { path: EDIT.replace(/:id/, '43'), component: HomePage },
                          { path: list.toUpperCase(), component: HomePage },
                        ];
                        """));
    }

    @Test
    void aConditionOnAConstantIsDecided(@TempDir Path root) throws Exception {
        assertEquals(
                List.of(
                        "/also -> HomePage",
                        "/and -> HomePage",
                        "/debug -> HomePage",
                        "/maybe -> HomePage",
                        "/new -> HomePage",
                        "/not -> HomePage",
                        "/or -> HomePage",
                        "/quiet -> HomePage",
                        "/shop -> HomePage",
                        "/untold -> HomePage"),
                rows(
                        root,
                        """
                        const BETA = true;
                        const LEGACY = false;
                        const KIND: string = 'shop';
                        export const routes: Routes = [
                          BETA ? { path: 'new', component: HomePage } : { path: 'old', component: HomePage },
                          ...(LEGACY ? [{ path: 'legacy', component: HomePage }] : []),
                          ...(!LEGACY ? [{ path: 'not', component: HomePage }] : []),
                          ...(BETA && !LEGACY ? [{ path: 'and', component: HomePage }] : []),
                          ...(LEGACY || BETA ? [{ path: 'or', component: HomePage }] : []),
                          ...(LEGACY && BETA ? [{ path: 'neither', component: HomePage }] : []),
                          ...(KIND === 'shop' ? [{ path: 'shop', component: HomePage }] : []),
                          ...(KIND !== 'shop' ? [{ path: 'other', component: HomePage }] : []),
                          BETA && { path: 'also', component: HomePage },
                          LEGACY && { path: 'gone', component: HomePage },
                          environment.debug && { path: 'debug', component: HomePage },
                          ...((environment.kind ?? 'shop') === 'shop' ? [] : [{ path: 'untold', component: HomePage }]),
                          ...(DEBUG ? [] : [{ path: 'quiet', component: HomePage }]),
                          ...(environment.debug ? [{ path: 'maybe', component: HomePage }] : []),
                        ].filter(Boolean) as Routes;
                        """));
    }

    @Test
    void arraysAreMappedAndFilteredIntoRoutes(@TempDir Path root) throws Exception {
        assertEquals(
                List.of(
                        "/a -> HomePage",
                        "/b -> HomePage",
                        "/closed -> OrdersPage",
                        "/es/home -> HomePage",
                        "/es/start -> HomePage",
                        "/flat -> HomePage",
                        "/fr/home -> HomePage",
                        "/fr/start -> HomePage",
                        "/last -> HomePage",
                        "/open -> HomePage",
                        "/paired -> OrdersPage",
                        "/tab/x -> HomePage",
                        "/tab/y -> OrdersPage"),
                rows(
                        root,
                        """
                        const HIDDEN = ['c'];
                        const PUBLIC = new Set(['open']);
                        const TABS = [{ name: 'x', page: HomePage }, { name: 'y', page: OrdersPage }];
                        const PAIRS = [['paired', OrdersPage]] as const;
                        const plain = (path: string) => ({ path, component: HomePage });
                        const ALL = [plain('open'), { path: 'closed', component: OrdersPage }];
                        export const routes: Routes = [
                          ...['a', 'b', 'c'].filter((p) => !HIDDEN.includes(p)).map(plain),
                          ...TABS.map(({ name, page: component }) => ({ path: 'tab/' + name, component })),
                          ...PAIRS.map(([path, component]) => ({ path, component })),
                          ...['fr', 'es'].flatMap((l) => [plain(`${l}/home`), plain(`${l}/start`)]),
                          ...[[plain('flat')]].flat().concat([plain('last')], []),
                          ...ALL.filter((r) => PUBLIC.has(r.path)),
                          ...ALL.filter(({ path }) => path === 'closed').reverse(),
                          ...[plain('cut'), plain('open')].slice(1),
                          ...[plain('open'), plain('dropped')].slice(0, -1),
                        ];
                        """));
    }

    @Test
    void aFunctionTakesItsConfigApart(@TempDir Path root) throws Exception {
        assertEquals(
                List.of(
                        "/admin/list -> OrdersPage",
                        "/admin/new -> HomePage",
                        "/later -> HomePage",
                        "/shop/detail/:key -> OrdersPage",
                        "/shop/list -> OrdersPage",
                        "/shop/new -> HomePage"),
                rows(
                        root,
                        """
                        interface Config { base: string; page?: unknown; names?: { create: string } }
                        function crud({ base, page = OrdersPage, names: { create } = { create: 'new' } }: Config): Routes {
                          const list = base + '/list';
                          return [
                            { path: list, component: page },
                            { path: `${base}/${create}`, component: HomePage },
                          ];
                        }
                        function under(base: string, ...rest: string[]) {
                          return { path: base, children: [{ path: `detail/${rest.length}`, component: HomePage }, { path: 'detail/:key', component: OrdersPage }] };
                        }
                        export const routes: Routes = [
                          ...crud({ base: 'shop' }),
                          ...crud({ base: 'admin' }),
                          under('shop', 'a'),
                          { path: 'later', loadComponent: () => Promise.resolve(HomePage) },
                        ];
                        """));
    }

    private static List<String> rows(Path root, String table) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/router\": \"17.0.0\" } }");
        Fixtures.write(root, "web/src/app/home.page.ts", "export class HomePage {}\n");
        Fixtures.write(root, "web/src/app/orders.page.ts", "export class OrdersPage {}\n");
        Fixtures.write(root, "web/src/app/routes.ts", HEAD + table);
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points ui routes");
        return Pattern.compile("/\\S* -> \\w+")
                .matcher(out)
                .results()
                .map(MatchResult::group)
                .distinct()
                .sorted()
                .toList();
    }
}
