import { provideRouter } from '@angular/router';
import { routes } from './app.routes';
bootstrapApplication(App, { providers: [provideRouter(routes)] });
