package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.index.web.ts.Symbols;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Angular routes: arrays, children, lazy components and modules, constants, a negative case. */
class AngularRoutesTest {

    @Test
    void fixtureRows() throws Exception {
        Path root =
                Path.of(AngularRoutesTest.class.getResource("/fixtures/angular-routes").toURI());
        List<String> files =
                List.of(
                        "src/app/app.routes.ts",
                        "src/app/main.ts",
                        "src/app/paths.ts",
                        "src/app/extra.routes.ts",
                        "src/app/users/users.routes.ts",
                        "src/app/admin/admin.module.ts",
                        "src/app/admin/admin-routing.module.ts",
                        "src/app/home.component.ts",
                        "src/app/lazy.component.ts",
                        "src/app/admin/panel.component.ts",
                        "src/app/users/list.component.ts",
                        "src/app/users/detail.component.ts",
                        "src/app/notroute.ts");
        List<String> rows =
                new Symbols(Syntax.standard(), root, files, List.of())
                        .screens().stream()
                                .map(r ->
                                        r.path()
                                                + " "
                                                + r.component()
                                                + "@"
                                                + r.componentFile()
                                                + " "
                                                + r.file()
                                                + ":"
                                                + r.line())
                                .sorted()
                                .toList();
        assertEquals(
                List.of(
                        "/ HomeComponent@src/app/home.component.ts src/app/app.routes.ts:7",
                        "/** HomeComponent@src/app/home.component.ts src/app/app.routes.ts:15",
                        "/about HomeComponent@src/app/home.component.ts src/app/app.routes.ts:9",
                        "/admin/panel PanelComponent@src/app/admin/panel.component.ts"
                                + " src/app/admin/admin-routing.module.ts:5",
                        "/lazy LazyComponent@src/app/lazy.component.ts src/app/app.routes.ts:13",
                        "/sec HomeComponent@src/app/home.component.ts src/app/app.routes.ts:14",
                        "/sec/extra HomeComponent@src/app/home.component.ts"
                                + " src/app/extra.routes.ts:4",
                        "/users ListComponent@src/app/users/list.component.ts"
                                + " src/app/users/users.routes.ts:6",
                        "/users/:id DetailComponent@src/app/users/detail.component.ts"
                                + " src/app/users/users.routes.ts:7"),
                rows);
    }

    @Test
    void aPathFromAnEnumIsRead(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("paths.ts"),
                "export enum AppRoutes { Orders = 'orders', 'All' = 'all' }\n");
        Files.writeString(
                root.resolve("app.routes.ts"),
                """
                import { Routes } from '@angular/router';
                import { AppRoutes } from './paths';
                enum Local { Home = 'home', Count = 1 }
                export const routes: Routes = [
                  { path: AppRoutes.Orders, component: OrdersComponent },
                  { path: `${AppRoutes.Orders}/:id`, component: OrderComponent },
                  { path: AppRoutes.All, component: AllComponent },
                  { path: Local.Home, component: HomeComponent },
                  { path: Local.Count, component: CountComponent },
                ];
                """);
        List<String> rows =
                new Symbols(
                                Syntax.standard(),
                                root,
                                List.of("app.routes.ts", "paths.ts"),
                                List.of())
                        .screens().stream().map(r -> r.path() + " " + r.component()).toList();
        assertEquals(
                List.of(
                        "/orders OrdersComponent",
                        "/orders/:id OrderComponent",
                        "/all AllComponent",
                        "/home HomeComponent"),
                rows);
    }
}
