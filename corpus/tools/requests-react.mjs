// Builds the `requests` truth of a React app with hand-written fetch wrappers: call site -> "METHOD /route-path".
// Usage: node requests-react.mjs <typescript-dir> <web-src-dir> <java-dir> <app-root>  (rows are app-root relative)
// Sites: fetch(url, {method}), a wrapper fn taking (url, {method}), and a hook taking ({url, method}); wrapper and hook
// names are listed in WRAPPERS and HOOKS below. Independent of the index: sites from the TypeScript AST, routes from a
// text scan of the Spring controllers, joined by the same matcher as requests-angular.mjs.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import { walk, scanRoutes, join } from './spring-routes.mjs';

const [tsDir, srcDir, javaDir, appRoot] = process.argv.slice(2);
const ts = createRequire(path.join(path.resolve(tsDir), 'x.js'))('typescript');
const FN = new Set((process.env.WRAPPERS ?? 'fetch,apiFetch').split(','));
const HOOKS = new Map((process.env.HOOKS ?? 'useApiQuery:GET,useApiMutation:POST').split(',').map((h) => h.split(':')));
const routes = scanRoutes(javaDir);
const stats = { sites: 0, noPath: 0, noRoute: 0 };
const dropped = [];
const rows = new Set();
const QUERY = /toQuery|Query|[?](?![.])/; // `a?.b` is no query

for (const file of walk(path.resolve(srcDir), (n) => /\.tsx?$/.test(n) && !/\.(test|spec|d)\.tsx?$/.test(n)).sort()) {
  const sf = ts.createSourceFile(file, fs.readFileSync(file, 'utf8'), ts.ScriptTarget.Latest, true);
  const rel = path.relative(path.resolve(appRoot), file).split(path.sep).join('/');
  const at = (n) => sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1;
  const txt = (n) => n.getText(sf);
  const top = new Map(); // module-level const strings
  function ev(e, scope) {
    if (ts.isStringLiteralLike(e)) return e.text;
    if (ts.isParenthesizedExpression(e) || ts.isAsExpression(e)) return ev(e.expression, scope);
    if (ts.isTemplateExpression(e)) {
      let s = e.head.text;
      for (const sp of e.templateSpans) {
        if (QUERY.test(txt(sp.expression)) && !/^\w+$/.test(txt(sp.expression))) return s + '?';
        const v = ts.isIdentifier(sp.expression) ? (scope.has(sp.expression.text) ? scope.get(sp.expression.text) : top.get(sp.expression.text)) : undefined;
        if (v === null) return null;
        s += v ?? `{${txt(sp.expression).split('.').pop().replace(/\W/g, '')}}`;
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
    if (ts.isIdentifier(e)) { // an unknown identifier is a path variable only inside a template; alone it is unknown
      if (scope.has(e.text)) return scope.get(e.text);
      return top.has(e.text) ? top.get(e.text) : null;
    }
    return null;
  }
  sf.forEachChild((n) => {
    if (ts.isVariableStatement(n) && n.declarationList.flags & ts.NodeFlags.Const) {
      for (const d of n.declarationList.declarations) {
        if (ts.isIdentifier(d.name) && d.initializer) { const s = ev(d.initializer, new Map()); if (s !== null) top.set(d.name.text, s); }
      }
    }
  });
  function localScope(n) {
    const scope = new Map();
    let f = n;
    while (f && !ts.isFunctionLike(f)) f = f.parent;
    if (!f?.body) return scope;
    (function v(x) {
      if (ts.isVariableDeclaration(x) && ts.isIdentifier(x.name) && x.initializer) {
        const s = ev(x.initializer, scope);
        if (s !== null) scope.set(x.name.text, s);
      }
      if (x !== f.body && ts.isFunctionLike(x)) return;
      ts.forEachChild(x, v);
    })(f.body);
    return scope;
  }
  const prop = (o, name) => o.properties.find((p) => (ts.isPropertyAssignment(p) || ts.isShorthandPropertyAssignment(p)) && p.name.getText(sf) === name);
  const methodOf = (o, dflt) => {
    const p = o && ts.isObjectLiteralExpression(o) ? prop(o, 'method') : null;
    if (!p) return dflt;
    return ts.isPropertyAssignment(p) && ts.isStringLiteralLike(p.initializer) ? p.initializer.text.toUpperCase() : null;
  };
  function emit(node, verb, urlExpr, scope) {
    stats.sites++;
    if (urlExpr && (ts.isArrowFunction(urlExpr) || ts.isFunctionExpression(urlExpr))) {
      const b = urlExpr.body; // (vars) => `${base}/x`: the parameters are path variables
      urlExpr = ts.isBlock(b) ? null : b;
      if (urlExpr) scope = new Map(scope);
    }
    let u = verb && urlExpr ? ev(urlExpr, scope) : null;
    if (u === null || !u.startsWith('/')) { stats.noPath++; dropped.push(`${rel}:${at(node)} ${verb} ${u}`); return; }
    u = u.split('?')[0];
    const route = join(routes, verb, u);
    if (route === null) { stats.noRoute++; dropped.push(`${rel}:${at(node)} ${verb} ${u} (no route)`); }
    else rows.add(`${rel}:${at(node)} ${verb} ${route}`);
  }
  (function visit(n) {
    if (ts.isCallExpression(n) && ts.isIdentifier(n.expression) && n.arguments.length) {
      const name = n.expression.text;
      const scope = localScope(n);
      if (FN.has(name)) emit(n.expression, methodOf(n.arguments[1], 'GET'), n.arguments[0], scope);
      else if (HOOKS.has(name) && ts.isObjectLiteralExpression(n.arguments[0])) {
        const u = prop(n.arguments[0], 'url');
        if (u) emit(n.expression, methodOf(n.arguments[0], HOOKS.get(name)), ts.isPropertyAssignment(u) ? u.initializer : u.name, scope);
      }
    }
    ts.forEachChild(n, visit);
  })(sf);
}
console.error(`routes ${routes.length}, sites ${stats.sites}, no path ${stats.noPath}, no route ${stats.noRoute}, rows ${rows.size}`);
for (const d of dropped) console.error('drop ' + d);
console.log('[\n' + [...rows].sort().map((r) => JSON.stringify(r)).join(',\n') + '\n]');
