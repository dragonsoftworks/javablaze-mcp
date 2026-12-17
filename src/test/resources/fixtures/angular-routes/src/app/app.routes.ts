import { Routes } from '@angular/router';
import { HomeComponent } from './home.component';
import { ABOUT } from './paths';
import { EXTRA } from './extra.routes';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  { path: 'old', redirectTo: 'home' },
  { path: ABOUT, component: HomeComponent },
  { path: 'dyn/:id', component: pick() },
  { path: 'users', loadChildren: () => import('./users/users.routes').then(m => m.USER_ROUTES) },
  { path: 'admin', loadChildren: () => import('./admin/admin.module').then(m => m.AdminModule) },
  { path: 'lazy', loadComponent: () => import('./lazy.component').then(m => m.LazyComponent) },
  { path: 'sec', component: HomeComponent, children: [...EXTRA] },
  { path: '**', component: HomeComponent }
];
