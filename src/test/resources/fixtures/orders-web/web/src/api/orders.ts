export interface Customer {
  id: number;
  name: string;
}

export interface Order {
  id: number;
}

export async function getOrder(id: number): Promise<Order> {
  const response = await fetch(`/api/orders/${id}`);
  return response.json();
}

export async function createOrder(customer: Customer): Promise<Order> {
  const response = await fetch('/api/orders', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(customer),
  });
  return response.json();
}
