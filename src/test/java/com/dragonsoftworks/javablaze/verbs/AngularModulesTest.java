package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** What Angular modules, lazy loaders and selectors put on the screen. */
class AngularModulesTest {

    @TempDir private Path root;

    @BeforeEach
    void pages() throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/router\": \"17.0.0\" } }");
        for (String name : List.of("Home", "Orders", "Order", "Admin", "User", "Help")) {
            write(
                    name.toLowerCase(Locale.ROOT) + ".page.ts",
                    "export class %sPage {}\nexport default %sPage;\n".formatted(name, name));
        }
    }

    private void adminModules() throws Exception {
        write(
                "admin.module.ts",
                """
                import { NgModule } from '@angular/core';
                import { CommonModule } from '@angular/common';
                import { AdminRoutingModule } from './admin-routing.module';
                const SHARED = [CommonModule, AdminRoutingModule];
                @NgModule({ imports: [...SHARED] })
                export class AdminModule {}
                """);
        write(
                "admin-routing.module.ts",
                """
                import { NgModule } from '@angular/core';
                import { RouterModule } from '@angular/router';
                import { AdminPage } from './admin.page';
                import { UserPage } from './user.page';
                @NgModule({
                  imports: [RouterModule.forChild([
                    { path: '', component: AdminPage },
                    { path: 'users/:id', component: UserPage },
                  ])],
                  exports: [RouterModule],
                })
                export class AdminRoutingModule {}
                """);
    }

    @Test
    void theRoutesOfAModuleStandWhereItIsLoadedOrImported() throws Exception {
        write(
                "app.module.ts",
                """
                import { NgModule } from '@angular/core';
                import { RouterModule, Routes } from '@angular/router';
                import { BrowserModule } from '@angular/platform-browser';
                import { HomePage } from './home.page';
                import { OrdersModule } from './orders.module';
                const routes: Routes = [
                  { path: '', component: HomePage, pathMatch: 'full' },
                  { path: 'admin', canLoad: [AuthGuard], loadChildren: () => import('./admin.module').then(m => m.AdminModule) },
                  { path: 'old', redirectTo: '' },
                ];
                @NgModule({ imports: [RouterModule.forRoot(routes, { useHash: true })], exports: [RouterModule] })
                export class AppRoutingModule {}
                @NgModule({ imports: [BrowserModule, OrdersModule, AppRoutingModule], bootstrap: [HomePage] })
                export class AppModule {}
                """);
        write(
                "orders.module.ts",
                """
                import { NgModule } from '@angular/core';
                import { RouterModule, Routes } from '@angular/router';
                import { OrdersPage } from './orders.page';
                import { OrderPage } from './order.page';
                const routes: Routes = [
                  { path: 'orders', children: [
                    { path: '', component: OrdersPage },
                    { path: ':id', component: OrderPage },
                  ] },
                ];
                @NgModule({ declarations: [OrdersPage, OrderPage], imports: [RouterModule.forChild(routes)] })
                export class OrdersModule {}
                """);
        adminModules();
        assertScreens(
                """
                ui routes (5)
                  web/src/app/admin-routing.module.ts:7  /admin -> AdminPage  [guard AuthGuard]
                  web/src/app/admin-routing.module.ts:8  /admin/users/:id -> UserPage  [guard AuthGuard]
                  web/src/app/app.module.ts:7  / -> HomePage
                  web/src/app/orders.module.ts:7  /orders -> OrdersPage
                  web/src/app/orders.module.ts:8  /orders/:id -> OrderPage
                """);
    }

    @Test
    void aLoaderGivesItsPageHoweverItIsWritten() throws Exception {
        write(
                "app.routes.ts",
                """
                import { Routes, Route, provideRouter } from '@angular/router';
                import { HomePage } from './home.page';
                import { HelpPage } from './help.page';
                const HELP = [{ path: 'help', component: HelpPage }] satisfies Routes;
                const routes = [
                  { component: HomePage, children: [
                    { path: 'a', loadComponent: () => import('./orders.page').then(m => m.OrdersPage) },
                    { path: 'b', loadComponent: () => import('./orders.page').then(({ OrdersPage }) => OrdersPage) },
                    { path: 'c', loadComponent: async () => (await import('./orders.page')).OrdersPage },
                    { path: 'd', loadComponent: () => import('./orders.page') },
                    { path: 'e', loadComponent: async () => { const m = await import('./orders.page'); return m.OrdersPage; } },
                  ] },
                  { path: 'f', loadChildren: () => import('./user.routes') },
                  { path: 'g', loadChildren: () => import('./user.routes').then(m => m.named) },
                  { path: 'h', loadChildren: () => HELP },
                  { path: 'i', outlet: 'side', component: HelpPage },
                  ...HELP,
                ] as Route[];
                export const appConfig = { providers: [provideRouter(routes)] };
                """);
        write(
                "user.routes.ts",
                """
                import { Routes } from '@angular/router';
                import { UserPage } from './user.page';
                export const named = [{ path: 'one', component: UserPage }] as Routes;
                export default [{ path: '', component: UserPage }] satisfies Routes;
                """);
        assertScreens(
                """
                ui routes (11)
                  web/src/app/app.routes.ts:4  /h/help -> HelpPage
                  web/src/app/app.routes.ts:4  /help -> HelpPage
                  web/src/app/app.routes.ts:6  / -> HomePage
                  web/src/app/app.routes.ts:7  /a -> OrdersPage
                  web/src/app/app.routes.ts:8  /b -> OrdersPage
                  web/src/app/app.routes.ts:9  /c -> OrdersPage
                  web/src/app/app.routes.ts:10  /d -> OrdersPage
                  web/src/app/app.routes.ts:11  /e -> OrdersPage
                  web/src/app/app.routes.ts:16  /i -> HelpPage
                  web/src/app/user.routes.ts:3  /g/one -> UserPage
                  web/src/app/user.routes.ts:4  /f -> UserPage
                """);
    }

    @Test
    void aTableIsKnownByItsTypeHoweverItIsWritten() throws Exception {
        write(
                "tables.ts",
                """
                import { Routes, Route } from '@angular/router';
                import { HomePage } from './home.page';
                import { AdminPage } from './admin.page';
                export const a: Array<Route> = [{ path: 'a', component: HomePage, canActivate: [auth.signedIn, (r) => true] }];
                export const b: readonly Route[] = [{ path: 'b', component: HomePage, canActivate: [signedIn, services['x']] as any[] }];
                export const c = ([{ path: 'c', component: HomePage, canActivate: [...[one, two(3)]] }] satisfies Routes);
                export const d = function (): Route[] { return [{ path: 'd', component: big ? HomePage : AdminPage }]; };
                export const e: Array<Crumb> = [{ path: 'e', component: HomePage }];
                export const f = [{ path: 'f', component: HomePage }];
                export const g: Crumb[] = [{ path: 'g', component: HomePage }];
                """);
        assertScreens(
                """
                ui routes (5)
                  web/src/app/tables.ts:4  /a -> HomePage  [guard signedIn, inline]
                  web/src/app/tables.ts:5  /b -> HomePage  [guard signedIn, unread]
                  web/src/app/tables.ts:6  /c -> HomePage  [guard one, two]
                  web/src/app/tables.ts:7  /d -> AdminPage
                  web/src/app/tables.ts:7  /d -> HomePage
                """);
    }

    private static final String PARTS =
            """
            import { Component, Directive, EventEmitter, Input, NgModule, Output, Pipe, forwardRef, input } from '@angular/core';
            @Directive({ selector: '[appTip]' }) export class Tip { @Input() appTip = ''; }
            @Directive({ selector: 'button[appIcon], a[appIcon]' }) export class Icon {}
            @Directive({ selector: '.fancy' }) export class Fancy {}
            @Directive({ selector: 'input[type=checkbox]' }) export class Check {}
            @Directive({ selector: 'input:not([type=checkbox])' }) export class Field {}
            @Directive() export abstract class Base { @Input() title = ''; @Output() done = new EventEmitter<string>(); }
            @Component({ selector: 'app-card', template: '' }) export class Card extends Base { size = input(1); }
            @Component({ selector: 'app-note', template: '' }) export class Note { @Input() title = ''; }
            @Component({ selector: 'app-hidden', template: '' }) export class Hidden {}
            const PARTS = [Tip, Icon, Fancy, Check, Field];
            @NgModule({ declarations: [...PARTS, Card, Hidden], exports: [PARTS, forwardRef(() => Card)] })
            export class PartsModule { static forRoot() { return { ngModule: PartsModule, providers: [] }; } }
            @NgModule({ exports: [PartsModule] }) export class SharedModule {}
            """;

    private void page() throws Exception {
        write("parts/parts.ts", PARTS);
        write(
                "page/page.ts",
                """
                import { Component, NgModule } from '@angular/core';
                import { PartsModule, SharedModule, Note } from '../parts/parts';
                @Component({ selector: 'app-page', templateUrl: '../views/page.html', host: { '(click)': 'close()', '[class.on]': 'open' } })
                export class Page { open = false; close() {} ready(s: string) {} }
                @Component({ selector: 'app-side', template: `
                  <a appIcon></a>
                  <app-card title="x"></app-card>`, imports: [PartsModule.forRoot()] })
                export class Side {}
                @Component({ selector: 'app-bare', template: '<app-card title="x"/><a appIcon></a>' })
                export class Bare {}
                @NgModule({ declarations: [Page], imports: [SharedModule] }) export class PageModule {}
                """);
        write(
                "views/page.html",
                """
                <button appIcon [appTip]="'a'">x</button>
                <div appIcon class="big fancy"></div>
                <input type="checkbox">
                <input type="text">
                <app-card [title]="'t'" (done)="ready($event)" [size]="2"/>
                <app-note title="n"/>
                <app-hidden/>
                """);
    }

    @Test
    void aSelectorMatchesByElementAttributeValueAndClass() throws Exception {
        page();
        assertUsers("Tip", "page.html:1  Page");
        assertUsers("Icon", "page.ts:6  Side", "page.html:1  Page");
        assertUsers("Fancy", "page.html:2  Page");
        assertUsers("Check", "page.html:3  Page");
        assertUsers("Field", "page.html:4  Page");
        assertUsers("Card", "page.ts:7  Side", "page.html:5  Page");
        assertUsers("Note");
        assertUsers("Hidden");
    }

    @Test
    void aMemberOfTheBaseIsBoundOnTheComponentThatInheritsIt() throws Exception {
        page();
        assertUsers("Base.title", "page.ts:7  Side", "page.html:5  Page");
        assertUsers("Note.title");
        assertUsers("Base.done", "page.html:5  Page");
        assertUsers("Card.size", "page.html:5  Page");
        assertUsers("Tip.appTip", "page.html:1  Page");
        assertUsers("Page.ready", "page.html:5  Page");
        assertUsers("Page.close", "page.ts:3  Page");
        assertUsers("Page.open", "page.ts:3  Page");
    }

    /** The templates that use a target, by the end of their rows. */
    private void assertUsers(String target, String... rows) throws Exception {
        String got =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by " + target));
        assertEquals(
                List.of(rows),
                got.lines()
                        .filter(l -> l.contains("[template]"))
                        .map(l -> l.replaceAll("^.*/|  \\[.*$", ""))
                        .toList(),
                target + "\n" + got);
    }

    private void assertScreens(String expected) throws Exception {
        assertEquals(
                expected.strip(),
                FlatRows.of(
                                new Grammar(SourceIndex.build(root, 2))
                                        .answer("entry_points ui routes"))
                        .strip());
    }

    private void write(String file, String text) throws Exception {
        Fixtures.write(root, "web/src/app/" + file, text);
    }
}
