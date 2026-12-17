import { Route, Routes } from 'react-router-dom';
import { Home } from './pages/Home';
import { Layout } from './Layout';

export const App = () => (
  <Routes>
    <Route path="/" element={<Layout />}>
      <Route index element={<Home />} />
      <Route path="orders" element={<Orders />}>
        <Route path=":id" Component={OrderView} />
      </Route>
      <Route path={base + '/x'} element={<Home />} />
    </Route>
  </Routes>
);

const REPORTS = '/reports';

export const Legacy = () => (
  <Switch>
    <Route path={REPORTS} render={() => <Home />} />
    <Route exact path="/old" component={Orders} />
  </Switch>
);
