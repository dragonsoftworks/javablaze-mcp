package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Angular route tables that no mounted route reaches show their paths as not mounted. */
class AngularNotMountedTest {

    private static void pages(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/router\": \"17.0.0\" } }");
        Fixtures.write(root, "web/src/app/home.page.ts", "export class HomePage {}\n");
        Fixtures.write(root, "web/src/app/orders.page.ts", "export class OrdersPage {}\n");
        Fixtures.write(root, "web/src/app/child.page.ts", "export class ChildPage {}\n");
        Fixtures.write(root, "web/src/app/default.page.ts", "export class DefaultPage {}\n");
    }

    private static void appRoutes(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/src/app/app.routes.ts",
                """
                import { Routes } from '@angular/router';
                import { HomePage } from './home.page';
                export const routes: Routes = [
                  { path: '', component: HomePage },
                  { path: 'mounted', loadChildren: () => import('./child.routes') },
                ];
                """);
        Fixtures.write(
                root,
                "web/src/app/child.routes.ts",
                """
                import { ChildPage } from './child.page';
                export default [{ path: 'child', component: ChildPage }];
                """);
        Fixtures.write(
                root,
                "web/src/app/main.ts",
                """
                import { provideRouter } from '@angular/router';
                import { routes } from './app.routes';
                export const providers = [provideRouter(routes)];
                """);
    }

    private static void unmountedRoutes(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/src/app/unmounted.routes.ts",
                """
                import { Routes, Route } from '@angular/router';
                import { OrdersPage } from './orders.page';
                import { DefaultPage } from './default.page';
                const legacy: Route[] = [
                  { path: 'legacy/:id', component: DefaultPage },
                ];
                const unused: Routes = [
                  { path: 'orders', component: OrdersPage, canActivate: [signedInGuard] },
                ];
                export function buildRoutes(): Routes {
                  return [{ path: 'fn', component: OrdersPage }];
                }
                """);
        Fixtures.write(
                root,
                "web/src/app/default.routes.ts",
                """
                import { DefaultPage } from './default.page';
                export default [
                  { path: 'legacy', component: DefaultPage },
                ];
                """);
        Fixtures.write(
                root,
                "web/src/app/unmounted.routes.spec.ts",
                """
                import { Routes } from '@angular/router';
                import { OrdersPage } from './orders.page';
                export const specRoutes: Routes = [{ path: 'spec', component: OrdersPage }];
                """);
    }

    private static Grammar project(Path root) throws Exception {
        pages(root);
        appRoutes(root);
        unmountedRoutes(root);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void unmountedTablesShowTheirRowsBesideTheGuardTag(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points ui routes");
        assertTrue(out.contains("ui routes (6)"), out);
        assertTrue(out.contains("/mounted/child -> ChildPage\n"), out);
        assertFalse(out.contains("/mounted/child -> ChildPage  ["), out);
        assertTrue(out.contains("/orders -> OrdersPage  [guard signedInGuard; not mounted]"), out);
        assertTrue(out.contains("/legacy/:id -> DefaultPage  [not mounted]"), out);
        assertTrue(out.contains("/fn -> OrdersPage  [not mounted]"), out);
        assertTrue(out.contains("/legacy -> DefaultPage  [not mounted]"), out);
        assertFalse(out.contains("/spec"), out);
    }

    @Test
    void filtersFindGuardAndNotMountedTags(@TempDir Path root) throws Exception {
        Grammar grammar = project(root);
        String guard = grammar.answer("entry_points signedInGuard");
        assertTrue(
                guard.contains("/orders -> OrdersPage  [guard signedInGuard; not mounted]"), guard);
        String quoted = grammar.answer("entry_points \"not mounted\"");
        assertTrue(quoted.contains("ui routes (4)"), quoted);
        assertTrue(quoted.contains("/legacy -> DefaultPage  [not mounted]"), quoted);
        assertFalse(quoted.contains("/ -> HomePage"), quoted);
    }

    @Test
    void aTableThatFeedsAnotherHasNoRowsOfItsOwn(@TempDir Path root) throws Exception {
        pages(root);
        appRoutes(root);
        Fixtures.write(
                root,
                "web/src/app/owner.routes.ts",
                """
                import { Routes } from '@angular/router';
                import { HomePage } from './home.page';
                import { OrdersPage } from './orders.page';
                const CHILDREN: Routes = [{ path: 'orders', component: OrdersPage }];
                const ONLY_GUARDED: Routes = [{ path: 'home', component: HomePage }];
                export const ownerRoutes = (): Routes => [
                  { path: '', canMatch: [signedInGuard], children: [...CHILDREN] },
                ];
                export const more: Routes = [
                  { path: 'more', component: HomePage, canMatch: [signedInGuard],
                    children: ONLY_GUARDED },
                ];
                """);
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points ui routes");
        assertTrue(out.contains("/orders -> OrdersPage  [guard signedInGuard; not mounted]"), out);
        assertFalse(out.contains("/orders -> OrdersPage  [not mounted]"), out);
        assertTrue(out.contains("/more/home -> HomePage  [guard signedInGuard; not mounted]"), out);
        assertFalse(out.contains("/home -> HomePage  [not mounted]"), out);
    }
}
