// Runs the route table of an Angular app and prints every full path with the class it shows, one per line.
//   node corpus/audit/ng-routes.mjs FRONTEND
// The app's own esbuild bundles it, its loaders are called; what a browser alone can run is stubbed.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const front = path.resolve(process.argv[2]);
const require = createRequire(path.join(front, 'package.json'));
const esbuild = createRequire(require.resolve('@angular/build/package.json'))('esbuild');
const out = fs.mkdtempSync(path.join(os.tmpdir(), 'routes-'));
process.on('exit', () => fs.rmSync(out, { recursive: true, force: true }));

const STUB = `const h = { get: (t, k) => k === '__esModule' ? true : k === Symbol.iterator ? function* () {} : k === Symbol.toPrimitive ? () => '' : stub,
  apply: () => stub, construct: () => stub };
const stub = new Proxy(class Stub {}, h); module.exports = stub;`;
await esbuild.build({
  stdin: { contents: `export { routes } from './src/app/app.routes';`, resolveDir: front, loader: 'ts' },
  bundle: true, splitting: true, format: 'esm', platform: 'browser', outdir: out, outExtension: { '.js': '.mjs' },
  logLevel: 'silent', keepNames: true, tsconfig: path.join(front, 'tsconfig.app.json'), define: { ngDevMode: 'true' },
  loader: { '.scss': 'empty', '.css': 'empty', '.html': 'empty', '.svg': 'empty', '.ttf': 'empty' },
  plugins: [{
    name: 'stub',
    setup(b) {
      b.onResolve({ filter: /^(monaco|dompurify)/ }, (a) => ({ path: a.path, namespace: 'stub' }));
      b.onLoad({ filter: /.*/, namespace: 'stub' }, () => ({ contents: STUB, loader: 'js' }));
    },
  }],
});

const any = new Proxy(function () {}, {
  get: (t, k) => (k === Symbol.toPrimitive ? () => '' : k === Symbol.iterator ? function* () {} : k === 'prototype' ? t.prototype : any),
  apply: () => any,
  construct: () => any,
});
const browser = ['window', 'document', 'localStorage', 'sessionStorage', 'location', 'matchMedia', 'ResizeObserver', 'IntersectionObserver',
  'customElements', 'HTMLElement', 'Element', 'Node', 'addEventListener', 'removeEventListener', 'getComputedStyle', 'requestAnimationFrame',
  'scrollTo', 'history', 'screen'];
for (const k of browser) if (!(k in globalThis)) globalThis[k] = k === 'window' ? globalThis : /^[A-Z]/.test(k) ? class {} : any;
for (const m of ['@angular/compiler', '@angular/localize/init']) await import(pathToFileURL(require.resolve(m)).href);
const { routes } = await import(pathToFileURL(path.join(out, 'stdin.mjs')).href);

const rows = new Set();
const join = (a, b) => ('/' + a + '/' + b).replace(/\/+/g, '/').replace(/(.)\/$/, '$1');
const loaded = async (load, full) => {
  try {
    const x = await load();
    return x?.[Symbol.toStringTag] === 'Module' ? x.default : x;
  } catch (e) {
    console.error(`FAIL ${full}: ${e.message}`);
    return undefined;
  }
};
async function walk(list, base) {
  for (const r of list ?? []) {
    const full = join(base, r.path ?? '');
    const shown = r.component ?? (r.loadComponent && (await loaded(r.loadComponent, full)));
    if (shown) rows.add(`${full} -> ${shown.name.replace(/^_/, '')}`);
    await walk(r.children, full);
    if (r.loadChildren) await walk(await loaded(r.loadChildren, full), full);
  }
}
await walk(routes, '');
console.log([...rows].join('\n'));
process.exit(0);
