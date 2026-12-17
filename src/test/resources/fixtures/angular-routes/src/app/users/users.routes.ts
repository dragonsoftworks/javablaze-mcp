import { Routes } from '@angular/router';
import { ListComponent } from './list.component';
import { DetailComponent } from './detail.component';

export const USER_ROUTES: Routes = [
  { path: '', component: ListComponent, children: [
    { path: ':id', component: DetailComponent }
  ] }
];
