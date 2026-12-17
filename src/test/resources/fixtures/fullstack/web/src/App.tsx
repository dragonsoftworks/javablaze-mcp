import { Route, Routes } from 'react-router-dom';

export function Orders() {
  const load = async (id: number): Promise<void> => {
    await fetch(`/api/orders/${id}`);
  };
  const save = async (): Promise<void> => {
    await fetch('/api/orders', { method: 'POST' });
  };
  const nothing = async (): Promise<void> => {
    await fetch('/api/invoices');
  };
  return <button onClick={() => { load(1); save(); nothing(); }}>go</button>;
}

export const App = () => (
  <Routes>
    <Route path="/orders" element={<Orders />} />
  </Routes>
);
