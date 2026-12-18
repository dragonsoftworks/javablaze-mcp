// Builds the `requestTypes` truth: for each truth request site, the TypeScript type the call literally names.
// Usage: node request-types.mjs <typescript-dir> <truth.json> <app-root>   (rows: "file:line VERB /path  TypeName")
// Independent of the index: sites come from the `requests` truth, the call and its types from the TypeScript AST.
// Named: a generic argument (get<Order>()), a `schema:` option, an annotated result (const r: Order = ...), z.infer<typeof S> names S.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const [tsDir, truthFile, appRoot] = process.argv.slice(2);
const ts = createRequire(path.join(path.resolve(tsDir), 'x.js'))('typescript');
const WRAPPERS = new Set(['Array', 'ReadonlyArray', 'Promise', 'Partial', 'Readonly', 'Required', 'NonNullable', 'Awaited', 'AxiosResponse']);

// the first type name a written type node names; wrappers and arrays are seen through
function named(t) {
  if (!t) return null;
  if (ts.isTypeReferenceNode(t)) {
    const n = t.typeName;
    if (ts.isIdentifier(n) && !WRAPPERS.has(n.text)) return n.text;
    for (const a of t.typeArguments ?? []) { const r = named(a); if (r) return r; }
    return null;
  }
  if (ts.isArrayTypeNode(t) || ts.isParenthesizedTypeNode(t)) return named(t.elementType ?? t.type);
  if (ts.isTypeQueryNode(t) && ts.isIdentifier(t.exprName)) return t.exprName.text;
  return null;
}

const truth = JSON.parse(fs.readFileSync(truthFile, 'utf8'));
const byFile = new Map();
for (const row of truth.requests ?? []) {
  const m = /^(.*):(\d+) (\S+ \S+)$/.exec(row);
  if (!m) continue;
  if (!byFile.has(m[1])) byFile.set(m[1], []);
  byFile.get(m[1]).push({ line: Number(m[2]), rest: m[3] });
}
const rows = new Set();
for (const [rel, sites] of byFile) {
  const file = path.join(path.resolve(appRoot), rel);
  if (!fs.existsSync(file)) continue;
  const sf = ts.createSourceFile(file, fs.readFileSync(file, 'utf8'), ts.ScriptTarget.Latest, true);
  const lineOf = (n) => sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1;
  (function visit(n) {
    if (ts.isCallExpression(n)) {
      const f = n.expression;
      const at = ts.isPropertyAccessExpression(f) ? lineOf(f.name) : lineOf(f);
      for (const s of sites.filter((x) => x.line === at)) {
        let t = n.typeArguments?.length ? named(n.typeArguments[0]) : null;
        // a Zod schema passed as the `schema:` option of the call names the type
        if (!t && n.arguments[0] && ts.isObjectLiteralExpression(n.arguments[0])) {
          const sp = n.arguments[0].properties.find((x) => ts.isPropertyAssignment(x) && x.name.getText(sf) === 'schema' && ts.isIdentifier(x.initializer));
          if (sp) t = sp.initializer.text;
        }
        if (!t) {
          let p = n.parent;
          if (p && ts.isAwaitExpression(p)) p = p.parent;
          if (p && ts.isVariableDeclaration(p) && p.type) t = named(p.type);
        }
        if (t) rows.add(`${rel}:${s.line} ${s.rest}  ${t}`);
      }
    }
    ts.forEachChild(n, visit);
  })(sf);
}
console.log('[\n' + [...rows].sort().map((r) => JSON.stringify(r)).join(',\n') + '\n]');
