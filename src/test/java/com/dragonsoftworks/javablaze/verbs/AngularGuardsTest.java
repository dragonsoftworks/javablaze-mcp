package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Angular UI routes show the guards of the route and its parents. */
class AngularGuardsTest {

    private static void pages(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/router\": \"17.0.0\" } }");
        Fixtures.write(root, "web/src/app/home.page.ts", "export class HomePage {}\n");
        Fixtures.write(root, "web/src/app/orders.page.ts", "export class OrdersPage {}\n");
        Fixtures.write(root, "web/src/app/admin.page.ts", "export class AdminPage {}\n");
    }

    private static void routes(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/src/app/routes.ts",
                """
                import { Routes } from '@angular/router';
                import { HomePage } from './home.page';
                import { OrdersPage } from './orders.page';
                export const routes: Routes = [
                  {
                    path: 'owner',
                    component: HomePage,
                    canMatch: [signedInGuard],
                    canActivate: [roleGuard('owner')],
                    canActivateChild: [childGuard],
                    children: [
                      {
                        path: 'orders',
                        component: OrdersPage,
                        canActivate: [(r) => true, signedInGuard],
                      },
                    ],
                  },
                  {
                    path: 'admin',
                    canLoad: [adminGuard],
                    loadChildren: () => import('./admin.routes').then((m) => m.ADMIN_ROUTES),
                  },
                  {
                    path: 'open',
                    component: HomePage,
                    canDeactivate: [unsavedChangesGuard],
                  },
                  {
                    path: 'weird',
                    component: HomePage,
                    canActivate: [signedInGuard, getWhere(), ...more],
                    canLoad: ready && guard,
                  },
                ];
                """);
    }

    private static Grammar project(Path root) throws Exception {
        pages(root);
        routes(root);
        Fixtures.write(
                root,
                "web/src/app/admin.routes.ts",
                """
                import { Routes } from '@angular/router';
                import { AdminPage } from './admin.page';
                export const ADMIN_ROUTES: Routes = [
                  { path: 'panel', component: AdminPage },
                ];
                """);
        Fixtures.write(
                root,
                "web/src/app/main.ts",
                """
                import { provideRouter } from '@angular/router';
                import { routes } from './routes';
                provideRouter(routes);
                """);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void entryPointsRowsCarryParentAndOwnGuardsOnce(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points ui routes");
        assertTrue(out.contains("/owner -> HomePage  [guard signedInGuard, roleGuard]"), out);
        assertTrue(
                out.contains(
                        "/owner/orders -> OrdersPage"
                                + "  [guard signedInGuard, roleGuard, childGuard, inline]"),
                out);
        assertTrue(out.contains("/admin/panel -> AdminPage  [guard adminGuard]"), out);
        assertTrue(out.contains("/open -> HomePage\n"), out);
        assertFalse(out.contains("/open -> HomePage  ["), out);
        assertTrue(
                out.contains("/weird -> HomePage  [guard signedInGuard, getWhere, unread]"), out);
    }

    @Test
    void aSpreadGivesItsGuardsOrSaysUnread(@TempDir Path root) throws Exception {
        pages(root);
        Fixtures.write(
                root,
                "web/src/app/routes.ts",
                """
                import { Routes } from '@angular/router';
                import { HomePage } from './home.page';
                import { lib } from 'some-lib';
                const secured = { canMatch: [signedInGuard] };
                export const routes: Routes = [
                  { ...secured, path: 'known', component: HomePage },
                  { ...lib, path: 'library', component: HomePage },
                  { ...(on ? secured : {}), path: 'choice', component: HomePage },
                  { ...lib, path: 'parent', children: [{ path: 'kid', component: HomePage }] },
                  { path: 'open', component: HomePage },
                ];
                """);
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points ui routes");
        assertTrue(out.contains("/known -> HomePage  [guard signedInGuard]"), out);
        assertTrue(out.contains("/library -> HomePage  [guard unread]"), out);
        assertTrue(out.contains("/choice -> HomePage  [guard unread]"), out);
        assertTrue(out.contains("/parent/kid -> HomePage  [guard unread]"), out);
        assertFalse(out.contains("/open -> HomePage  ["), out);
    }
}
