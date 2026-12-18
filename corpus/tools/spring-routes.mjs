// Shared by the request-truth tools: a text scan of the Spring controllers (literal paths only) and a small matcher
// (most literal route wins, a tie or no route gives none). Independent of the index.
import fs from 'node:fs';
import path from 'node:path';

export function walk(d, ok, out = []) {
  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) { if (e.name !== 'node_modules' && e.name !== 'test') walk(p, ok, out); }
    else if (ok(e.name)) out.push(p);
  }
  return out;
}

// ---- routes: class @RequestMapping base + method mapping annotations, string literals only
const strings = (s) => [...s.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) => m[1]);
function balanced(text, open) {
  let depth = 0, inStr = false;
  for (let i = open; i < text.length; i++) {
    const c = text[i];
    if (inStr) { if (c === '\\') i++; else if (c === '"') inStr = false; }
    else if (c === '"') inStr = true;
    else if (c === '(') depth++;
    else if (c === ')' && --depth === 0) return i;
  }
  return -1;
}
export function scanRoutes(javaDir) {
// `String NAME = "a" + OTHER + "b";` anywhere in the Java sources, by simple name (an ambiguous name is dropped)
const consts = new Map();
for (const file of walk(path.resolve(javaDir), (n) => /\.java$/.test(n))) {
  if (file.includes('/src/test/')) continue;
  for (const m of fs.readFileSync(file, 'utf8').matchAll(/\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*([^;]+);/g)) {
    consts.set(m[1], consts.has(m[1]) && consts.get(m[1]) !== m[2].trim() ? null : m[2].trim());
  }
}
function evalConst(expr, depth = 0) {
  let out = '';
  for (const term of expr.split(/\+(?=(?:[^"]*"[^"]*")*[^"]*$)/).map((t) => t.trim())) {
    const lit = /^"((?:[^"\\]|\\.)*)"$/.exec(term);
    if (lit) { out += lit[1]; continue; }
    const name = /^(?:[A-Za-z_]\w*\.)*([A-Z][A-Z0-9_]*)$/.exec(term)?.[1];
    const v = name && depth < 5 && consts.get(name) ? evalConst(consts.get(name), depth + 1) : null;
    if (v === null || v === undefined) return null;
    out += v;
  }
  return out;
}
// the path values of a mapping's arguments: `("/a")`, `(value = A + "/b")`, `({"/a", "/b"})`; null when one is unknown
function mappingPaths(head) {
  const inner = head.trim().replace(/^\(/, '').replace(/\)$/, '').trim();
  if (!inner) return [];
  const m = /^(?:(?:value|path)\s*=\s*)?([\s\S]*)$/.exec(inner);
  const arg = m[1].replace(/,\s*$/, '').trim().replace(/^\{([\s\S]*)\}$/, '$1');
  if (/^\w+\s*=/.test(inner) && !/^(?:value|path)\s*=/.test(inner)) return [];
  const out = [];
  for (const part of arg.split(/,(?=(?:[^"]*"[^"]*")*[^"]*$)/).map((t) => t.trim()).filter(Boolean)) {
    const v = evalConst(part);
    if (v === null) return null;
    out.push(v);
  }
  return out;
}
const routes = [];
for (const file of walk(path.resolve(javaDir), (n) => /Controller\.java$/.test(n)).sort()) {
  if (file.includes('/src/test/')) continue;
  const text = fs.readFileSync(file, 'utf8');
  const cls = /^(?:public\s+)?(?:abstract\s+)?class\s+\w+/m.exec(text);
  if (!cls) continue;
  let base = '';
  for (const m of text.slice(0, cls.index).matchAll(/@RequestMapping\s*\(/g)) {
    const end = balanced(text, m.index + m[0].length - 1);
    const got = mappingPaths(text.slice(m.index + m[0].length - 1, end + 1).replace(/\b(?:method|params|produces|consumes|headers)\s*=\s*(?:\{[^}]*\}|[^,)]*)/g, ''));
    if (got === null) base = null; // a constant that no literal settles: unknown
    else if (got.length === 1) base = got[0];
  }
  if (base === null) continue;
  for (const m of text.slice(cls.index).matchAll(/@(Get|Post|Put|Delete|Patch|Request)Mapping\b(\s*\()?/g)) {
    const at = cls.index + m.index;
    let args = '';
    if (m[2]) args = text.slice(at + m[0].length - 1, balanced(text, at + m[0].length - 1) + 1);
    let verb = m[1] === 'Request' ? (/RequestMethod\.(\w+)/.exec(args)?.[1] ?? null) : m[1].toUpperCase();
    if (!verb) continue;
    // path literals: before `method =`/`params =`/`produces =`, i.e. the value/path argument or the first positional one
    const head = args.replace(/\b(?:method|params|produces|consumes|headers)\s*=\s*(?:\{[^}]*\}|[^,)]*)/g, '');
    let paths = mappingPaths(head.replace(/,\s*(?=\))/, ''));
    if (paths === null) continue; // an argument that no literal settles cannot be scored
    if (paths.length === 0) paths = [''];
    for (const p of paths) routes.push({ verb: verb.toUpperCase(), path: (base + p).replace(/\/+$/, '') || '/', segs: (base + p).split('/').filter(Boolean) });
  }
}

return routes;
}

const isVar = (s) => /^\{.*\}$/.test(s);
export function join(routes, verb, req) {
  const rs = req.split('/').filter(Boolean);
  let best = null, tie = false;
  for (const r of routes) {
    if (r.verb !== verb || r.segs.length !== rs.length) continue;
    let lit = 0, ok = true;
    for (let i = 0; i < rs.length && ok; i++) {
      if (isVar(r.segs[i])) continue;
      if (r.segs[i] === rs[i]) lit++; else ok = false;
    }
    if (!ok) continue;
    if (!best || lit > best.lit) { best = { r, lit }; tie = false; }
    else if (lit === best.lit && best.r.path !== r.path) tie = true;
  }
  return best && !tie ? best.r.path : null;
}

