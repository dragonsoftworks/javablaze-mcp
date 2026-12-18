// Builds the `requests` truth of a typescript-axios generated-client app (halo): call site -> "METHOD /path".
// Usage: node requests-axios.mjs <typescript-dir> <api-client-dir> <spec.json> <app-root> <web-dir>...  (rows are app-root relative)
// Independent of the index: operations from the generated client (cross-checked with the checked-in spec), call sites from the AST.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const [tsDir, clientDir, specFile, appRoot, ...webDirs] = process.argv.slice(2);
const ts = createRequire(path.join(path.resolve(tsDir), 'x.js'))('typescript');
const parse = (f) => ts.createSourceFile(f, fs.readFileSync(f, 'utf8'), ts.ScriptTarget.Latest, true);
const spec = JSON.parse(fs.readFileSync(specFile, 'utf8')).paths;

// class -> op -> "VERB /path", from `XApiAxiosParamCreator = { op: async (...) => { localVarPath = ...; method: 'GET' } }`
const classes = new Map();
const apiDir = path.join(clientDir, 'src/api');
for (const name of fs.readdirSync(apiDir).sort()) {
  const sf = parse(path.join(apiDir, name));
  sf.forEachChild((n) => {
    if (!ts.isVariableStatement(n)) return;
    for (const d of n.declarationList.declarations) {
      const m = /^(\w+)AxiosParamCreator$/.exec(d.name.getText(sf));
      if (!m || !d.initializer) continue;
      const ops = new Map();
      const obj = d.initializer.expression ?? d.initializer;
      const body = ts.isParenthesizedExpression(obj) ? obj.expression : obj;
      const find = (o) => ts.isArrowFunction(o) || ts.isFunctionExpression(o) ? (ts.isBlock(o.body) ? o.body.statements.find((s) => ts.isReturnStatement(s))?.expression : o.body) : o;
      const lit = find(body);
      if (!lit || !ts.isObjectLiteralExpression(lit)) continue;
      for (const p of lit.properties) {
        let route = null, verb = null;
        (function v(x) {
          // `localVarPath = `/p/{id}`.replace(...)`: the literal is the innermost receiver
          if (ts.isVariableDeclaration(x) && x.name.getText(sf) === 'localVarPath' && x.initializer) {
            let i = x.initializer;
            while (ts.isCallExpression(i) && ts.isPropertyAccessExpression(i.expression)) i = i.expression.expression;
            if (ts.isStringLiteralLike(i)) route = i.text;
          }
          if (ts.isPropertyAssignment(x) && x.name.getText(sf) === 'method' && ts.isStringLiteralLike(x.initializer)) verb ??= x.initializer.text;
          ts.forEachChild(x, v);
        })(p);
        if (route && verb) ops.set(p.name.getText(sf), `${verb} ${route}`);
      }
      classes.set(m[1], ops);
    }
  });
}

// client tree: createXApiClient returns { a: new FooApi(..), b: { c: new BarApi(..) } }
const csf = parse(path.join(clientDir, 'entry/api-client.ts'));
const trees = new Map();
csf.forEachChild((n) => {
  if (!ts.isFunctionDeclaration(n) || !n.name) return;
  const ret = n.body.statements.find((s) => ts.isReturnStatement(s))?.expression;
  const conv = (o) => {
    const t = new Map();
    for (const p of o.properties) {
      if (!ts.isPropertyAssignment(p)) continue;
      const k = p.name.getText(csf);
      if (ts.isNewExpression(p.initializer)) t.set(k, classes.get(p.initializer.expression.getText(csf)) ?? new Map());
      else if (ts.isObjectLiteralExpression(p.initializer)) t.set(k, conv(p.initializer));
    }
    return t;
  };
  if (ret && ts.isObjectLiteralExpression(ret)) trees.set(n.name.text, conv(ret));
});
const rootOf = { coreApiClient: 'createCoreApiClient', consoleApiClient: 'createConsoleApiClient', ucApiClient: 'createUcApiClient', publicApiClient: 'createPublicApiClient' };
const roots = new Map(Object.entries(rootOf).map(([k, f]) => [k, trees.get(f)]));

const rows = new Set();
const bad = [];
const files = [];
const clientAbs = path.resolve(clientDir);
function walk(d) {
  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) { if (!['node_modules', '__tests__', 'dist'].includes(e.name) && p !== clientAbs) walk(p); }
    else if (/\.(ts|tsx|vue)$/.test(e.name) && !/\.(test|spec)\.tsx?$/.test(e.name) && !/\.d\.ts$/.test(e.name)) files.push(p);
  }
}
for (const w of webDirs) walk(path.resolve(w));
function source(file) {
  const text = fs.readFileSync(file, 'utf8');
  if (!file.endsWith('.vue')) return text;
  // keep script blocks at their own lines: everything else becomes blanks, newlines kept
  const keep = new Array(text.length).fill(false);
  for (const m of text.matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/g)) {
    const from = m.index + m[0].indexOf('>') + 1;
    for (let i = from; i < from + m[1].length; i++) keep[i] = true;
  }
  return [...text].map((c, i) => (keep[i] || c === '\n' ? c : ' ')).join('');
}
const spot = (spec, p, verb) => spec[p]?.[verb.toLowerCase()] !== undefined;
for (const file of files.sort()) {
  const sf = ts.createSourceFile(file, source(file), ts.ScriptTarget.Latest, true);
  const rel = path.relative(path.resolve(appRoot), file).split(path.sep).join('/');
  const at = (n) => sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1;
  (function visit(n) {
    if (ts.isCallExpression(n) && ts.isPropertyAccessExpression(n.expression)) {
      const names = [];
      let e = n.expression;
      while (ts.isPropertyAccessExpression(e)) { names.unshift(e); e = e.expression; }
      if (ts.isIdentifier(e) && roots.has(e.text)) {
        let node = roots.get(e.text);
        for (const p of names.slice(0, -1)) node = node instanceof Map ? node.get(p.name.text) : undefined;
        const last = names[names.length - 1];
        const op = node instanceof Map ? node.get(last.name.text) : undefined;
        if (typeof op === 'string') {
          rows.add(`${rel}:${at(last.name)} ${op}`);
          const [v, p] = op.split(' ');
          if (!spot(spec, p, v)) bad.push(`not in spec: ${op}`);
        } else bad.push(`unresolved ${rel}:${at(last.name)} ${e.text}.${names.map((x) => x.name.text).join('.')}`);
      }
    }
    ts.forEachChild(n, visit);
  })(sf);
}
for (const b of bad) console.error(b);
console.log('[\n' + [...rows].sort().map((r) => JSON.stringify(r)).join(',\n') + '\n]');
