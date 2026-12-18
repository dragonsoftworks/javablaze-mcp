import { useEffect, useState } from 'react';
import { createOrder, getOrder, type Customer, type Order } from '../api/orders';

export function OrdersPage() {
  const [order, setOrder] = useState<Order | null>(null);

  useEffect(() => {
    getOrder(1).then(setOrder);
  }, []);

  const submit = async (customer: Customer) => {
    setOrder(await createOrder(customer));
  };

  return (
    <button onClick={() => submit({ id: 1, name: 'Ada' })}>
      {order ? order.id : 'new'}
    </button>
  );
}
