// Route is only a word here: this object is a slide, not a route.
export const slide = { element: <Card />, path: '/not-a-route' };
const router = useThing([{ path: '/also-not', element: <Card /> }]);
