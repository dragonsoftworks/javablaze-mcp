import { createBrowserRouter } from 'react-router-dom';

export const router = createBrowserRouter([
  {
    path: '/admin',
    element: <Shell />,
    children: [
      { index: true, element: <Dash /> },
      { path: 'users', lazy: () => import('./pages/Users') },
      { path: 'bad/' + other, element: <Dash /> },
    ],
  },
]);
