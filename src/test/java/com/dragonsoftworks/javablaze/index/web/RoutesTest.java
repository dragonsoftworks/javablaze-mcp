package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** React Router routes: elements, objects, nesting, index and lazy routes. */
class RoutesTest {

    @Test
    void fixtureRows() throws Exception {
        Path root = Path.of(RoutesTest.class.getResource("/fixtures/react-router").toURI());
        List<String> rows =
                WebIndex.build(
                                Syntax.standard(),
                                root,
                                List.of(
                                        "src/App.tsx",
                                        "src/router.tsx",
                                        "src/pages/Home.tsx",
                                        "src/cross.tsx",
                                        "src/notroute.tsx",
                                        "src/admin/Admin.tsx",
                                        "src/admin/Area.tsx",
                                        "src/admin/settings.tsx",
                                        "src/admin/dyn.tsx"))
                        .uiRoutes()
                        .stream()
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
                        .toList();
        assertEquals(
                List.of(
                        "/ Layout@null src/App.tsx:7",
                        "/ Home@src/pages/Home.tsx src/App.tsx:8",
                        "/orders Orders@null src/App.tsx:9",
                        "/orders/:id OrderView@null src/App.tsx:10",
                        "/reports Home@src/pages/Home.tsx src/App.tsx:21",
                        "/old Orders@null src/App.tsx:22",
                        "/panel/members Members@null src/admin/Admin.tsx:5",
                        "/area Start@null src/admin/Area.tsx:6",
                        "/area/teams Teams@null src/admin/Area.tsx:7",
                        "/area/teams/:id Split@null src/admin/Area.tsx:8",
                        "/loose Loose@null src/admin/dyn.tsx:2",
                        "/cfg/general General@null src/admin/settings.tsx:3",
                        "/panel Admin@src/admin/Admin.tsx src/cross.tsx:10",
                        "/panel/inline Panel@null src/cross.tsx:11",
                        "/conf Panel@null src/cross.tsx:13",
                        "/area/* Area@src/admin/Area.tsx src/cross.tsx:14",
                        "/dyn Panel@null src/cross.tsx:15",
                        "/cfg Cfg@null src/cross.tsx:20",
                        "/admin Shell@null src/router.tsx:4",
                        "/admin Dash@null src/router.tsx:8",
                        "/admin/users Users@src/pages/Users.tsx src/router.tsx:9"),
                rows);
    }

    @Test
    void theChildrenOfARouteWithTwoParentsGiveNoRow(@TempDir Path root) throws Exception {
        String link =
                """
                import { Panel } from './Panel';
                export const x = <Route path="/%s/*" element={<Panel />} />;
                """;
        Files.writeString(root.resolve("A.tsx"), link.formatted("a"));
        Files.writeString(root.resolve("B.tsx"), link.formatted("b"));
        Files.writeString(
                root.resolve("Panel.tsx"),
                """
                export function Panel() {
                  return <Route path="sub" element={<Sub />}>
                    <Route path="deep" element={<Deep />} />
                  </Route>;
                }
                """);
        List<String> paths =
                WebIndex.build(Syntax.standard(), root, List.of("A.tsx", "B.tsx", "Panel.tsx"))
                        .uiRoutes()
                        .stream()
                        .map(r -> r.path())
                        .sorted()
                        .toList();
        assertEquals(List.of("/a/*", "/b/*"), paths);
    }

    @Test
    void aPathFromAConstantObjectAssertedAsConstIsRead(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("App.tsx"),
                """
                import { createBrowserRouter } from 'react-router-dom';
                const E = { HOME: '/home' } as const;
                export const router = createBrowserRouter([{ path: E.HOME, Component: Home }]);
                """);
        List<String> paths =
                WebIndex.build(Syntax.standard(), root, List.of("App.tsx")).uiRoutes().stream()
                        .map(r -> r.path() + " " + r.component())
                        .toList();
        assertEquals(List.of("/home Home"), paths);
    }

    private static List<String> rows(Path root, String... files) {
        return WebIndex.build(Syntax.standard(), root, List.of(files)).uiRoutes().stream()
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
    }

    @Test
    void routeObjectsReadTheirPathsChildrenAndWrappers(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("App.tsx"),
                """
                import { createBrowserRouter, Suspense } from 'react-router-dom';

                const routes = [
                  { path: 'orders/', element: <Orders /> },
                  { path: '/layout', Component: Layout, children: [{ index: true, element: <Home /> }] },
                  { element: <Shell />, children: [{ path: 'nested', element: <Home /> }] },
                  { path: '/empty' },
                  { path: '/susp', element: <Suspense fallback={<Spinner />}><Home /></Suspense> },
                  { path: '/frag', element: <><Home /></> },
                  { path: '/box', element: <Layout>{title}</Layout> },
                  { path: '/multi', element: <Layout><Header /><Outlet /></Layout> },
                  { path: '/member', element: <Ui.Layout /> },
                  { path: '/wrap', element: <Guard><Layout><Home /></Layout></Guard> },
                ];
                export const router = createBrowserRouter(routes);
                """);
        Files.writeString(root.resolve("page.html"), "<div>page</div>\n");
        Files.writeString(root.resolve("notes.md"), "notes\n");
        assertEquals(
                List.of(
                        "/box Layout@null App.tsx:10",
                        "/frag Home@null App.tsx:9",
                        "/layout Home@null App.tsx:5",
                        "/layout Layout@null App.tsx:5",
                        "/member Ui.Layout@null App.tsx:12",
                        "/multi Layout@null App.tsx:11",
                        "/nested Home@null App.tsx:6",
                        "/orders Orders@null App.tsx:4",
                        "/susp Home@null App.tsx:8",
                        "/wrap Home@null App.tsx:13"),
                rows(root, "App.tsx", "page.html", "notes.md"));
    }

    @Test
    void routeElementAttributesAndWrapperFormsAreRead(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("App.tsx"),
                """
                import { Route, Routes, Suspense } from 'react-router-dom';
                export const App = () => (
                  <Routes>
                    <Route path="/x" element={<Home />} />
                    <Route path="/pel" element={<Layout>{title}</Layout>} />
                    <Route path="/multi" element={<Layout><Header /><Outlet /></Layout>} />
                    <Route index element={<Home />} />
                    <Route index={true} element={<Start />} />
                    <Route index={false} path="/not-index" element={<Other />} />
                    <Route path="/s" element={<Suspense fallback={<Spinner />}><Home /></Suspense>} />
                    <Route path="/f" element={<><Home /></>} />
                    <Route path="/m" element={<Ui.Layout />} />
                  </Routes>
                );
                """);
        assertEquals(
                List.of(
                        "/ Home@null App.tsx:7",
                        "/ Start@null App.tsx:8",
                        "/f Home@null App.tsx:11",
                        "/m Ui.Layout@null App.tsx:12",
                        "/multi Layout@null App.tsx:6",
                        "/not-index Other@null App.tsx:9",
                        "/pel Layout@null App.tsx:5",
                        "/s Home@null App.tsx:10",
                        "/x Home@null App.tsx:4"),
                rows(root, "App.tsx"));
    }

    @Test
    void childrenFromOneConstantLinkToTheirParentOnly(@TempDir Path root) throws Exception {
        Files.createDirectories(root.resolve("routes"));
        Files.writeString(
                root.resolve("routes/admin.tsx"),
                """
                export const adminRoutes = [
                  { path: 'users', element: <AdminUsers /> },
                ];
                export const sharedRoutes = [
                  { path: 'shared', element: <AdminShared /> },
                ];
                """);
        Files.writeString(
                root.resolve("App.tsx"),
                """
                import { createBrowserRouter } from 'react-router-dom';
                import { adminRoutes } from './routes/admin';
                export const router = createBrowserRouter([
                  { path: '/admin', element: <AdminLayout />, children: adminRoutes },
                ]);
                """);
        assertEquals(
                List.of(
                        "/admin AdminLayout@null App.tsx:4",
                        "/admin/users AdminUsers@null routes/admin.tsx:2"),
                rows(root, "App.tsx", "routes/admin.tsx"));
    }

    @Test
    void aMemberExpressionComponentIsRead(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("App.tsx"),
                """
                import { createBrowserRouter } from 'react-router-dom';
                export const router = createBrowserRouter([
                  { path: '/admin', Component: Layouts.Admin },
                ]);
                """);
        assertEquals(List.of("/admin Layouts.Admin@null App.tsx:3"), rows(root, "App.tsx"));
    }

    @Test
    void routesWhoseComponentsLinkEachOtherGiveNoRow(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("A.tsx"),
                """
                import { Route } from 'react-router-dom';
                import { B } from './B';
                export function A() { return <Route path="/a" element={<B />} />; }
                """);
        Files.writeString(
                root.resolve("B.tsx"),
                """
                import { Route } from 'react-router-dom';
                import { A } from './A';
                export function B() { return <Route path="/b" element={<A />} />; }
                """);
        assertEquals(List.of(), rows(root, "A.tsx", "B.tsx"));
    }

    @Test
    void aPathFromAnEnumIsRead(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("paths.ts"),
                """
                export enum AppRoutes { Orders = 'orders', Order = `${Orders}/:id` }
                export const enum Fixed { Users = '/users' }
                enum Late { Tags = '/tags' }
                export { Late };
                """);
        Files.writeString(
                root.resolve("App.tsx"),
                """
                import { createBrowserRouter } from 'react-router-dom';
                import { AppRoutes, Fixed, Late } from './paths';
                enum Local { Home = '/home' }
                export const router = createBrowserRouter([
                  { path: AppRoutes.Orders, element: <Orders /> },
                  { path: `${AppRoutes.Orders}/:id`, element: <Order /> },
                  { path: Fixed.Users, element: <Users /> },
                  { path: Late.Tags, element: <Tags /> },
                ]);
                export const x = <Route path={Local.Home} element={<Home />} />;
                """);
        List<String> paths =
                WebIndex.build(Syntax.standard(), root, List.of("App.tsx", "paths.ts"))
                        .uiRoutes()
                        .stream()
                        .map(r -> r.path() + " " + r.component())
                        .toList();
        assertEquals(
                List.of(
                        "/orders Orders",
                        "/orders/:id Order",
                        "/users Users",
                        "/tags Tags",
                        "/home Home"),
                paths);
    }
}
