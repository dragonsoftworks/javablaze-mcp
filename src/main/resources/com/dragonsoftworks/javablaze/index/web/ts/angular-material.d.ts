// Angular Material's dialog and table, with the parts of the CDK they stand on. Getters with a
// setter are written as properties.
import { Type } from '@angular/core';
import { Observable, Subject } from 'rxjs';

export declare const MAT_DIALOG_DATA: InjectionToken<any>;
export declare class MatDialogConfig<D = any> {
  id?: string;
  data?: D;
  disableClose?: boolean;
  width?: string;
  height?: string;
}
export declare class MatDialogRef<T, R = any> {
  componentInstance: T;
  componentRef: ComponentRef<T>;
  disableClose: boolean;
  id: string;
  close(dialogResult?: R): void;
  afterOpened(): Observable<void>;
  afterClosed(): Observable<R>;
  beforeClosed(): Observable<R>;
  backdropClick(): Observable<MouseEvent>;
  keydownEvents(): Observable<KeyboardEvent>;
  updatePosition(position?: any): this;
  updateSize(width?: string, height?: string): this;
  addPanelClass(classes: string | string[]): this;
  removePanelClass(classes: string | string[]): this;
}
export declare class MatDialog {
  openDialogs: MatDialogRef<any>[];
  afterOpened: Subject<MatDialogRef<any>>;
  afterAllClosed: Observable<void>;
  open<T, D = any, R = any>(
    component: Type<T> | TemplateRef<T>,
    config?: MatDialogConfig<D>,
  ): MatDialogRef<T, R>;
  closeAll(): void;
  getDialogById(id: string): MatDialogRef<any>;
}

export declare class DataSource<T> {
  connect(viewer: any): Observable<T[]>;
  disconnect(viewer: any): void;
}
export declare class MatTableDataSource<T> extends DataSource<T> {
  constructor(initialData?: T[]);
  data: T[];
  filteredData: T[];
  filter: string;
  sort: any;
  paginator: any;
  sortingDataAccessor: (data: T, sortHeaderId: string) => string | number;
  sortData: (data: T[], sort: any) => T[];
  filterPredicate: (data: T, filter: string) => boolean;
}
export interface SelectionChange<T> {
  source: SelectionModel<T>;
  added: T[];
  removed: T[];
}
export declare class SelectionModel<T> {
  constructor(
    multiple?: boolean,
    initial?: T[],
    emitChanges?: boolean,
    compareWith?: (a: T, b: T) => boolean,
  );
  compareWith: (a: T, b: T) => boolean;
  selected: T[];
  changed: Subject<SelectionChange<T>>;
  select(...values: T[]): boolean;
  deselect(...values: T[]): boolean;
  setSelection(...values: T[]): boolean;
  toggle(value: T): boolean;
  clear(flushEvent?: boolean): boolean;
  isSelected(value: T): boolean;
  isEmpty(): boolean;
  hasValue(): boolean;
  sort(predicate?: (a: T, b: T) => number): void;
}

// What a cell or row template holds. The library writes any; the source of the table says more.
interface RowContext<T> {
  $implicit: T;
  index: number;
  dataIndex: number;
  renderIndex: number;
  count: number;
  first: boolean;
  last: boolean;
  even: boolean;
  odd: boolean;
}
export declare function rowContext<T>(
  source: T[] | DataSource<T> | Observable<T[]>,
): RowContext<T>;
