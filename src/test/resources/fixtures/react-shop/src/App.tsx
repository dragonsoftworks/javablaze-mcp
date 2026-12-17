import { useEffect, useState } from 'react';
import { Link, Route, Routes } from 'react-router-dom';

export function Orders() {
  const [orders, setOrders] = useState<Order[]>([]);
  const load = async (id: number): Promise<void> => {
    const res = await fetch(`/api/orders/${id}`);
    setOrders(await res.json());
  };
  useEffect(() => { load(1); }, []);
  return <ul>{orders.map(o => <li key={o.id}><Link to={`/orders/${o.id}`}>{o.name}</Link></li>)}</ul>;
}

export const App = () => (
  <Routes>
    <Route path="/orders" element={<Orders />} />
  </Routes>
);

interface Order { id: number; name: string }
