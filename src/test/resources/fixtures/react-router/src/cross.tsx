import { Route, Routes } from 'react-router-dom';
import { Admin } from './admin/Admin';
import { settingsRoutes } from './admin/settings';
import { dyn } from './admin/dyn';

const Area = React.lazy(() => import('./admin/Area'));

export const Top = () => (
  <Routes>
    <Route path="/panel" element={<Admin />}>
      <Route path="inline" element={<Panel />} />
    </Route>
    <Route path="/conf" element={<Panel />} children={settingsRoutes} />
    <Route path="/area/*" element={<Guard><Area /></Guard>} />
    <Route path="/dyn" element={<Panel />} children={dyn()} />
  </Routes>
);

export const objs = createBrowserRouter([
  { path: '/cfg', element: <Cfg />, children: settingsRoutes },
]);
