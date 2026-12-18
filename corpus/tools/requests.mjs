// Builds the `requests` truth of a generated-client app: web call site -> "METHOD /path".
// Usage: node requests.mjs <typescript-dir> <openapi.yaml> <src-dir> <app-root>  (rows are app-root relative)
// Independent of the index: operations come from the spec, call sites from the TypeScript AST.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const [tsDir, specFile, srcDir, appRoot] = process.argv.slice(2);
const ts = createRequire(path.join(path.resolve(tsDir), 'x.js'))('typescript');

// spec: `  /path:` / `    verb:` / `      operationId: x` (the TypeSpec output layout)
const ops = new Map();
let route = null;
let verb = null;
for (const line of fs.readFileSync(specFile, 'utf8').split('\n')) {
  if (/^components:/.test(line)) break;
  let m;
  if ((m = /^ {2}(\/\S*):\s*$/.exec(line))) { route = m[1]; verb = null; }
  else if ((m = /^ {4}(get|put|post|delete|patch|head|options):\s*$/.exec(line))) verb = m[1].toUpperCase();
  else if ((m = /^ {6}operationId:\s*(\S+)/.exec(line)) && route && verb) ops.set(m[1], `${verb} ${route}`);
}

const rows = new Set();
const files = [];
(function walk(d) {
  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) { if (e.name !== 'node_modules' && e.name !== '__tests__' && e.name !== 'generated-sources') walk(p); }
    else if (/\.(ts|tsx)$/.test(e.name) && !/\.(test|spec)\.tsx?$/.test(e.name)) files.push(p);
  }
})(srcDir);

for (const file of files.sort()) {
  const sf = ts.createSourceFile(file, fs.readFileSync(file, 'utf8'), ts.ScriptTarget.Latest, true);
  const rel = path.relative(path.resolve(appRoot), path.resolve(file)).split(path.sep).join('/');
  const at = (n) => sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1;
  // local names of the client singletons, also under an import alias
  const clients = new Set();
  sf.forEachChild((n) => {
    if (ts.isImportDeclaration(n) && n.importClause?.namedBindings && ts.isNamedImports(n.importClause.namedBindings)) {
      for (const e of n.importClause.namedBindings.elements) {
        if (/ApiClient$/.test((e.propertyName ?? e.name).text)) clients.add(e.name.text);
      }
    }
  });
  (function visit(n) {
    if (ts.isCallExpression(n)) {
      const f = n.expression;
      if (ts.isPropertyAccessExpression(f) && clients.has(f.expression.getText(sf).split('.').pop())) {
        const op = f.name.text.replace(/Raw$/, '');
        if (ops.has(op)) rows.add(`${rel}:${at(f.name)} ${ops.get(op)}`);
      } else if (ts.isIdentifier(f) && f.text === 'fetch') {
        const [url, opts] = n.arguments;
        if (url && ts.isStringLiteralLike(url) && url.text.startsWith('/')) {
          let method = 'GET';
          if (opts && ts.isObjectLiteralExpression(opts)) {
            for (const p of opts.properties) {
              if (ts.isPropertyAssignment(p) && p.name.getText(sf) === 'method' && ts.isStringLiteralLike(p.initializer)) method = p.initializer.text.toUpperCase();
            }
          }
          rows.add(`${rel}:${at(f)} ${method} ${url.text}`);
        }
      }
    }
    ts.forEachChild(n, visit);
  })(sf);
}
// one JSON array, sorted, one row per line: a readable diff
console.log('[\n' + [...rows].sort().map((r) => JSON.stringify(r)).join(',\n') + '\n]');
