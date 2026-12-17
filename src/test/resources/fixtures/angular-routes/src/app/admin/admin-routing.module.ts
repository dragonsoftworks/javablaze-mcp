import { NgModule } from '@angular/core';
import { RouterModule, Routes } from '@angular/router';
import { PanelComponent } from './panel.component';

const routes: Routes = [{ path: 'panel', component: PanelComponent }];

@NgModule({ imports: [RouterModule.forChild(routes)] })
export class AdminRoutingModule {}
