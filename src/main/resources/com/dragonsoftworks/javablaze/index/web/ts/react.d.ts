export type FunctionComponent<P> = (props: P) => ReactNode;
export type FC<P> = (props: P) => ReactNode;
export type VFC<P> = (props: P) => ReactNode;
export type ComponentType<P> = (props: P) => ReactNode;
export type PropsWithChildren<P> = P & { children?: ReactNode };
export type ComponentProps<T> = T extends (props: infer P) => any ? P : never;
export type ComponentPropsWithRef<T> = T extends (props: infer P) => any ? P : never;
export type ComponentPropsWithoutRef<T> = T extends (props: infer P) => any ? P : never;

export type Dispatch<A> = (value: A) => void;
export type SetStateAction<S> = S | ((previous: S) => S);
export type Reducer<S, A> = (state: S, action: A) => S;

export interface RefObject<T> {
  current: T;
}
export interface MutableRefObject<T> {
  current: T;
}

export interface Context<T> {
  Provider: FC<{ value: T; children?: ReactNode }>;
  Consumer: FC<{ children: (value: T) => ReactNode }>;
}

export declare class Component<P, S> {
  constructor(props: P);
  props: P;
  state: S;
  setState(state: S | ((previous: S, props: P) => S), done?: () => void): void;
}
export declare class PureComponent<P, S> extends Component<P, S> {}

export declare function useState<S>(initial?: S | (() => S)): [S, Dispatch<SetStateAction<S>>];
export declare function useReducer<S, A>(
  reducer: (state: S, action: A) => S,
  initial: S,
): [S, Dispatch<A>];
export declare function useReducer<S, A, I>(
  reducer: (state: S, action: A) => S,
  argument: I,
  init: (argument: I) => S,
): [S, Dispatch<A>];
export declare function useMemo<T>(make: () => T, on: any[]): T;
export declare function useCallback<F>(callback: F, on: any[]): F;
export declare function useRef<T>(initial?: T): MutableRefObject<T>;
export declare function useDeferredValue<T>(value: T, initial?: T): T;
export declare function useOptimistic<S, A>(
  state: S,
  update?: (state: S, value: A) => S,
): [S, Dispatch<A>];
export declare function useSyncExternalStore<S>(
  subscribe: (changed: () => void) => () => void,
  read: () => S,
  readOnServer?: () => S,
): S;
export declare function useContext<T>(context: Context<T>): T;
export declare function use<T>(from: Context<T> | Promise<T>): T;
export declare function createContext<T>(value?: T): Context<T>;
export declare function createRef<T>(): RefObject<T>;
export declare function memo<P>(component: FC<P>, same?: (before: P, after: P) => boolean): FC<P>;
export declare function forwardRef<R, P>(render: (props: P, ref: MutableRefObject<R>) => any): FC<P>;
export declare function lazy<T>(load: () => Promise<{ default: T }>): T;
