// What JavaScript itself declares. Array, Map, Set, Promise and Record are types Library knows.
type Awaited<T> = T extends Promise<infer V> ? V : T;

interface PromiseSettledResult<T> {
  status: string;
  value: T;
  reason: any;
}

interface PromiseFulfilledResult<T> {
  status: string;
  value: T;
}

interface ObjectConstructor {
  keys(o: any): string[];
  values<T>(o: { [key: string]: T } | ArrayLike<T>): T[];
  entries<T>(o: { [key: string]: T } | ArrayLike<T>): [string, T][];
  fromEntries<T>(entries: Iterable<readonly [string, T]>): { [key: string]: T };
  assign<T>(target: T): T;
  assign<T, A>(target: T, a: A): T & A;
  assign<T, A, B>(target: T, a: A, b: B): T & A & B;
  assign<T, A, B, C>(target: T, a: A, b: B, c: C): T & A & B & C;
  freeze<T>(o: T): T;
  seal<T>(o: T): T;
  groupBy<T>(items: Iterable<T>, key: (item: T, index: number) => string): Record<string, T[]>;
}
declare const Object: ObjectConstructor;

interface ArrayConstructor {
  from<T>(items: Iterable<T> | ArrayLike<T>): T[];
  from<T, U>(items: Iterable<T> | ArrayLike<T>, map: (item: T, index: number) => U): U[];
  of<T>(...items: T[]): T[];
}
declare const Array: ArrayConstructor;

interface MapConstructor {
  new <K, V>(entries?: Iterable<readonly [K, V]>): Map<K, V>;
  groupBy<T, K>(items: Iterable<T>, key: (item: T, index: number) => K): Map<K, T[]>;
}
declare const Map: MapConstructor;

interface SetConstructor {
  new <T>(items?: Iterable<T>): Set<T>;
}
declare const Set: SetConstructor;

interface PromiseConstructor {
  new <T>(
    executor: (resolve: (value: T | Promise<T>) => void, reject: (reason?: any) => void) => void,
  ): Promise<T>;
  resolve<T>(value?: T | Promise<T>): Promise<T>;
  all<T>(values: T): Promise<{ [K in keyof T]: Awaited<T[K]> }>;
  allSettled<T>(values: T): Promise<{ [K in keyof T]: PromiseSettledResult<Awaited<T[K]>> }>;
  race<T>(values: Iterable<T>): Promise<Awaited<T>>;
  any<T>(values: Iterable<T>): Promise<Awaited<T>>;
}
declare const Promise: PromiseConstructor;

declare function structuredClone<T>(value: T, options?: any): T;
