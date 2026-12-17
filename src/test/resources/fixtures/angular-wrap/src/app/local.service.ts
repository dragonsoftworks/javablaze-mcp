import { HttpClient } from '@angular/common/http';

export class LocalService {
  constructor(private http: HttpClient) {}

  find(id: string, type?: string) {
    let url = `/api/things/${id}`;
    if (type) {
      url += `?type=${type}`;
    }
    return this.http.get(url);
  }

  query(id: string, a?: string) {
    let url = `/api/things/${id}/q`;
    url = a ? `${url}?a=${a}` : url;
    return this.http.get(url);
  }

  branchy(flag: boolean) {
    let url = '/api/a';
    if (flag) {
      url = '/api/b';
    }
    return this.http.get(url);
  }

  deeper(flag: boolean) {
    let url = '/api/c';
    if (flag) {
      url += '/more';
    }
    return this.http.get(url);
  }

  shadowed() {
    const url = '/x';
    const f = () => {
      const url = '/y';
      return url;
    };
    return this.http.get(url);
  }

  fixed(id: string) {
    const url = `/api/fixed/${id}`;
    return this.http.delete(url, { headers: {} });
  }
}
