export interface QueryFunctionContext {
  queryKey: any;
  pageParam: any;
}

export interface UseQueryOptions<F, E = Error, D = F> {
  queryKey?: any;
  queryFn?: (context: QueryFunctionContext) => F | Promise<F>;
  select?: (data: F) => D;
  initialData?: F | (() => F);
  placeholderData?: F | ((previous: F) => F);
  refetchInterval?: number | ((query: Query<F>) => number);
  enabled?: boolean | ((query: Query<F>) => boolean);
  onSuccess?: (data: D) => void;
  onError?: (error: E) => void;
  onSettled?: (data: D, error: E) => void;
}

export interface Query<F> {
  queryKey: any;
  state: { data: F; status: string };
}

export interface UseQueryResult<D, E = Error> {
  data: D;
  error: E;
  refetch: (options?: any) => Promise<UseQueryResult<D, E>>;
  promise: Promise<D>;
}

export interface InfiniteData<F> {
  pages: F[];
  pageParams: any[];
}

export interface UseInfiniteQueryOptions<F, E = Error, D = InfiniteData<F>> {
  queryKey?: any;
  queryFn?: (context: QueryFunctionContext) => F | Promise<F>;
  getNextPageParam?: (last: F, all: F[], lastParam: any, allParams: any[]) => any;
  getPreviousPageParam?: (first: F, all: F[], firstParam: any, allParams: any[]) => any;
  select?: (data: InfiniteData<F>) => D;
}

export interface UseInfiniteQueryResult<D, E = Error> {
  data: D;
  error: E;
  fetchNextPage: (options?: any) => Promise<UseInfiniteQueryResult<D, E>>;
  fetchPreviousPage: (options?: any) => Promise<UseInfiniteQueryResult<D, E>>;
  refetch: (options?: any) => Promise<UseInfiniteQueryResult<D, E>>;
}

export interface MutateOptions<D, E, V, C> {
  onSuccess?: (data: D, variables: V, context: C) => any;
  onError?: (error: E, variables: V, context: C) => any;
  onSettled?: (data: D, error: E, variables: V, context: C) => any;
}

export interface UseMutationOptions<D, E = Error, V = unknown, C = unknown> {
  mutationKey?: any;
  mutationFn?: (variables: V) => Promise<D>;
  onMutate?: (variables: V) => C | Promise<C>;
  onSuccess?: (data: D, variables: V, context: C) => any;
  onError?: (error: E, variables: V, context: C) => any;
  onSettled?: (data: D, error: E, variables: V, context: C) => any;
}

export interface UseMutationResult<D, E = Error, V = unknown, C = unknown> {
  data: D;
  error: E;
  variables: V;
  context: C;
  mutate: (variables: V, options?: MutateOptions<D, E, V, C>) => void;
  mutateAsync: (variables: V, options?: MutateOptions<D, E, V, C>) => Promise<D>;
}

export declare class QueryClient {
  constructor(config?: any);
  getQueryData<T>(key: any): T;
  setQueryData<T>(key: any, updater: T | ((old: T) => T), options?: any): T;
  getQueriesData<T>(filters: any): [any, T][];
  setQueriesData<T>(filters: any, updater: T | ((old: T) => T), options?: any): [any, T][];
  fetchQuery<F, E = Error, D = F>(options: UseQueryOptions<F, E, D>): Promise<D>;
  ensureQueryData<F, E = Error, D = F>(options: UseQueryOptions<F, E, D>): Promise<D>;
  prefetchQuery<F, E = Error, D = F>(options: UseQueryOptions<F, E, D>): Promise<void>;
  fetchInfiniteQuery<F, E = Error, D = InfiniteData<F>>(
    options: UseInfiniteQueryOptions<F, E, D>,
  ): Promise<D>;
}

export declare function useQueryClient(client?: QueryClient): QueryClient;
export declare function useQuery<F, E = Error, D = F>(
  options: UseQueryOptions<F, E, D>,
  client?: QueryClient,
): UseQueryResult<D, E>;
export declare function useSuspenseQuery<F, E = Error, D = F>(
  options: UseQueryOptions<F, E, D>,
  client?: QueryClient,
): UseQueryResult<D, E>;
export declare function useInfiniteQuery<F, E = Error, D = InfiniteData<F>>(
  options: UseInfiniteQueryOptions<F, E, D>,
  client?: QueryClient,
): UseInfiniteQueryResult<D, E>;
export declare function useSuspenseInfiniteQuery<F, E = Error, D = InfiniteData<F>>(
  options: UseInfiniteQueryOptions<F, E, D>,
  client?: QueryClient,
): UseInfiniteQueryResult<D, E>;
export declare function useMutation<D, E = Error, V = unknown, C = unknown>(
  options: UseMutationOptions<D, E, V, C>,
  client?: QueryClient,
): UseMutationResult<D, E, V, C>;
export declare function queryOptions<F, E = Error, D = F>(
  options: UseQueryOptions<F, E, D>,
): UseQueryOptions<F, E, D>;
export declare function infiniteQueryOptions<F, E = Error, D = InfiniteData<F>>(
  options: UseInfiniteQueryOptions<F, E, D>,
): UseInfiniteQueryOptions<F, E, D>;
