// Scores javablaze's answers about an Angular frontend against the TypeScript language service and Angular's template
// parser. It asks over MCP, as an agent does.
//   node corpus/audit/audit-web.mjs JAR ROOT [misses per group] [group]
// ROOT/frontend needs its node_modules. Generated client files are declarations here, never users.
import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const [jar, rootArg, showArg = '0', only = ''] = process.argv.slice(2);
const root = fs.realpathSync(rootArg);
const front = path.join(root, 'frontend');
const require = createRequire(path.join(front, 'package.json'));
const ts = require('typescript');
const ng = await import(require.resolve('@angular/compiler'));
const show = Number(showArg);
const MOST = 400;

// ---- the program
const configPath = ['tsconfig.spec.json', 'tsconfig.app.json', 'tsconfig.json'].map((f) => path.join(front, f)).filter(fs.existsSync);
const files = new Set();
let options = {};
for (const c of configPath) {
  const parsed = ts.parseJsonConfigFileContent(ts.readConfigFile(c, ts.sys.readFile).config, ts.sys, front);
  options = { ...parsed.options, ...options };
  for (const f of ts.sys.readDirectory(path.join(front, 'src'), ['.ts'])) files.add(f);
}
options = { ...options, noEmit: true, skipLibCheck: true, composite: false, incremental: false };
const list = [...files];
const service = ts.createLanguageService({
  getScriptFileNames: () => list,
  getScriptVersion: () => '1',
  getScriptSnapshot: (f) => (fs.existsSync(f) ? ts.ScriptSnapshot.fromString(fs.readFileSync(f, 'utf8')) : undefined),
  getCurrentDirectory: () => front,
  getCompilationSettings: () => options,
  getDefaultLibFileName: (o) => ts.getDefaultLibFilePath(o),
  fileExists: ts.sys.fileExists,
  readFile: ts.sys.readFile,
  readDirectory: ts.sys.readDirectory,
  directoryExists: ts.sys.directoryExists,
  getDirectories: ts.sys.getDirectories,
  realpath: ts.sys.realpath,
});
const program = service.getProgram();
const checker = program.getTypeChecker();
const rel = (f) => path.relative(root, f);
const own = program.getSourceFiles().filter((s) => s.fileName.startsWith(path.join(front, 'src')));
const generated = (f) => f.includes('/src/app/api/');
const spec = (f) => /\.(spec|testing|test)\.ts$/.test(f) || f.includes('/src/testing/');

// ---- declarations by line
const spans = new Map();
const named = (n) =>
  (ts.isClassDeclaration(n) || ts.isFunctionDeclaration(n) || ts.isInterfaceDeclaration(n) || ts.isTypeAliasDeclaration(n) ||
    ts.isEnumDeclaration(n) || ts.isMethodDeclaration(n) || ts.isPropertyDeclaration(n) || ts.isConstructorDeclaration(n) ||
    ts.isGetAccessor(n) || ts.isSetAccessor(n) || ts.isMethodSignature(n) || ts.isPropertySignature(n));
for (const s of own) {
  const rows = [];
  const walk = (n, top) => {
    const variable = top && ts.isVariableStatement(n);
    if (named(n) || variable) rows.push([line(s, n.getStart(s)), line(s, n.end), n]);
    // a member is its own place; what stands inside a function is the function's
    if (ts.isClassDeclaration(n) || ts.isInterfaceDeclaration(n) || ts.isSourceFile(n)) ts.forEachChild(n, (c) => walk(c, ts.isSourceFile(n)));
  };
  walk(s, true);
  spans.set(rel(s.fileName), rows);
}
function line(s, pos) {
  return s.getLineAndCharacterOfPosition(pos).line + 1;
}
function around(file, at) {
  let best = null;
  for (const r of spans.get(file) ?? []) if (r[0] <= at && r[1] >= at && (!best || r[1] - r[0] <= best[1] - best[0])) best = r;
  return best ? `${file}#${best[0]}` : `${file} (file)`;
}

// ---- javablaze over MCP
const server = spawn('java', ['--enable-native-access=ALL-UNNAMED', '-jar', jar, 'mcp', root], { stdio: ['pipe', 'pipe', 'ignore'] });
let buffer = '';
let next = 1;
const waiting = new Map();
server.stdout.on('data', (d) => {
  buffer += d;
  for (let i; (i = buffer.indexOf('\n')) >= 0; buffer = buffer.slice(i + 1)) {
    const m = JSON.parse(buffer.slice(0, i));
    if (m.id && waiting.has(m.id)) waiting.get(m.id)(m.result ?? m.error);
    waiting.delete(m.id);
  }
});
const send = (method, params, id) => server.stdin.write(JSON.stringify({ jsonrpc: '2.0', method, params, ...(id ? { id } : {}) }) + '\n');
const rpc = (method, params) => new Promise((done) => { const id = next++; waiting.set(id, done); send(method, params, id); });
await rpc('initialize', { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 'audit', version: '1' } });
send('notifications/initialized', {});
async function ask(name, args) {
  const rows = [];
  for (let page = 1; page < 40; page++) {
    const r = await rpc('tools/call', { name, arguments: { ...args, root, ...(page > 1 ? { page } : {}) } });
    const text = r.content?.map((c) => c.text).join('\n') ?? '';
    for (const l of text.split('\n')) {
      const m = /^ {2}(\S+):(\d+) {2}(.*)$/.exec(l);
      if (m) rows.push({ file: m[1], line: Number(m[2]), text: m[3] });
    }
    if (!text.includes('more (page')) break;
  }
  return rows;
}

// ---- scoring
class Score {
  constructor(name) { Object.assign(this, { name, hit: 0, wrong: 0, missed: 0, asked: 0, perfect: 0, misses: [] }); }
  add(q, want, allowed, got) {
    this.asked++;
    const bad = [...got].filter((g) => !want.has(g) && !allowed.has(g));
    const gone = [...want].filter((w) => !got.has(w));
    this.hit += want.size - gone.length;
    this.wrong += bad.length;
    this.missed += gone.length;
    if (!bad.length && !gone.length) this.perfect++;
    bad.forEach((b) => this.misses.push(`  WRONG  ${q}  ->  ${b}`));
    gone.forEach((g) => this.misses.push(`  MISSED ${q}  ->  ${g}`));
  }
  print() {
    if (!this.asked || !this.name.startsWith(only)) return;
    const pc = (a, b) => (a + b ? (100 * a) / (a + b) : 100).toFixed(1).padStart(5);
    console.log(`${this.name.padEnd(24)} precision ${pc(this.hit, this.wrong)}  recall ${pc(this.hit, this.missed)}  perfect answers ${((100 * this.perfect) / this.asked).toFixed(1).padStart(5)}% of ${this.asked}`);
    const step = Math.max(1, Math.floor(this.misses.length / Math.max(1, show)));
    this.misses.filter((_, i) => i % step === 0).slice(0, show).forEach((m) => console.log(m));
  }
}
const sample = (all) => all.filter((_, i) => i % Math.ceil(all.length / MOST) === 0);

/** Uses of the name at a node outside the generated client and the declaration, imports and exports left out. */
function refs(source, nameNode) {
  const main = new Set();
  const tests = new Set();
  for (const group of service.findReferences(source.fileName, nameNode.getStart(source)) ?? []) {
    for (const r of group.references) {
      if (r.isDefinition || generated(r.fileName) || !r.fileName.startsWith(front)) continue;
      const s = program.getSourceFile(r.fileName);
      if (!s) continue;
      let n = token(s, r.textSpan.start);
      while (n && !ts.isImportDeclaration(n) && !ts.isExportDeclaration(n)) n = n.parent;
      if (n) continue;
      (spec(r.fileName) ? tests : main).add(around(rel(r.fileName), line(s, r.textSpan.start)));
    }
  }
  return { main, tests };
}
function token(s, pos) {
  let hit = s;
  const go = (n) => { if (n.getStart(s) <= pos && n.end > pos) { hit = n; ts.forEachChild(n, go); } };
  ts.forEachChild(s, go);
  return hit;
}
const webKeys = (rows) => new Set(rows.filter((r) => r.file.endsWith('.ts') && !generated('/' + r.file)).map((r) => around(r.file, r.line)));
const selfKeys = (s, n) => around(rel(s.fileName), line(s, n.getStart(s)));

// ---- templates: which component uses which, by selector
const components = [];
for (const s of own) {
  if (generated(s.fileName)) continue;
  const go = (n) => {
    if (ts.isClassDeclaration(n) && n.name) {
      for (const d of ts.getDecorators(n) ?? []) {
        const call = d.expression;
        if (!ts.isCallExpression(call) || !['Component', 'Directive', 'Pipe'].includes(call.expression.getText(s))) continue;
        const meta = call.arguments[0];
        const get = (k) => (meta && ts.isObjectLiteralExpression(meta) ? meta.properties.find((p) => p.name?.getText(s) === k)?.initializer : undefined);
        const text = (e) => (e && ts.isStringLiteralLike(e) ? e.text : undefined);
        const url = text(get('templateUrl'));
        const file = url ? path.join(path.dirname(s.fileName), url) : undefined;
        components.push({
          name: n.name.text, source: s, node: n, kind: call.expression.getText(s), selector: text(get('selector')) ?? '', pipe: text(get('name')),
          template: file && fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : text(get('template')), templateFile: file ?? s.fileName,
          templateNode: file ? undefined : get('template'), imports: get('imports'),
        });
      }
    }
    ts.forEachChild(n, go);
  };
  go(s);
}

/** Imported classes of a component, arrays of classes opened. */
function importedBy(c) {
  const out = new Set();
  const open = (e) => {
    if (ts.isArrayLiteralExpression(e)) return e.elements.forEach(open);
    if (ts.isAsExpression(e)) return open(e.expression);
    let sym = checker.getSymbolAtLocation(ts.isSpreadElement(e) ? e.expression : e);
    if (sym && sym.flags & ts.SymbolFlags.Alias) sym = checker.getAliasedSymbol(sym);
    const d = sym?.declarations?.[0];
    if (d && ts.isVariableDeclaration(d) && d.initializer) return open(d.initializer);
    if (d && ts.isClassDeclaration(d)) out.add(d);
  };
  if (c.imports) open(c.imports);
  return out;
}

/** Class node -> places of the templates that use it. */
const templateUses = new Map();
for (const c of components) {
  if (!c.template) continue;
  const used = [...importedBy(c)].map((d) => components.find((x) => x.node === d)).filter(Boolean);
  const matcher = new ng.SelectorMatcher();
  for (const u of used) if (u.selector) matcher.addSelectables(ng.CssSelector.parse(u.selector), u);
  const hit = new Set();
  const visit = (n) => {
    if (!n || typeof n !== 'object') return;
    if (Array.isArray(n)) return n.forEach(visit);
    if (n.name !== undefined && n.attributes && n.children) {
      const sel = new ng.CssSelector();
      sel.setElement(n.name);
      for (const a of [...n.attributes, ...(n.inputs ?? []), ...(n.outputs ?? [])]) {
        sel.addAttribute(a.name, typeof a.value === 'string' ? a.value : '');
        if (a.name === 'class' && typeof a.value === 'string') a.value.split(/\s+/).filter(Boolean).forEach((k) => sel.addClassName(k));
      }
      matcher.match(sel, (_, u) => hit.add(u));
    }
    for (const k of ['children', 'branches', 'cases', 'groups', 'empty', 'placeholder', 'loading', 'error']) visit(n[k]);
  };
  visit(ng.parseTemplate(c.template, c.templateFile, { preserveWhitespaces: false }).nodes);
  for (const u of used) if (u.pipe && new RegExp(`\\|\\s*${u.pipe}\\b`).test(c.template)) hit.add(u);
  for (const u of hit) {
    if (!templateUses.has(u.node)) templateUses.set(u.node, new Set());
    templateUses.get(u.node).add(c);
  }
}

// ---- A. routes: the callers of the generated client method
{
  const s = new Score('web route callers');
  for (const f of own.filter((x) => /\/src\/app\/api\/api\/.*\.service\.ts$/.test(x.fileName))) {
    for (const c of f.statements.filter(ts.isClassDeclaration)) {
      for (const m of c.members.filter((x) => ts.isMethodDeclaration(x) && x.body)) {
        const body = m.body.getText(f);
        const verb = /\.request<[^>]*(?:<[^>]*>)?[^>]*>\('(\w+)'/.exec(body)?.[1];
        const raw = /localVarPath = `([^`]*)`/.exec(body)?.[1];
        if (!verb || !raw) continue;
        const url = raw.replace(/\$\{this\.configuration\.encodeParam\(\{name: "([^"]+)"[^}]*\}\)\}/g, '{$1}');
        const { main, tests } = refs(f, m.name);
        const q = `${verb.toUpperCase()} ${url}`;
        s.add(`used_by ${q}`, main, tests, webKeys(await ask('used_by', { target: q })));
      }
    }
  }
  s.print();
}

// ---- B. UI routes: every full path with what it shows
{
  const s = new Score('entry_points ui routes');
  const want = new Set();
  const target = (sym) => { while (sym && sym.flags & ts.SymbolFlags.Alias) sym = checker.getAliasedSymbol(sym); return sym; };
  const seen = new Set();
  const loaded = (fn) => {
    // () => import("x").then((m) => m.Y), or () => import("x") with a default export
    let mod; let member = 'default';
    const go = (n) => {
      if (ts.isCallExpression(n) && n.expression.kind === ts.SyntaxKind.ImportKeyword) mod = n.arguments[0];
      if (ts.isCallExpression(n) && ts.isPropertyAccessExpression(n.expression) && n.expression.name.text === 'then') {
        const b = n.arguments[0]?.body;
        if (b && ts.isPropertyAccessExpression(b)) member = b.name.text;
      }
      ts.forEachChild(n, go);
    };
    go(fn);
    const m = mod && checker.getSymbolAtLocation(mod);
    return m && target(checker.getExportsOfModule(m).find((x) => x.name === member));
  };
  const initial = (sym) => {
    const d = target(sym)?.declarations?.[0];
    if (!d) return undefined;
    if (ts.isVariableDeclaration(d)) return d.initializer;
    if (ts.isExportAssignment(d)) return d.expression;
    return undefined;
  };
  const join = (a, b) => ('/' + a + '/' + b).replace(/\/+/g, '/').replace(/(.)\/$/, '$1');
  const routes = (e, base, depth) => {
    if (!e || depth > 12) return;
    if (ts.isAsExpression(e) || ts.isSatisfiesExpression(e) || ts.isParenthesizedExpression(e)) return routes(e.expression, base, depth);
    if (ts.isIdentifier(e)) return routes(initial(checker.getSymbolAtLocation(e)), base, depth + 1);
    if (ts.isSpreadElement(e)) return routes(e.expression, base, depth);
    if (ts.isArrayLiteralExpression(e)) return e.elements.forEach((x) => routes(x, base, depth));
    if (ts.isConditionalExpression(e)) { routes(e.whenTrue, base, depth); return routes(e.whenFalse, base, depth); }
    if (ts.isCallExpression(e)) {
      // a function that returns routes, or a call on an array of routes
      const d = target(checker.getSymbolAtLocation(e.expression))?.declarations?.[0];
      const f = d && ts.isVariableDeclaration(d) ? d.initializer : d;
      if (f?.body && generated(f.getSourceFile().fileName) === false && f.getSourceFile().fileName.startsWith(front)) {
        if (!ts.isBlock(f.body)) return routes(f.body, base, depth + 1);
        ts.forEachChild(f.body, (x) => ts.isReturnStatement(x) && routes(x.expression, base, depth + 1));
      } else if (ts.isPropertyAccessExpression(e.expression)) routes(e.expression.expression, base, depth + 1);
      return;
    }
    if (!ts.isObjectLiteralExpression(e)) return;
    const get = (k) => { const p = e.properties.find((x) => x.name?.getText() === k); return p && (ts.isShorthandPropertyAssignment(p) ? p.name : p.initializer ?? p); };
    e.properties.filter(ts.isSpreadAssignment).forEach((x) => routes(x.expression, base, depth + 1));
    const p = get('path');
    const text = p && (ts.isStringLiteralLike(p) ? p.text : checker.getTypeAtLocation(p).value);
    const full = text === undefined ? base : join(base, text);
    const shown = get('component') ? target(checker.getSymbolAtLocation(get('component')))?.name : get('loadComponent') ? classOf(loaded(get('loadComponent'))) : undefined;
    if (shown) want.add(`${full} -> ${shown}`);
    if (get('children')) routes(get('children'), full, depth + 1);
    if (get('loadChildren')) {
      const l = loaded(get('loadChildren'));
      const key = full + '|' + l?.declarations?.[0]?.getSourceFile().fileName + (l?.name ?? '');
      if (l && !seen.has(key)) { seen.add(key); routes(initial(l), full, depth + 1); }
    }
  };
  const classOf = (sym) => sym && (sym.name === 'default' ? sym.declarations?.[0]?.name?.text ?? initial(sym)?.getText() : sym.name);
  const app = own.find((x) => x.fileName.endsWith('/app/app.routes.ts'));
  if (app) for (const st of app.statements) if (ts.isVariableStatement(st)) for (const d of st.declarationList.declarations) if (d.name.getText(app) === 'routes') routes(d.initializer, '', 0);
  const got = new Set((await ask('entry_points', { filter: 'ui routes' })).map((r) => r.text.replace(/ {2}\[.*/, '')));
  for (const one of new Set([...want, ...got])) s.add('entry_points ui routes', want.has(one) ? new Set([one]) : new Set(), new Set(), got.has(one) ? new Set([one]) : new Set());
  if (want.size || got.size) s.print();
}

// ---- C to F. declarations: types, classes, functions, members
{
  const type = new Score('web used_by type');
  const klass = new Score('web used_by class');
  const template = new Score('web component templates');
  const fn = new Score('web used_by function');
  const member = new Score('web used_by member');
  const search = new Score('web search');
  const jobs = { type: [], klass: [], fn: [], member: [] };
  const count = new Map();
  for (const s of own) {
    if (spec(s.fileName)) continue;
    for (const st of s.statements) {
      const names = ts.isVariableStatement(st) ? st.declarationList.declarations.filter((d) => ts.isIdentifier(d.name)) : st.name ? [st] : [];
      for (const n of names) {
        count.set(n.name.text, (count.get(n.name.text) ?? 0) + 1);
        const model = s.fileName.includes('/src/app/api/model/');
        if (generated(s.fileName) && !model) continue;
        if (ts.isInterfaceDeclaration(n) || ts.isTypeAliasDeclaration(n)) jobs.type.push([s, n]);
        else if (ts.isClassDeclaration(n)) {
          jobs.klass.push([s, n]);
          for (const m of n.members) if (m.name && ts.isIdentifier(m.name) && !ts.getModifiers(m)?.some((x) => x.kind === ts.SyntaxKind.PrivateKeyword)) jobs.member.push([s, m, n]);
        } else if (ts.isFunctionDeclaration(n) || (ts.isVariableDeclaration(n) && !model)) jobs.fn.push([s, n]);
      }
    }
  }
  const once = ([, n]) => count.get(n.name.text) === 1;
  for (const [s, n] of sample(jobs.type.filter(once))) {
    const { main, tests } = refs(s, n.name);
    tests.add(selfKeys(s, n));
    type.add(`used_by ${n.name.text}`, main, tests, webKeys(await ask('used_by', { target: n.name.text })));
  }
  for (const [s, n] of sample(jobs.klass.filter(once))) {
    const { main, tests } = refs(s, n.name);
    tests.add(selfKeys(s, n));
    const rows = await ask('used_by', { target: n.name.text });
    const users = [...(templateUses.get(n) ?? [])];
    // a row in a template, or at the component whose template it is
    const inside = (c, r) => (c.templateNode ? r.file === rel(c.source.fileName) && r.line >= line(c.source, c.templateNode.getStart(c.source)) && r.line <= line(c.source, c.templateNode.end) : r.file === rel(c.templateFile));
    if (users.length) template.add(`used_by ${n.name.text}`, new Set(users.map((c) => rel(c.templateFile))), new Set(), new Set(rows.filter((r) => r.file.endsWith('.html') || users.some((c) => inside(c, r))).map((r) => r.file)));
    // calls of its members are fair rows of a class
    for (const m of n.members) if (m.name && ts.isIdentifier(m.name)) { const x = refs(s, m.name); [...x.main, ...x.tests].forEach((k) => tests.add(k)); }
    users.forEach((c) => tests.add(selfKeys(c.source, c.node)));
    klass.add(`used_by ${n.name.text}`, main, tests, webKeys(rows));
  }
  for (const [s, n] of sample(jobs.fn.filter(once))) {
    const { main, tests } = refs(s, n.name);
    tests.add(around(rel(s.fileName), line(s, n.name.getStart(s))));
    fn.add(`used_by ${n.name.text}`, main, tests, webKeys(await ask('used_by', { target: n.name.text })));
  }
  for (const [s, m, c] of sample(jobs.member.filter(([, , c]) => count.get(c.name.text) === 1))) {
    const { main, tests } = refs(s, m.name);
    tests.add(around(rel(s.fileName), line(s, m.name.getStart(s))));
    const q = `${c.name.text}.${m.name.text}`;
    member.add(`used_by ${q}`, main, tests, webKeys(await ask('used_by', { target: q })));
  }
  for (const [s, n] of sample([...jobs.type, ...jobs.klass, ...jobs.fn].filter(once))) {
    const place = `${rel(s.fileName)}:${line(s, n.name.getStart(s))}`;
    const got = (await ask('search', { pattern: n.name.text })).filter((r) => /\.ts$/.test(r.file) && r.text.replace(/ {2}\[.*| \(.*/g, '') === n.name.text).map((r) => `${r.file}:${r.line}`);
    search.add(`search ${n.name.text}`, new Set([place]), new Set(), new Set(got));
  }
  [type, klass, template, fn, member, search].forEach((x) => x.print());
}
server.kill();
