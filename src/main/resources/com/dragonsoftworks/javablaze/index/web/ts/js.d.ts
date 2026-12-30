// What JavaScript itself declares. Array, Map, Set, Promise and Record are types the reader knows by
// name; what the values of the first four have stands in ArrayMembers and its like. The iterators
// they hand out are written as arrays, which answer the same questions.
interface ArrayMembers<T> {
  length: number;
  at(index: number): T;
  concat(...items: (T | T[])[]): T[];
  entries(): [number, T][];
  every(test: (value: T, index: number, array: T[]) => unknown): boolean;
  fill(value: T, start?: number, end?: number): T[];
  filter(test: (value: T, index: number, array: T[]) => unknown): T[];
  find(test: (value: T, index: number, array: T[]) => unknown): T;
  findIndex(test: (value: T, index: number, array: T[]) => unknown): number;
  findLast(test: (value: T, index: number, array: T[]) => unknown): T;
  findLastIndex(test: (value: T, index: number, array: T[]) => unknown): number;
  flat(depth?: number): (T extends Array<infer I> ? I : T)[];
  flatMap<U>(callback: (value: T, index: number, array: T[]) => U | U[]): U[];
  forEach(callback: (value: T, index: number, array: T[]) => void): void;
  includes(item: T, from?: number): boolean;
  indexOf(item: T, from?: number): number;
  join(separator?: string): string;
  keys(): number[];
  lastIndexOf(item: T, from?: number): number;
  map<U>(callback: (value: T, index: number, array: T[]) => U): U[];
  pop(): T;
  push(...items: T[]): number;
  reduce(step: (all: T, value: T, index: number, array: T[]) => T): T;
  reduce<A>(step: (all: A, value: T, index: number, array: T[]) => A, seed: A): A;
  reduceRight(step: (all: T, value: T, index: number, array: T[]) => T): T;
  reduceRight<A>(step: (all: A, value: T, index: number, array: T[]) => A, seed: A): A;
  reverse(): T[];
  shift(): T;
  slice(start?: number, end?: number): T[];
  some(test: (value: T, index: number, array: T[]) => unknown): boolean;
  sort(compare?: (a: T, b: T) => number): T[];
  splice(start: number, count?: number, ...items: T[]): T[];
  toReversed(): T[];
  toSorted(compare?: (a: T, b: T) => number): T[];
  toSpliced(start: number, count?: number, ...items: T[]): T[];
  unshift(...items: T[]): number;
  values(): T[];
  with(index: number, value: T): T[];
}

interface MapMembers<K, V> {
  size: number;
  delete(key: K): boolean;
  entries(): [K, V][];
  forEach(callback: (value: V, key: K, map: Map<K, V>) => void): void;
  get(key: K): V;
  has(key: K): boolean;
  keys(): K[];
  set(key: K, value: V): Map<K, V>;
  values(): V[];
}

interface SetMembers<T> {
  size: number;
  add(value: T): Set<T>;
  delete(value: T): boolean;
  entries(): [T, T][];
  forEach(callback: (value: T, again: T, set: Set<T>) => void): void;
  has(value: T): boolean;
  keys(): T[];
  values(): T[];
}

interface PromiseMembers<T> {
  then<A, B>(
    done?: (value: T) => A | Promise<A>,
    failed?: (reason: any) => B | Promise<B>,
  ): Promise<A | B>;
  catch<B>(failed?: (reason: any) => B | Promise<B>): Promise<T | B>;
  finally(done?: () => void): Promise<T>;
}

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
