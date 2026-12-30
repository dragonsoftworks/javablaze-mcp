import { Observable } from 'rxjs';

export type Params = { [key: string]: any };
export type Data = { [key: string]: any };
export interface ParamMap {
  keys: string[];
  has(name: string): boolean;
  get(name: string): string;
  getAll(name: string): string[];
}
export declare class UrlSegment {
  path: string;
  parameters: { [name: string]: string };
  parameterMap: ParamMap;
}

export declare class ActivatedRouteSnapshot {
  url: UrlSegment[];
  params: Params;
  queryParams: Params;
  fragment: string;
  data: Data;
  outlet: string;
  title: string;
  component: any;
  routeConfig: any;
  root: ActivatedRouteSnapshot;
  parent: ActivatedRouteSnapshot;
  firstChild: ActivatedRouteSnapshot;
  children: ActivatedRouteSnapshot[];
  pathFromRoot: ActivatedRouteSnapshot[];
  paramMap: ParamMap;
  queryParamMap: ParamMap;
}
export declare class ActivatedRoute {
  snapshot: ActivatedRouteSnapshot;
  url: Observable<UrlSegment[]>;
  params: Observable<Params>;
  queryParams: Observable<Params>;
  fragment: Observable<string>;
  data: Observable<Data>;
  outlet: string;
  title: Observable<string>;
  component: any;
  routeConfig: any;
  root: ActivatedRoute;
  parent: ActivatedRoute;
  firstChild: ActivatedRoute;
  children: ActivatedRoute[];
  pathFromRoot: ActivatedRoute[];
  paramMap: Observable<ParamMap>;
  queryParamMap: Observable<ParamMap>;
}
export declare class RouterStateSnapshot {
  url: string;
  root: ActivatedRouteSnapshot;
}
export declare class RouterState {
  snapshot: RouterStateSnapshot;
  root: ActivatedRoute;
}

export declare class RouterEvent {
  id: number;
  url: string;
}
export declare class NavigationStart extends RouterEvent {}
export declare class NavigationEnd extends RouterEvent {
  urlAfterRedirects: string;
}
export declare class NavigationCancel extends RouterEvent {
  reason: string;
}
export declare class NavigationError extends RouterEvent {
  error: any;
}
/** The events that carry a URL; the others hold a route and are not told apart here. */
export type Event = NavigationStart | NavigationEnd | NavigationCancel | NavigationError;

export declare class Router {
  events: Observable<Event>;
  routerState: RouterState;
  url: string;
  navigated: boolean;
  config: any;
  createUrlTree(commands: any[], extras?: any): any;
  navigateByUrl(url: any, extras?: any): Promise<boolean>;
  navigate(commands: any[], extras?: any): Promise<boolean>;
  serializeUrl(url: any): string;
  parseUrl(url: string): any;
  isActive(url: any, options: any): boolean;
}
