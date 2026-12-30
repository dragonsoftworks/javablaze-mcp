import { MonoTypeOperatorFunction, Observable, OperatorFunction } from 'rxjs';
import { Signal } from '@angular/core';

export type Selector<S, R> = (state: S) => R;
export type MemoizedSelector<S, R> = (state: S) => R;
export type ActionReducer<S> = (state: S, action: Action) => S;

export type ActionReducerMap<T, V = Action> = { [K in keyof T]: ActionReducer<T[K]> };

export interface Action {
  type: string;
}

export interface Props<P> {
  _as: 'props';
  _p: P;
}
export interface ActionCreatorProps<T> {
  _as: 'props';
  _p: T;
}
export declare function emptyProps(): ActionCreatorProps<void>;

export interface ReducerTypes<S> {
  reducer: (state: S, action: Action) => S;
}

export declare class Store<T> extends Observable<T> {
  select<K>(selector: (state: T) => K): Observable<K>;
  select<K extends keyof T>(key: K): Observable<T[K]>;
  selectSignal<K>(selector: (state: T) => K, options?: any): Signal<K>;
  dispatch(action: any): void;
}

export declare function select<T, K>(selector: (state: T) => K): OperatorFunction<T, K>;
export declare function select<T, K extends keyof T>(key: K): OperatorFunction<T, T[K]>;
export declare function props<P>(): Props<P>;
export declare function createAction(type: string): () => Action;
export declare function createAction<C>(
  type: string,
  config: C,
): C extends Props<infer P> ? (props: P) => P & Action : C;
export declare function createFeatureSelector<R>(name: string): MemoizedSelector<object, R>;
export declare function createFeatureSelector<S, R>(name: string): MemoizedSelector<S, R>;
export declare function createReducer<S>(initial: S, ...ons: ReducerTypes<S>[]): ActionReducer<S>;

export declare function type<T>(): T;

export interface Dictionary<T> {
  [id: string]: T;
}
export type IdSelector<T> = (entity: T) => string | number;
export interface Update<T> {
  id: string | number;
  changes: Partial<T>;
}
export interface EntityState<T> {
  ids: Array<string | number>;
  entities: Dictionary<T>;
}
export interface EntitySelectors<T, V> {
  selectIds: (state: V) => Array<string | number>;
  selectEntities: (state: V) => Dictionary<T>;
  selectAll: (state: V) => T[];
  selectTotal: (state: V) => number;
}
export interface EntityAdapter<T> {
  getInitialState(): EntityState<T>;
  getInitialState<S>(state: S): S;
  getSelectors(): EntitySelectors<T, EntityState<T>>;
  getSelectors<V>(selectState: (state: V) => EntityState<T>): EntitySelectors<T, V>;
  addOne<S>(entity: T, state: S): S;
  addMany<S>(entities: T[], state: S): S;
  setAll<S>(entities: T[], state: S): S;
  setOne<S>(entity: T, state: S): S;
  setMany<S>(entities: T[], state: S): S;
  removeOne<S>(key: string | number, state: S): S;
  removeMany<S>(keys: Array<string | number>, state: S): S;
  removeAll<S>(state: S): S;
  updateOne<S>(update: Update<T>, state: S): S;
  updateMany<S>(updates: Update<T>[], state: S): S;
  upsertOne<S>(entity: T, state: S): S;
  upsertMany<S>(entities: T[], state: S): S;
  mapOne<S>(update: { id: string | number; map: (entity: T) => T }, state: S): S;
  map<S>(map: (entity: T) => T, state: S): S;
}
export declare function createEntityAdapter<T>(options?: {
  selectId?: IdSelector<T>;
  sortComparer?: false | ((a: T, b: T) => number);
}): EntityAdapter<T>;

export type EntityId = string | number;
export type EntityChanges<Entity> =
  | Partial<Entity>
  | ((entity: Entity) => Partial<Entity>);
// StateSource<State>, a store or a signal state, is read by Unifier.
export type PartialStateUpdater<State> = (state: State) => Partial<State>;
export type SignalState<State> = { [K in keyof State]: Signal<State[K]> };
export declare function signalState<State>(initial: State): SignalState<State>;
export declare function getState<State>(source: StateSource<State>): State;
export declare function patchState<State>(
  source: StateSource<State>,
  ...updaters: (Partial<State> | PartialStateUpdater<State>)[]
): void;

/** What a store with one collection without a name holds; the updaters of a named one name it. */
export interface EntityMapState<Entity> {
  entityMap: Record<EntityId, Entity>;
}
export type EntityUpdater<Entity> = PartialStateUpdater<EntityMapState<Entity>>;

export declare function updateEntity<Entity>(
  update: { id: EntityId; changes: EntityChanges<Entity> },
): EntityUpdater<Entity>;
export declare function updateEntity<Entity>(
  update: { id: EntityId; changes: EntityChanges<Entity> },
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function updateEntities<Entity>(
  update:
    | Array<{ id: EntityId; changes: EntityChanges<Entity> }>
    | { predicate: (entity: Entity) => boolean; changes: EntityChanges<Entity> },
): EntityUpdater<Entity>;
export declare function updateEntities<Entity>(
  update:
    | Array<{ id: EntityId; changes: EntityChanges<Entity> }>
    | { predicate: (entity: Entity) => boolean; changes: EntityChanges<Entity> },
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function updateAllEntities<Entity>(
  changes: EntityChanges<Entity>,
): EntityUpdater<Entity>;
export declare function updateAllEntities<Entity>(
  changes: EntityChanges<Entity>,
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function addEntity<Entity>(
  entity: Entity,
): EntityUpdater<Entity>;
export declare function addEntity<Entity>(
  entity: Entity,
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function addEntities<Entity>(
  entities: Entity[],
): EntityUpdater<Entity>;
export declare function addEntities<Entity>(
  entities: Entity[],
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function prependEntity<Entity>(
  entity: Entity,
): EntityUpdater<Entity>;
export declare function prependEntity<Entity>(
  entity: Entity,
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function prependEntities<Entity>(
  entities: Entity[],
): EntityUpdater<Entity>;
export declare function prependEntities<Entity>(
  entities: Entity[],
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function setEntity<Entity>(
  entity: Entity,
): EntityUpdater<Entity>;
export declare function setEntity<Entity>(
  entity: Entity,
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function setEntities<Entity>(
  entities: Entity[],
): EntityUpdater<Entity>;
export declare function setEntities<Entity>(
  entities: Entity[],
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function setAllEntities<Entity>(
  entities: Entity[],
): EntityUpdater<Entity>;
export declare function setAllEntities<Entity>(
  entities: Entity[],
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function upsertEntity<Entity>(
  entity: Entity,
): EntityUpdater<Entity>;
export declare function upsertEntity<Entity>(
  entity: Entity,
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function upsertEntities<Entity>(
  entities: Entity[],
): EntityUpdater<Entity>;
export declare function upsertEntities<Entity>(
  entities: Entity[],
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function removeEntity<Entity>(
  id: EntityId,
): EntityUpdater<Entity>;
export declare function removeEntity<Entity>(
  id: EntityId,
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function removeEntities<Entity>(
  idsOrPredicate: EntityId[] | ((entity: Entity) => boolean),
): EntityUpdater<Entity>;
export declare function removeEntities<Entity>(
  idsOrPredicate: EntityId[] | ((entity: Entity) => boolean),
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function removeAllEntities<Entity>(
): EntityUpdater<Entity>;
export declare function removeAllEntities<Entity>(
  config: { entity?: Entity },
): PartialStateUpdater<any>;
export declare function entityConfig<C, E>(
  config: C & { entity: E; selectId?: (entity: E) => any },
): C;

export interface RxMethod<T> {
  (input: T | Signal<T> | Observable<T>, config?: any): any;
  destroy(): void;
}
export declare function rxMethod<T>(
  generator: (source: Observable<T>) => Observable<unknown>,
  config?: any,
): RxMethod<T>;

export declare class Actions<A> extends Observable<A> {}
export declare function ofType<C>(...creators: C[]): OperatorFunction<any, ReturnType<C>>;
export declare function concatLatestFrom<T, R>(
  read: (value: T) => R,
): OperatorFunction<T, [T, R extends Observable<infer V> ? V : never]>;
export interface ResponseObserver<T, E> {
  next: (value: T) => void;
  error: (error: E) => void;
  complete?: () => void;
  finalize?: () => void;
}
export declare function tapResponse<T, E>(
  observer: ResponseObserver<T, E>,
): MonoTypeOperatorFunction<T>;
export declare function tapResponse<T, E>(
  next: (value: T) => void,
  error: (error: E) => void,
  complete?: () => void,
): MonoTypeOperatorFunction<T>;
export declare function mapResponse<T, E, A, B>(observer: {
  next: (value: T) => A;
  error: (error: E) => B;
}): OperatorFunction<T, A | B>;
export declare function createSelector<S, A, Result>(
  a: Selector<S, A>,
  projector: (a: A) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  projector: (a: A, b: B) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, C, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  c: Selector<S, C>,
  projector: (a: A, b: B, c: C) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, C, D, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  c: Selector<S, C>,
  d: Selector<S, D>,
  projector: (a: A, b: B, c: C, d: D) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, C, D, E, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  c: Selector<S, C>,
  d: Selector<S, D>,
  e: Selector<S, E>,
  projector: (a: A, b: B, c: C, d: D, e: E) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, C, D, E, F, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  c: Selector<S, C>,
  d: Selector<S, D>,
  e: Selector<S, E>,
  f: Selector<S, F>,
  projector: (a: A, b: B, c: C, d: D, e: E, f: F) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, C, D, E, F, G, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  c: Selector<S, C>,
  d: Selector<S, D>,
  e: Selector<S, E>,
  f: Selector<S, F>,
  g: Selector<S, G>,
  projector: (a: A, b: B, c: C, d: D, e: E, f: F, g: G) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, A, B, C, D, E, F, G, H, Result>(
  a: Selector<S, A>,
  b: Selector<S, B>,
  c: Selector<S, C>,
  d: Selector<S, D>,
  e: Selector<S, E>,
  f: Selector<S, F>,
  g: Selector<S, G>,
  h: Selector<S, H>,
  projector: (a: A, b: B, c: C, d: D, e: E, f: F, g: G, h: H) => Result,
): MemoizedSelector<S, Result>;
export declare function createSelector<S, L, Result>(
  selectors: { [I in keyof L]: Selector<S, L[I]> },
  projector: (...slices: L) => Result,
): MemoizedSelector<S, Result>;
export declare function on<S, A>(
  a: A,
  reducer: (state: S, action: ReturnType<A>) => S,
): ReducerTypes<S>;
export declare function on<S, A, B>(
  a: A,
  b: B,
  reducer: (state: S, action: ReturnType<A> | ReturnType<B>) => S,
): ReducerTypes<S>;
export declare function on<S, A, B, C>(
  a: A,
  b: B,
  c: C,
  reducer: (state: S, action: ReturnType<A> | ReturnType<B> | ReturnType<C>) => S,
): ReducerTypes<S>;
export declare function on<S, A, B, C, D>(
  a: A,
  b: B,
  c: C,
  d: D,
  reducer: (state: S, action: ReturnType<A> | ReturnType<B> | ReturnType<C> | ReturnType<D>) => S,
): ReducerTypes<S>;
export declare function on<S, A, B, C, D, E>(
  a: A,
  b: B,
  c: C,
  d: D,
  e: E,
  reducer: (state: S, action: ReturnType<A> | ReturnType<B> | ReturnType<C> | ReturnType<D> | ReturnType<E>) => S,
): ReducerTypes<S>;
export declare function on<S, A, B, C, D, E, F>(
  a: A,
  b: B,
  c: C,
  d: D,
  e: E,
  f: F,
  reducer: (state: S, action: ReturnType<A> | ReturnType<B> | ReturnType<C> | ReturnType<D> | ReturnType<E> | ReturnType<F>) => S,
): ReducerTypes<S>;
