import axios from 'axios';

export const http = axios.create({ baseURL: '/api' });

export function getOrder(id: number): Promise<unknown> {
  return http.get(`/orders/${id}`);
}
