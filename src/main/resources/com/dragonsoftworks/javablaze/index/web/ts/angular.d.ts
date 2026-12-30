// The parts of Angular that a declaration can say; Library knows inject, signals and queries.
import { MonoTypeOperatorFunction, Observable, Subject } from 'rxjs';

export interface Type<T> {
  new (...args: any[]): T;
}
export declare class ViewContainerRef {
  createComponent<T>(component: Type<T>, options?: any): ComponentRef<T>;
}
export declare function createComponent<T>(component: Type<T>, options: any): ComponentRef<T>;

export interface OutputRef<T> {
  subscribe(callback: (value: T) => void): any;
}
export interface OutputEmitterRef<T> extends OutputRef<T> {
  emit(value?: T): void;
}
export declare class EventEmitter<T> extends Subject<T> {
  constructor(async?: boolean);
  emit(value?: T): void;
}
export declare function output<T>(options?: any): OutputEmitterRef<T>;
export declare function outputFromObservable<T>(source: Observable<T>, options?: any): OutputRef<T>;
export declare function outputToObservable<T>(source: OutputRef<T>): Observable<T>;

export declare function linkedSignal<S, D>(
  options:
    | (() => D)
    | { source: () => S; computation: (source: S, previous: { source: S; value: D }) => D },
  equal?: any,
): Signal<D>;
export declare function linkedSignal<D>(computation: () => D, equal?: any): Signal<D>;

export interface ResourceLoaderParams<R> {
  params: R;
  request: R;
  abortSignal: any;
}
export interface ResourceOptions<T, R> {
  params?: () => R;
  request?: () => R;
  loader?: (params: ResourceLoaderParams<R>) => Observable<T> | Promise<T>;
  stream?: (params: ResourceLoaderParams<R>) => Observable<T> | Promise<T>;
  defaultValue?: T;
}
export interface Resource<T> {
  value: Signal<T>;
  isLoading: Signal<boolean>;
  error: Signal<unknown>;
  status: Signal<unknown>;
}
export interface ResourceRef<T> extends Resource<T> {
  set(value: T): void;
  update(change: (value: T) => T): void;
  asReadonly(): Resource<T>;
}
export interface WritableResource<T> extends ResourceRef<T> {}
export interface HttpResourceRef<T> extends ResourceRef<T> {}
export declare function resource<T, R>(options: ResourceOptions<T, R>): ResourceRef<T>;
export declare function rxResource<T, R>(options: ResourceOptions<T, R>): ResourceRef<T>;
export declare function httpResource<T>(request: any, options?: any): HttpResourceRef<T>;

export declare function toSignal<T>(source: Observable<T>, options?: any): Signal<T>;
export declare function toObservable<T>(source: () => T, options?: any): Observable<T>;
export declare function takeUntilDestroyed<T>(destroy?: any): MonoTypeOperatorFunction<T>;

export interface HttpResponse<T> {
  body: T;
  status: number;
  statusText: string;
  headers: any;
  url: string;
  ok: boolean;
}
/** The other events hold nothing of the body. */
export type HttpEvent<T> = HttpResponse<T>;

export declare class HttpClient {
  request<T>(method: any, url: string, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  request<T>(method: any, url: string, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  request<T>(method: any, url?: string, options?: any): Observable<T>;
  get<T>(url: string, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  get<T>(url: string, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  get<T>(url: string, options?: any): Observable<T>;
  delete<T>(url: string, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  delete<T>(url: string, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  delete<T>(url: string, options?: any): Observable<T>;
  head<T>(url: string, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  head<T>(url: string, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  head<T>(url: string, options?: any): Observable<T>;
  options<T>(url: string, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  options<T>(url: string, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  options<T>(url: string, options?: any): Observable<T>;
  jsonp<T>(url: string, callback: string): Observable<T>;
  post<T>(url: string, body: any, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  post<T>(url: string, body: any, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  post<T>(url: string, body: any, options?: any): Observable<T>;
  put<T>(url: string, body: any, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  put<T>(url: string, body: any, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  put<T>(url: string, body: any, options?: any): Observable<T>;
  patch<T>(url: string, body: any, options: { observe: 'events' }): Observable<HttpEvent<T>>;
  patch<T>(url: string, body: any, options: { observe: 'response' }): Observable<HttpResponse<T>>;
  patch<T>(url: string, body: any, options?: any): Observable<T>;
}

export declare class AsyncPipe {
  transform<T>(value: Observable<T> | Promise<T>): T;
}
export declare class SlicePipe {
  transform<T>(value: T, start: number, end?: number): T;
}
export interface KeyValue<K, V> {
  key: K;
  value: V;
}
export declare class KeyValuePipe {
  transform<K, V>(
    input: Record<K, V> | ReadonlyMap<K, V>,
    compareFn?: ((a: KeyValue<K, V>, b: KeyValue<K, V>) => number) | null,
  ): Array<KeyValue<K, V>>;
}
