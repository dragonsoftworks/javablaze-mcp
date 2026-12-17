export function ping() {
  return fetch('/api/ping', { method: 'POST' });
}
