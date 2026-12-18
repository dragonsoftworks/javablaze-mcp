// Builds the `requests` truth of an Angular HttpClient app (thingsboard): call site -> "METHOD /route-path".
// Usage: node requests-angular.mjs <typescript-dir> <web-src-dir> <java-dir> <app-root>  (rows are app-root relative)
// Independent of the index: call sites from the TypeScript AST, routes from a text scan of the Spring controllers
// (literal paths only), joined by a small matcher (most literal route wins, a tie or no route drops the site).
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import { walk, scanRoutes, join } from './spring-routes.mjs';

const [tsDir, srcDir, javaDir, appRoot] = process.argv.slice(2);
const ts = createRequire(path.join(path.resolve(tsDir), 'x.js'))('typescript');

const routes = scanRoutes(javaDir);
// ---- call sites
// `export const NAME = '/literal'` of any web file, by name (an ambiguous name is dropped): an imported path constant
const tsConsts = new Map();
for (const file of walk(path.resolve(srcDir), (n) => /\.ts$/.test(n) && !/\.(spec|d)\.ts$/.test(n))) {
  for (const m of fs.readFileSync(file, 'utf8').matchAll(/^export const (\w+)\s*=\s*'(\/[^'\n]*)'\s*;/gm)) {
    tsConsts.set(m[1], tsConsts.has(m[1]) && tsConsts.get(m[1]) !== m[2] ? null : m[2]);
  }
}
const stats = { sites: 0, noPath: 0, noRoute: 0 };
const dropped = [];
const rows = new Set();
for (const file of walk(path.resolve(srcDir), (n) => /\.ts$/.test(n) && !/\.(spec|d)\.ts$/.test(n)).sort()) {
  const sf = ts.createSourceFile(file, fs.readFileSync(file, 'utf8'), ts.ScriptTarget.Latest, true);
  const rel = path.relative(path.resolve(appRoot), file).split(path.sep).join('/');
  const at = (n) => sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1;
  const txt = (n) => n.getText(sf);
  // top-level `const NAME = 'literal'` of the file
  const fileConsts = new Map();
  for (const st of sf.statements) {
    if (!ts.isVariableStatement(st)) continue;
    for (const d of st.declarationList.declarations) {
      if (ts.isIdentifier(d.name) && d.initializer && ts.isStringLiteralLike(d.initializer)) fileConsts.set(d.name.text, d.initializer.text);
    }
  }
  // a query part ends the path: `${x.toQuery()}`, `?`
  const QUERY = /toQuery|Query|[?]/;
  function ev(e, scope) {
    if (ts.isStringLiteralLike(e)) return e.text;
    if (ts.isParenthesizedExpression(e) || ts.isAsExpression(e)) return ev(e.expression, scope);
    if (ts.isTemplateExpression(e)) {
      let s = e.head.text;
      for (const sp of e.templateSpans) {
        if (QUERY.test(txt(sp.expression)) && !/^\w+$/.test(txt(sp.expression))) return s + '?';
        const v = ts.isIdentifier(sp.expression) ? (scope.has(sp.expression.text) ? scope.get(sp.expression.text) : fileConsts.get(sp.expression.text) ?? tsConsts.get(sp.expression.text)) : undefined;
        if (v === null) return null;
        s += v ?? `{${txt(sp.expression).split(/[.(]/).pop().replace(/\W/g, '') || txt(sp.expression).split('.').pop().replace(/\W/g, '')}}`;
        s += sp.literal.text;
      }
      return s;
    }
    if (ts.isBinaryExpression(e) && e.operatorToken.kind === ts.SyntaxKind.PlusToken) {
      const l = ev(e.left, scope);
      if (l === null || l.includes('?')) return l;
      const r = ev(e.right, scope);
      return r === null ? l + '?' : l + r;
    }
    if (ts.isIdentifier(e)) return scope.has(e.text) ? scope.get(e.text) : fileConsts.has(e.text) ? fileConsts.get(e.text) : tsConsts.get(e.text) ? tsConsts.get(e.text) : `{${e.text}}`; // null: reassigned
    if (ts.isPropertyAccessExpression(e) || ts.isCallExpression(e) || ts.isElementAccessExpression(e)) return `{${txt(e).split(/[.(]/).filter(Boolean).pop().replace(/\W/g, '')}}`;
    return null;
  }
  // local `const url = ...` values of the enclosing function (a later `url += ...` is query text)
  function localScope(n) {
    const scope = new Map();
    let f = n;
    while (f && !ts.isFunctionLike(f)) f = f.parent;
    if (!f?.body) return scope;
    (function v(x) {
      if (ts.isVariableDeclaration(x) && ts.isIdentifier(x.name) && x.initializer) {
        const s = ev(x.initializer, scope);
        if (s !== null) scope.set(x.name.text, s.includes('?') ? s : s);
      }
      // `url += <query>` ends the path; any other reassignment gives no single value: unknown, the site is dropped
      if (ts.isBinaryExpression(x) && ts.isIdentifier(x.left) && x.operatorToken.kind >= ts.SyntaxKind.FirstAssignment && x.operatorToken.kind <= ts.SyntaxKind.LastAssignment) {
        const cur = scope.get(x.left.text);
        const right = ev(x.right, scope);
        const query = x.operatorToken.kind === ts.SyntaxKind.PlusEqualsToken && typeof cur === 'string' && (QUERY.test(txt(x.right)) || /^[?&]/.test(right ?? ''));
        scope.set(x.left.text, query ? cur + '?' : null);
      }
      if (x !== f.body && ts.isFunctionLike(x)) return;
      ts.forEachChild(x, v);
    })(f.body);
    return scope;
  }
  (function visit(n) {
    if (ts.isCallExpression(n) && ts.isPropertyAccessExpression(n.expression)) {
      const f = n.expression;
      const verb = { get: 'GET', post: 'POST', put: 'PUT', delete: 'DELETE', patch: 'PATCH' }[f.name.text];
      const recv = txt(f.expression);
      if (verb && (recv === 'this.http' || recv === 'http') && n.arguments.length) {
        stats.sites++;
        let u = ev(n.arguments[0], localScope(n));
        if (u === null || !u.startsWith('/')) { stats.noPath++; dropped.push(`${rel}:${at(f.name)} ${verb} ${u}`); }
        else {
          u = u.split('?')[0];
          const route = join(routes, verb, u);
          if (route === null) { stats.noRoute++; dropped.push(`${rel}:${at(f.name)} ${verb} ${u} (no route)`); }
          else rows.add(`${rel}:${at(f.name)} ${verb} ${route}`);
        }
      }
    }
    ts.forEachChild(n, visit);
  })(sf);
}
console.error(`routes ${routes.length}, sites ${stats.sites}, no path ${stats.noPath}, no route ${stats.noRoute}, rows ${rows.size}`);
for (const d of dropped) console.error('drop ' + d);
console.log('[\n' + [...rows].sort().map((r) => JSON.stringify(r)).join(',\n') + '\n]');
