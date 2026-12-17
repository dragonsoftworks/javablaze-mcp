import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { environment } from '../environments/environment';

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly prefix = '/v2';
  private moved = '/old';

  constructor(private http: HttpClient) {
    this.moved = '/new';
  }

  get<T>(url: string, options?: object) {
    return this.http.get<T>(url, options);
  }

  send(url: string, body: unknown) {
    return this.http.request('POST', url, { body });
  }

  list() {
    return this.http.get(`${environment.apiUrl}/things`, { observe: 'response' });
  }

  hubbed() {
    return this.http.get(`${environment.hub}/hub/items`);
  }

  prefixed(id: string) {
    return this.http.get(`${this.prefix}/items/${id}`);
  }

  shifted() {
    return this.http.get(`${this.moved}/items`);
  }

  raw(id: string, method: string) {
    this.http.request('GET', '/api/raw');
    this.http.request('DELETE', `/api/raw/${id}`);
    return this.http.request(method, '/api/dynamic');
  }
}
