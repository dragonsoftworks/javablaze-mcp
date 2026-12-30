export type ObservableInput<T> = Observable<T> | Promise<T> | Iterable<T>;
export type ObservedValueOf<O> = O extends ObservableInput<infer T> ? T : never;
export type OperatorFunction<T, R> = (source: Observable<T>) => Observable<R>;
export type MonoTypeOperatorFunction<T> = (source: Observable<T>) => Observable<T>;
export type UnaryFunction<T, R> = (source: T) => R;

export interface Observer<T> {
  next: (value: T) => void;
  error: (error: any) => void;
  complete: () => void;
}

export interface Subscriber<T> {
  next(value?: T): void;
  error(error?: any): void;
  complete(): void;
}

export declare class Subscription {
  add(teardown: any): void;
  unsubscribe(): void;
}

export declare class Observable<T> {
  constructor(subscribe?: (subscriber: Subscriber<T>) => any);
  subscribe(
    next?: Observer<T> | ((value: T) => void),
    error?: (error: any) => void,
    complete?: () => void,
  ): Subscription;
  forEach(next: (value: T) => void): Promise<void>;
  toPromise(): Promise<T>;
  pipe(): Observable<T>;
  pipe<A>(
    a: OperatorFunction<T, A>,
  ): Observable<A>;
  pipe<A, B>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
  ): Observable<B>;
  pipe<A, B, C>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
  ): Observable<C>;
  pipe<A, B, C, D>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
  ): Observable<D>;
  pipe<A, B, C, D, E>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
  ): Observable<E>;
  pipe<A, B, C, D, E, F>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
  ): Observable<F>;
  pipe<A, B, C, D, E, F, G>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
  ): Observable<G>;
  pipe<A, B, C, D, E, F, G, H>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
  ): Observable<H>;
  pipe<A, B, C, D, E, F, G, H, I>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
    i: OperatorFunction<H, I>,
  ): Observable<I>;
  pipe<A, B, C, D, E, F, G, H, I, J>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
    i: OperatorFunction<H, I>,
    j: OperatorFunction<I, J>,
  ): Observable<J>;
  pipe<A, B, C, D, E, F, G, H, I, J, K>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
    i: OperatorFunction<H, I>,
    j: OperatorFunction<I, J>,
    k: OperatorFunction<J, K>,
  ): Observable<K>;
  pipe<A, B, C, D, E, F, G, H, I, J, K, L>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
    i: OperatorFunction<H, I>,
    j: OperatorFunction<I, J>,
    k: OperatorFunction<J, K>,
    l: OperatorFunction<K, L>,
  ): Observable<L>;
  pipe<A, B, C, D, E, F, G, H, I, J, K, L, M>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
    i: OperatorFunction<H, I>,
    j: OperatorFunction<I, J>,
    k: OperatorFunction<J, K>,
    l: OperatorFunction<K, L>,
    m: OperatorFunction<L, M>,
  ): Observable<M>;
  pipe<A, B, C, D, E, F, G, H, I, J, K, L, M, N>(
    a: OperatorFunction<T, A>,
    b: OperatorFunction<A, B>,
    c: OperatorFunction<B, C>,
    d: OperatorFunction<C, D>,
    e: OperatorFunction<D, E>,
    f: OperatorFunction<E, F>,
    g: OperatorFunction<F, G>,
    h: OperatorFunction<G, H>,
    i: OperatorFunction<H, I>,
    j: OperatorFunction<I, J>,
    k: OperatorFunction<J, K>,
    l: OperatorFunction<K, L>,
    m: OperatorFunction<L, M>,
    n: OperatorFunction<M, N>,
  ): Observable<N>;
}

export declare class Subject<T> extends Observable<T> {
  next(value?: T): void;
  error(error: any): void;
  complete(): void;
  asObservable(): Observable<T>;
}
export declare class BehaviorSubject<T> extends Subject<T> {
  constructor(value: T);
  value: T;
  getValue(): T;
}
export declare class ReplaySubject<T> extends Subject<T> {}
export declare class AsyncSubject<T> extends Subject<T> {}
export declare class ConnectableObservable<T> extends Observable<T> {}
export declare class GroupedObservable<K, T> extends Observable<T> {
  key: K;
}

export declare const EMPTY: Observable<unknown>;
export declare const NEVER: Observable<unknown>;

export declare function of<T>(...values: T[]): Observable<T>;
export declare function from<T>(input: ObservableInput<T>, scheduler?: any): Observable<T>;
export declare function defer<T>(make: () => ObservableInput<T>): Observable<T>;
export declare function iif<A, B>(
  condition: () => boolean,
  yes: ObservableInput<A>,
  no: ObservableInput<B>,
): Observable<A | B>;
export declare function merge<T>(...sources: ObservableInput<T>[]): Observable<T>;
export declare function concat<T>(...sources: ObservableInput<T>[]): Observable<T>;
export declare function race<T>(...sources: ObservableInput<T>[]): Observable<T>;
export declare function fromEvent<T>(target: any, name: string, options?: any): Observable<T>;
export declare function interval(period: number): Observable<number>;
export declare function timer(due: any, period?: any): Observable<number>;
export declare function throwError(make: any): Observable<unknown>;
export declare function firstValueFrom<T>(source: Observable<T>, config?: any): Promise<T>;
export declare function lastValueFrom<T>(source: Observable<T>, config?: any): Promise<T>;
export declare function combineLatest<S>(
  sources: S,
): Observable<{ [K in keyof S]: ObservedValueOf<S[K]> }>;
export declare function combineLatest<A, B>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
): Observable<[A, B]>;
export declare function combineLatest<A, B, C>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
): Observable<[A, B, C]>;
export declare function combineLatest<A, B, C, D>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
): Observable<[A, B, C, D]>;
export declare function combineLatest<A, B, C, D, E>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
  e: ObservableInput<E>,
): Observable<[A, B, C, D, E]>;
export declare function combineLatest<A, B, C, D, E, F>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
  e: ObservableInput<E>,
  f: ObservableInput<F>,
): Observable<[A, B, C, D, E, F]>;
export declare function forkJoin<S>(
  sources: S,
): Observable<{ [K in keyof S]: ObservedValueOf<S[K]> }>;
export declare function forkJoin<A, B>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
): Observable<[A, B]>;
export declare function forkJoin<A, B, C>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
): Observable<[A, B, C]>;
export declare function forkJoin<A, B, C, D>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
): Observable<[A, B, C, D]>;
export declare function forkJoin<A, B, C, D, E>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
  e: ObservableInput<E>,
): Observable<[A, B, C, D, E]>;
export declare function forkJoin<A, B, C, D, E, F>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
  e: ObservableInput<E>,
  f: ObservableInput<F>,
): Observable<[A, B, C, D, E, F]>;
export declare function zip<S>(
  sources: S,
): Observable<{ [K in keyof S]: ObservedValueOf<S[K]> }>;
export declare function zip<A, B>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
): Observable<[A, B]>;
export declare function zip<A, B, C>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
): Observable<[A, B, C]>;
export declare function zip<A, B, C, D>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
): Observable<[A, B, C, D]>;
export declare function zip<A, B, C, D, E>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
  e: ObservableInput<E>,
): Observable<[A, B, C, D, E]>;
export declare function zip<A, B, C, D, E, F>(
  a: ObservableInput<A>,
  b: ObservableInput<B>,
  c: ObservableInput<C>,
  d: ObservableInput<D>,
  e: ObservableInput<E>,
  f: ObservableInput<F>,
): Observable<[A, B, C, D, E, F]>;
export declare function pipe<S, A>(
  a: UnaryFunction<S, A>,
): UnaryFunction<S, A>;
export declare function pipe<S, A, B>(
  a: UnaryFunction<S, A>,
  b: UnaryFunction<A, B>,
): UnaryFunction<S, B>;
export declare function pipe<S, A, B, C>(
  a: UnaryFunction<S, A>,
  b: UnaryFunction<A, B>,
  c: UnaryFunction<B, C>,
): UnaryFunction<S, C>;
export declare function pipe<S, A, B, C, D>(
  a: UnaryFunction<S, A>,
  b: UnaryFunction<A, B>,
  c: UnaryFunction<B, C>,
  d: UnaryFunction<C, D>,
): UnaryFunction<S, D>;
export declare function pipe<S, A, B, C, D, E>(
  a: UnaryFunction<S, A>,
  b: UnaryFunction<A, B>,
  c: UnaryFunction<B, C>,
  d: UnaryFunction<C, D>,
  e: UnaryFunction<D, E>,
): UnaryFunction<S, E>;
export declare function pipe<S, A, B, C, D, E, F>(
  a: UnaryFunction<S, A>,
  b: UnaryFunction<A, B>,
  c: UnaryFunction<B, C>,
  d: UnaryFunction<C, D>,
  e: UnaryFunction<D, E>,
  f: UnaryFunction<E, F>,
): UnaryFunction<S, F>;

export declare function audit<T>(by: (value: T) => any): MonoTypeOperatorFunction<T>;
export declare function auditTime<T>(time: number, scheduler?: any): MonoTypeOperatorFunction<T>;
export declare function buffer<T>(notifier: any): OperatorFunction<T, T[]>;
export declare function bufferCount<T>(size: number, every?: number): OperatorFunction<T, T[]>;
export declare function bufferTime<T>(span: number): OperatorFunction<T, T[]>;
export declare function bufferWhen<T>(closing: any): OperatorFunction<T, T[]>;
export declare function catchError<T, R>(
  select: (error: any, caught: Observable<T>) => ObservableInput<R>,
): OperatorFunction<T, T | R>;
export declare function combineLatestWith<T, A>(a: ObservableInput<A>): OperatorFunction<T, [T, A]>;
export declare function concatAll<R>(): OperatorFunction<ObservableInput<R>, R>;
export declare function concatMap<T, R>(
  project: (value: T, index: number) => ObservableInput<R>,
): OperatorFunction<T, R>;
export declare function concatWith<T, R>(
  ...others: ObservableInput<R>[],
): OperatorFunction<T, T | R>;
export declare function count<T>(
  test?: (value: T, index: number) => boolean,
): OperatorFunction<T, number>;
export declare function debounce<T>(by: (value: T) => any): MonoTypeOperatorFunction<T>;
export declare function debounceTime<T>(time: number, scheduler?: any): MonoTypeOperatorFunction<T>;
export declare function defaultIfEmpty<T, D>(value: D): OperatorFunction<T, T | D>;
export declare function delay<T>(due: any, scheduler?: any): MonoTypeOperatorFunction<T>;
export declare function delayWhen<T>(
  by: (value: T, index: number) => any,
): MonoTypeOperatorFunction<T>;
export declare function distinct<T>(
  key?: (value: T) => any, flushes?: any,
): MonoTypeOperatorFunction<T>;
export declare function distinctUntilChanged<T>(
  same?: (previous: T, current: T) => boolean, key?: (value: T) => any,
): MonoTypeOperatorFunction<T>;
export declare function distinctUntilKeyChanged<T>(
  key: string, same?: any,
): MonoTypeOperatorFunction<T>;
export declare function elementAt<T>(index: number): MonoTypeOperatorFunction<T>;
export declare function endWith<T, D>(...values: D[]): OperatorFunction<T, T | D>;
export declare function every<T>(
  test: (value: T, index: number) => boolean,
): OperatorFunction<T, boolean>;
export declare function exhaustAll<R>(): OperatorFunction<ObservableInput<R>, R>;
export declare function exhaustMap<T, R>(
  project: (value: T, index: number) => ObservableInput<R>,
): OperatorFunction<T, R>;
export declare function expand<T>(
  project: (value: T, index: number) => ObservableInput<T>,
): MonoTypeOperatorFunction<T>;
export declare function filter<T>(
  test: (value: T, index: number) => boolean,
): MonoTypeOperatorFunction<T>;
export declare function finalize<T>(callback: () => void): MonoTypeOperatorFunction<T>;
export declare function find<T>(
  test: (value: T, index: number) => boolean,
): MonoTypeOperatorFunction<T>;
export declare function findIndex<T>(
  test: (value: T, index: number) => boolean,
): OperatorFunction<T, number>;
export declare function first<T, D>(
  test?: (value: T, index: number) => boolean, value?: D,
): OperatorFunction<T, T | D>;
export declare function flatMap<T, R>(
  project: (value: T, index: number) => ObservableInput<R>,
): OperatorFunction<T, R>;
export declare function groupBy<T, K>(
  key: (value: T) => K,
): OperatorFunction<T, GroupedObservable<K, T>>;
export declare function ignoreElements<T>(): OperatorFunction<T, unknown>;
export declare function isEmpty<T>(): OperatorFunction<T, boolean>;
export declare function last<T, D>(
  test?: (value: T, index: number) => boolean, value?: D,
): OperatorFunction<T, T | D>;
export declare function map<T, R>(project: (value: T, index: number) => R): OperatorFunction<T, R>;
export declare function mapTo<T, R>(value: R): OperatorFunction<T, R>;
export declare function max<T>(compare?: (a: T, b: T) => number): MonoTypeOperatorFunction<T>;
export declare function mergeAll<R>(): OperatorFunction<ObservableInput<R>, R>;
export declare function mergeMap<T, R>(
  project: (value: T, index: number) => ObservableInput<R>, concurrent?: number,
): OperatorFunction<T, R>;
export declare function mergeScan<T, A>(
  step: (all: A, value: T, index: number) => ObservableInput<A>, seed: A,
): OperatorFunction<T, A>;
export declare function mergeWith<T, R>(
  ...others: ObservableInput<R>[],
): OperatorFunction<T, T | R>;
export declare function min<T>(compare?: (a: T, b: T) => number): MonoTypeOperatorFunction<T>;
export declare function observeOn<T>(scheduler: any): MonoTypeOperatorFunction<T>;
export declare function pairwise<T>(): OperatorFunction<T, [T, T]>;
export declare function publishReplay<T>(size?: number): MonoTypeOperatorFunction<T>;
export declare function raceWith<T, R>(...others: ObservableInput<R>[]): OperatorFunction<T, T | R>;
export declare function reduce<T>(
  step: (all: T, value: T, index: number) => T,
): OperatorFunction<T, T>;
export declare function reduce<T, A>(
  step: (all: A, value: T, index: number) => A, seed: A,
): OperatorFunction<T, A>;
export declare function refCount<T>(): MonoTypeOperatorFunction<T>;
export declare function repeat<T>(count?: any): MonoTypeOperatorFunction<T>;
export declare function retry<T>(count?: any): MonoTypeOperatorFunction<T>;
export declare function retryWhen<T>(notifier: any): MonoTypeOperatorFunction<T>;
export declare function sample<T>(notifier: any): MonoTypeOperatorFunction<T>;
export declare function sampleTime<T>(period: number): MonoTypeOperatorFunction<T>;
export declare function scan<T>(
  step: (all: T, value: T, index: number) => T,
): OperatorFunction<T, T>;
export declare function scan<T, A>(
  step: (all: A, value: T, index: number) => A, seed: A,
): OperatorFunction<T, A>;
export declare function share<T>(options?: any): MonoTypeOperatorFunction<T>;
export declare function shareReplay<T>(size?: any, window?: number): MonoTypeOperatorFunction<T>;
export declare function single<T>(
  test?: (value: T, index: number) => boolean,
): MonoTypeOperatorFunction<T>;
export declare function skip<T>(count: number): MonoTypeOperatorFunction<T>;
export declare function skipLast<T>(count: number): MonoTypeOperatorFunction<T>;
export declare function skipUntil<T>(notifier: any): MonoTypeOperatorFunction<T>;
export declare function skipWhile<T>(
  test: (value: T, index: number) => boolean,
): MonoTypeOperatorFunction<T>;
export declare function startWith<T, D>(...values: D[]): OperatorFunction<T, T | D>;
export declare function subscribeOn<T>(scheduler: any): MonoTypeOperatorFunction<T>;
export declare function switchAll<R>(): OperatorFunction<ObservableInput<R>, R>;
export declare function switchMap<T, R>(
  project: (value: T, index: number) => ObservableInput<R>,
): OperatorFunction<T, R>;
export declare function switchScan<T, A>(
  step: (all: A, value: T, index: number) => ObservableInput<A>, seed: A,
): OperatorFunction<T, A>;
export declare function take<T>(count: number): MonoTypeOperatorFunction<T>;
export declare function takeLast<T>(count: number): MonoTypeOperatorFunction<T>;
export declare function takeUntil<T>(notifier: any): MonoTypeOperatorFunction<T>;
export declare function takeWhile<T>(
  test: (value: T, index: number) => boolean, inclusive?: boolean,
): MonoTypeOperatorFunction<T>;
export declare function tap<T>(
  next?: Observer<T> | ((value: T) => void), error?: (error: any) => void, complete?: () => void,
): MonoTypeOperatorFunction<T>;
export declare function throttle<T>(
  by: (value: T) => any, config?: any,
): MonoTypeOperatorFunction<T>;
export declare function throttleTime<T>(
  time: number, scheduler?: any, config?: any,
): MonoTypeOperatorFunction<T>;
export declare function timeout<T>(config: any): MonoTypeOperatorFunction<T>;
export declare function timestamp<T>(): OperatorFunction<T, { value: T; timestamp: number }>;
export declare function toArray<T>(): OperatorFunction<T, T[]>;
export declare function withLatestFrom<T, A>(a: ObservableInput<A>): OperatorFunction<T, [T, A]>;
export declare function withLatestFrom<T, A, B>(
  a: ObservableInput<A>, b: ObservableInput<B>,
): OperatorFunction<T, [T, A, B]>;
export declare function withLatestFrom<T, A, B, C>(
  a: ObservableInput<A>, b: ObservableInput<B>, c: ObservableInput<C>,
): OperatorFunction<T, [T, A, B, C]>;
export declare function withLatestFrom<T, A, B, C, D>(
  a: ObservableInput<A>, b: ObservableInput<B>, c: ObservableInput<C>, d: ObservableInput<D>,
): OperatorFunction<T, [T, A, B, C, D]>;
export declare function withLatestFrom<T, A, B, C, D, E>(
  a: ObservableInput<A>, b: ObservableInput<B>, c: ObservableInput<C>, d: ObservableInput<D>, e: ObservableInput<E>,
): OperatorFunction<T, [T, A, B, C, D, E]>;
export declare function zipWith<T, A>(a: ObservableInput<A>): OperatorFunction<T, [T, A]>;
