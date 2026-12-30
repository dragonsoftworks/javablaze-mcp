import { Observable } from 'rxjs';

export type FormControlStatus = 'VALID' | 'INVALID' | 'PENDING' | 'DISABLED';
export declare abstract class ControlEvent<T = any> {
  readonly source: AbstractControl<T>;
}
export declare class ValueChangeEvent<T> extends ControlEvent<T> {
  readonly value: T;
}
export declare class PristineChangeEvent extends ControlEvent<any> {
  readonly pristine: boolean;
}
export declare class TouchedChangeEvent extends ControlEvent<any> {
  readonly touched: boolean;
}
export declare class StatusChangeEvent extends ControlEvent<any> {
  readonly status: FormControlStatus;
}
export declare class FormSubmittedEvent extends ControlEvent<any> {}
export declare class FormResetEvent extends ControlEvent<any> {}

interface Disabled<D> {
  disabled: D;
}
interface FormControlState<T> {
  value: T;
  disabled: boolean;
}

/** What a control holds that is made from a value or from a value and whether it is disabled. */
type StateValue<S> =
  S extends Disabled<infer D> ? (S extends FormControlState<infer V> ? V : never) : S;
/** The value of a control. */
type ValueOf<C> = C extends AbstractControl<infer V> ? V : never;
type ValuesOf<C> = { [K in keyof C]: ValueOf<C[K]> };
/** The control a builder makes of a control, of a list that starts with a state, or of a state. */
type ControlOf<S> =
  S extends AbstractControl<infer V>
    ? S
    : S extends Array<infer I>
      ? (S extends [infer F] ? FormControl<F> : never)
      : FormControl<S>;

export declare class AbstractControl<T> {
  value: T;
  valueChanges: Observable<T>;
  events: Observable<ControlEvent<T>>;
  status: string;
  statusChanges: Observable<string>;
  getRawValue(): T;
  setValue(value: T, options?: any): void;
  patchValue(value: T, options?: any): void;
  reset(value?: T, options?: any): void;
  get(path: any): AbstractControl<any>;
}
export declare class FormControl<T> extends AbstractControl<StateValue<T>> {
  constructor(state: T, options?: any, asyncValidator?: any);
  defaultValue: T;
}
export declare class FormGroup<C> extends AbstractControl<ValuesOf<C>> {
  constructor(controls: C, options?: any, asyncValidator?: any);
  controls: C;
  get<K extends keyof C>(name: K): C[K];
}
export declare class FormRecord<C> extends AbstractControl<{ [key: string]: ValueOf<C> }> {
  constructor(controls: { [key: string]: C }, options?: any, asyncValidator?: any);
  controls: { [key: string]: C };
  get(name: string): C;
}
export declare class FormArray<C> extends AbstractControl<ValueOf<C>[]> {
  constructor(controls: C[], options?: any, asyncValidator?: any);
  controls: C[];
  length: number;
  at(index: number): C;
  push(control: C, options?: any): void;
  insert(index: number, control: C, options?: any): void;
}

export declare class FormBuilder {
  nonNullable: NonNullableFormBuilder;
  group<S>(controls: S, options?: any): FormGroup<{ [K in keyof S]: ControlOf<S[K]> }>;
  record<S>(controls: { [key: string]: S }, options?: any): FormRecord<ControlOf<S>>;
  control<S>(state: S, options?: any, asyncValidator?: any): FormControl<S>;
  array<S>(controls: S[], options?: any, asyncValidator?: any): FormArray<ControlOf<S>>;
}
export declare class NonNullableFormBuilder extends FormBuilder {}
