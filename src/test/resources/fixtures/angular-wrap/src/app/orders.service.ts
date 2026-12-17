import { inject, Injectable } from '@angular/core';
import { ApiService } from './api.service';

@Injectable({ providedIn: 'root' })
export class OrdersService {
  constructor(private api: ApiService) {}

  load() {
    return this.api.get('/api/orders');
  }

  save() {
    return this.api.send('/api/orders', {});
  }

  one(id: string) {
    return this.api.get(`/api/orders/${id}`, { params: {} });
  }

  viaThis() {
    return this.again('/api/again');
  }

  again(path: string) {
    return this.api.get(path);
  }
}

@Injectable({ providedIn: 'root' })
export class Pinger {
  private api = inject(ApiService);

  ping() {
    return this.api.get('/api/ping');
  }
}

export class Stranger {
  constructor(private api: Unknown) {}

  call() {
    return this.api.get('/api/stranger');
  }
}
