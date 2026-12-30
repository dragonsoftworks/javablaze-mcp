// Scores javablaze's answers about an Angular or React frontend against the TypeScript language service, Angular's template
// type checker and the app's own route table. It asks over MCP, as an agent does.
//   node corpus/audit/audit-web.mjs JAR ROOT [misses per group] [group]
// ROOT/frontend needs its node_modules. Generated client files are declarations here, never users.
// OVERLAY=<folder>: ROOT keeps its frontend in parts; the folder holds them put together as frontend/, and parts.json
// names the part each file was copied from. TypeScript reads the whole, javablaze the parts.
import { spawn, spawnSync } from 'node:child_process';
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const [jar, rootArg, showArg = '0', only = ''] = process.argv.slice(2);
const root = fs.realpathSync(rootArg);
const overlay = process.env.OVERLAY && fs.realpathSync(process.env.OVERLAY);
const front = path.join(overlay ?? root, 'frontend');
const parts = overlay ? JSON.parse(fs.readFileSync(path.join(overlay, 'parts.json'), 'utf8')) : {};
// a frontend without node_modules borrows the compiler of another: MODULES=<frontend>
const require = createRequire(path.join(process.env.MODULES ?? front, 'package.json'));
const ts = require('typescript');
const angular = fs.readFileSync(path.join(front, 'package.json'), 'utf8').includes('@angular/core');
const ng = angular ? await import(require.resolve('@angular/compiler')) : undefined;
const show = Number(showArg);
const MOST = 400;

// ---- the program
const configPath = ['tsconfig.spec.json', 'tsconfig.app.json', 'tsconfig.json'].map((f) => path.join(front, f)).filter(fs.existsSync);
const files = new Set();
let options = {};
for (const c of configPath) {
  const parsed = ts.parseJsonConfigFileContent(ts.readConfigFile(c, ts.sys.readFile).config, ts.sys, front);
  options = { ...parsed.options, ...options };
  for (const f of ts.sys.readDirectory(path.join(front, 'src'), ['.ts', '.tsx'])) files.add(f);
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
const rel = (f) => parts[path.relative(front, f)] ?? path.relative(root, f);
const inParts = new Set(Object.values(parts));
const own = program.getSourceFiles().filter((s) => s.fileName.startsWith(path.join(front, 'src')));
const generated = (f) => f.includes('/src/app/api/');
const spec = (f) => /\.(spec|testing|test)\.tsx?$/.test(f) || f.includes('/src/testing/');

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
    if (text.startsWith('Check failed')) throw new Error(`${name} ${JSON.stringify(args)}: ${text}`);
    let tests = false;
    let file = '';
    for (const l of text.split('\n')) {
      tests = l.startsWith('tests (') || (tests && !l.startsWith('== '));
      // the tests below the users only reach the target through other code
      if (tests) continue;
      // rows of one file stand below its name
      const under = /^ {2}(\S+)$/.exec(l);
      if (under) file = under[1];
      const m = /^ {2}(\S+):(\d+) {2}(.*)$/.exec(/^ {4}:\d/.test(l) ? `  ${file}${l.trim()}` : l);
      // a part left out of the whole has no judge
      if (!m || (overlay && !inParts.has(m[1]))) continue;
      rows.push({ file: m[1], line: Number(m[2]), text: m[3] });
      // folded uses: "also :12, :14, +3"
      const also = m && /also ([^;\]]*)/.exec(m[3])?.[1].split(', ');
      for (const a of also ?? []) if (a.startsWith(':')) rows.push({ file: m[1], line: Number(a.slice(1)), text: m[3] });
      if (also?.at(-1).startsWith('+') && m[1].endsWith('.html')) (rows.cut ??= new Map()).set(m[1], Number(/ x(\d+)/.exec(m[3])[1]));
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

/** The places of a template: a line of its own file, or the class that holds it. */
const placeKey = (file, at) => (file.endsWith('.html') ? `${file}:${at}` : around(file, at));

/** Uses of the name at a node outside the generated client and the declaration, imports and exports left out. */
function refs(source, nameNode) {
  const main = new Set();
  const tests = new Set();
  const definitions = new Set([`${source.fileName}:${nameNode.getStart(source)}`]);
  for (const group of service.findReferences(source.fileName, nameNode.getStart(source)) ?? []) {
    for (const r of group.references) {
      if (r.isDefinition) definitions.add(`${r.fileName}:${r.textSpan.start}`);
      if (r.isDefinition || generated(r.fileName) || !r.fileName.startsWith(front) || r.fileName.includes('/node_modules/')) continue;
      const s = program.getSourceFile(r.fileName);
      if (!s) continue;
      let n = token(s, r.textSpan.start);
      while (n && !ts.isImportDeclaration(n) && !ts.isExportDeclaration(n)) n = n.parent;
      if (n) continue;
      (spec(r.fileName) ? tests : main).add(around(rel(r.fileName), line(s, r.textSpan.start)));
    }
  }
  for (const d of definitions) for (const u of memberUses.get(d) ?? []) (u.inSpec ? tests : main).add(placeKey(u.file, u.line));
  return { main, tests };
}
function token(s, pos) {
  let hit = s;
  const go = (n) => { if (n.getStart(s) <= pos && n.end > pos) { hit = n; ts.forEachChild(n, go); } };
  ts.forEachChild(s, go);
  return hit;
}
// the compiler checks no template of a class a spec keeps to itself: such rows stay out of the score
const webKeys = (rows) => new Set(rows.filter((r) => /\.tsx?$/.test(r.file) && !/template; test/.test(r.text) && !generated('/' + r.file)).map((r) => around(r.file, r.line)));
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

// ---- templates: the members each expression, input and output stands for, as Angular's compiler types them
const memberUses = new Map();
if (angular) {
  const cli = await import(require.resolve('@angular/compiler-cli'));
  const configured = cli.readConfiguration(path.join(front, 'tsconfig.app.json')).options;
  const opts = { ...configured, _enableTemplateTypeChecker: true, strictTemplates: true, typeCheckHostBindings: true };
  const compiled = cli.createProgram({ rootNames: list, options: opts, host: cli.createCompilerHost({ options: opts }) });
  const typed = compiled.compiler.getTemplateTypeChecker();
  class Nodes extends ng.CombinedRecursiveAstVisitor {
    all = new Set();
    visit(n) { if (n) this.all.add(n); return super.visit(n); }
  }
  const put = (sym, place) => {
    for (const d of sym?.declarations ?? []) {
      const at = (d.name ?? d).getStart?.();
      const key = `${d.getSourceFile().fileName}:${at}`;
      if (!memberUses.has(key)) memberUses.set(key, new Set());
      memberUses.get(key).add(place);
    }
  };
  const texts = new Map();
  const lineAt = (file, offset) => {
    if (!texts.has(file)) texts.set(file, fs.readFileSync(file, 'utf8'));
    return texts.get(file).slice(0, offset).split('\n').length;
  };
  const symbol = (x) => { try { return typed.getTsSymbolOfSymbol(x); } catch { return undefined; } };
  const read = (cls, roots, file, inSpec) => {
    const nodes = new Nodes();
    roots.forEach((n) => nodes.visit(n));
    for (const n of nodes.all) {
      const expression = /^(Safe)?PropertyRead$/.test(n.constructor.name);
      if (!expression && !/^(BoundAttribute|TextAttribute|BoundEvent)$/.test(n.constructor.name)) continue;
      const found = typed.getSymbolOfNode(n, cls);
      // a template variable is no use of what it was made from
      if (!found || (expression && [3, 4, 11].includes(found.kind))) continue;
      const line = lineAt(file, expression ? n.nameSpan.start : (n.keySpan ?? n.sourceSpan).start.offset);
      for (const b of found.bindings ?? [found]) put(symbol(b), { file: rel(file), line, inSpec });
    }
  };
  for (const f of compiled.getTsProgram().getSourceFiles()) {
    if (f.isDeclarationFile || !f.fileName.startsWith(front)) continue;
    const go = (n) => {
      if (ts.isClassDeclaration(n) && n.name) {
        const roots = typed.getTemplate(n) ?? [];
        if (roots.length) read(n, roots, path.resolve(front, roots[0].sourceSpan.start.file.url), spec(f.fileName));
        const host = typed.getHostElement?.(n);
        if (host) read(n, [...host.bindings, ...host.listeners], f.fileName, spec(f.fileName));
      }
      ts.forEachChild(n, go);
    };
    go(f);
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
        s.add(`used_by ${q}`, main, tests, webKeys((await ask('used_by', { target: q })).filter((r) => !r.text.includes('[path reference'))));
      }
    }
  }
  s.print();
}

// ---- A2. an app without a generated client: the declarations that hold a URL of the route, whatever the verb
if (!angular) {
  const s = new Score('web route callers');
  const verbs = new Map();
  for (const r of await ask('entry_points', { filter: 'routes' })) {
    const [, verb, url] = /^(\S+) (\S+)/.exec(r.text) ?? [];
    if (url?.startsWith('/api/')) verbs.set(url, new Set([...(verbs.get(url) ?? []), verb]));
  }
  const shape = (u) => u.replace(/\{[^}]*\}/g, '*');
  const main = new Map();
  for (const f of own.filter((x) => !spec(x.fileName) && !x.fileName.includes('/src/test/'))) {
    const go = (n) => {
      let text = ts.isStringLiteralLike(n) ? n.text : undefined;
      if (ts.isTemplateExpression(n)) text = n.head.text + n.templateSpans.map((x) => '*' + x.literal.text).join('');
      if (text?.startsWith('/api/')) {
        // what follows a whole path, as in `/api/x${query}`, is its query
        const url = text.replace(/\?.*/, '').replace(/([^/*])\*$/, '$1').replace(/\/$/, '');
        const key = around(rel(f.fileName), line(f, n.getStart(f)));
        main.set(url, new Set([...(main.get(url) ?? []), key]));
      }
      ts.forEachChild(n, go);
    };
    go(f);
  }
  for (const [url, all] of verbs) {
    const got = new Set();
    for (const v of all) webKeys(await ask('used_by', { target: `${v} ${url}` })).forEach((k) => got.add(k));
    const want = main.get(shape(url)) ?? new Set();
    if (want.size || got.size) s.add(`used_by ${url}`, want, new Set(), got);
  }
  s.print();
}

// React Router: from every <Routes> no other route shows, down through the pages shown under /x/*
function reactRoutes() {
  const real = (sym) => (sym && sym.flags & ts.SymbolFlags.Alias ? checker.getAliasedSymbol(sym) : sym);
  const find = (n, test, out = []) => {
    if (test(n)) out.push(n);
    else ts.forEachChild(n, (c) => void find(c, test, out));
    return out;
  };
  const element = (n) => ts.isJsxElement(n) || ts.isJsxSelfClosingElement(n);
  const open = (n) => (ts.isJsxElement(n) ? n.openingElement : n);
  const tag = (n) => open(n).tagName.getText();
  // the page itself: a guard around one element shows that element
  const page = (n) => {
    const inner = ts.isJsxElement(n) ? n.children.filter(element) : [];
    return inner.length === 1 || (inner.length && /Suspense|Fragment/.test(tag(n))) ? page(inner[0]) : n;
  };
  // the declaration a tag names; lazy(() => import(x)) is the default export of x
  const declared = (n) => {
    const d = real(checker.getSymbolAtLocation(open(n).tagName))?.declarations?.[0];
    const call = d && ts.isVariableDeclaration(d) && d.initializer && /lazy\($/.test(d.initializer.getText().slice(0, d.initializer.getText().indexOf('(') + 1)) &&
      find(d, (x) => ts.isCallExpression(x) && x.expression.kind === ts.SyntaxKind.ImportKeyword)[0];
    if (!call) return d;
    const file = checker.getSymbolAtLocation(call.arguments[0]);
    return file && real(checker.getExportsOfModule(file).find((e) => e.name === 'default'))?.declarations?.[0];
  };
  const isRoutes = (n) => element(n) && tag(n) === 'Routes';
  const tables = own.filter((f) => !spec(f.fileName)).flatMap((f) => find(f, isRoutes));
  const nested = new Set();
  const out = [];
  const walk = (n, base) => {
    for (const r of find(n, (x) => x !== n && element(x) && tag(x) === 'Route')) {
      const at = (name) => open(r).attributes.properties.find((p) => ts.isJsxAttribute(p) && p.name.getText() === name);
      const text = at('path')?.initializer;
      const own = text ? (ts.isStringLiteral(text) ? text.text : checker.getTypeAtLocation(text.expression).value) : '';
      const full = `${base}/${own}`.replace(/\/+/g, '/').replace(/(.)\/$/, '$1');
      const shows = at('element') && find(at('element').initializer, element)[0];
      const shown = shows && page(shows);
      if (shown && (text || at('index'))) out.push(`${full} -> ${tag(shown)}`);
      const inside = shown && full.endsWith('/*') && declared(shown);
      if (inside) find(inside, isRoutes).forEach((t) => (nested.add(t), out.push(() => walk(t, full.slice(0, -2)))));
      walk(r, full);
    }
  };
  // which tables are nested is known once all are read: the first pass only marks them
  for (const t of tables) walk(t, '');
  out.length = 0;
  for (const t of tables.filter((x) => !nested.has(x))) walk(t, '');
  for (let i = 0; i < out.length; i++) if (typeof out[i] === 'function') out[i]();
  return out.filter((r) => typeof r === 'string');
}

// ---- B. UI routes: every full path with what it shows
{
  const s = new Score('entry_points ui routes');
  const want = new Set();
  if (fs.existsSync(path.join(front, 'src/app/app.routes.ts'))) {
    const run = spawnSync('node', [path.join(import.meta.dirname, 'ng-routes.mjs'), front], { encoding: 'utf8' });
    if (run.stderr) console.log(run.stderr.trim().split('\n').slice(0, 5).join('\n'));
    run.stdout.split('\n').filter(Boolean).forEach((r) => want.add(r));
  }
  if (!angular) reactRoutes().forEach((r) => want.add(r));
  const got = new Set((await ask('entry_points', { filter: 'ui routes' })).filter((r) => !r.text.includes('not mounted')).map((r) => r.text.replace(/ {2}\[.*/, '')));
  for (const one of new Set([...want, ...got])) s.add('entry_points ui routes', want.has(one) ? new Set([one]) : new Set(), new Set(), got.has(one) ? new Set([one]) : new Set());
  s.print();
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
    const rows = await ask('used_by', { target: q });
    // lines a folded row counts but does not print
    for (const [f, n] of rows.cut ?? []) {
      const wanted = [...main].filter((k) => k.startsWith(`${f}:`));
      if (n >= wanted.length) wanted.filter((k) => !rows.some((r) => k === `${f}:${r.line}`)).forEach((k) => main.delete(k));
    }
    const html = rows.filter((r) => r.file.endsWith('.html')).map((r) => placeKey(r.file, r.line));
    member.add(`used_by ${q}`, main, tests, new Set([...webKeys(rows), ...html]));
  }
  for (const [s, n] of sample([...jobs.type, ...jobs.klass, ...jobs.fn].filter(once))) {
    const place = `${rel(s.fileName)}:${line(s, n.name.getStart(s))}`;
    const got = (await ask('search', { pattern: n.name.text })).filter((r) => !/test\]/.test(r.text) && /\.tsx?$/.test(r.file) && r.text.replace(/ {2}\[.*| \(.*/g, '') === n.name.text).map((r) => `${r.file}:${r.line}`);
    search.add(`search ${n.name.text}`, new Set([place]), new Set(), new Set(got));
  }
  const calls = new Score('web calls');
  const source = new Score('web source');
  const nameOf = (d) => {
    if (!d.name && !ts.isClassDeclaration(d) && !ts.isFunctionDeclaration(d)) return undefined;
    const own = d.name?.getText(d.getSourceFile()) ?? 'default';
    const owners = [];
    for (let p = d.parent; p; p = p.parent) {
      if (ts.isFunctionLike(p) && !ts.isConstructorDeclaration(p)) return undefined;
      if (p.name && !ts.isSourceFile(p) && !ts.isPropertyAssignment(p)) owners.push(p);
    }
    const owner = owners.find((p) => ts.isClassLike(p) || ts.isInterfaceDeclaration(p) || ts.isEnumDeclaration(p)) ?? owners.at(-1);
    return owner ? `${owner.name.getText(owner.getSourceFile())}.${own}` : own;
  };
  const ask1 = async (name, args) => (await rpc('tools/call', { name, arguments: { ...args, root } })).content?.map((c) => c.text).join('\n') ?? '';
  const bodies = [...jobs.fn.filter(once).map(([s, n]) => [s, n, n.name.text]), ...jobs.member.filter(([, , c]) => count.get(c.name.text) === 1).map(([s, m, c]) => [s, m, `${c.name.text}.${m.name.text}`])];
  for (const [s, n, q] of sample(bodies)) {
    const want = new Set();
    const maybe = new Set();
    const visit = (x) => {
      let f = ts.isCallExpression(x) || ts.isNewExpression(x) ? x.expression : ts.isJsxOpeningElement(x) || ts.isJsxSelfClosingElement(x) ? x.tagName : undefined;
      while (f && (ts.isParenthesizedExpression(f) || ts.isNonNullExpression(f))) f = f.expression;
      const at = f && (ts.isPropertyAccessExpression(f) ? f.name : ts.isIdentifier(f) ? f : undefined);
      let sym = at && checker.getSymbolAtLocation(at);
      if (sym && sym.flags & ts.SymbolFlags.Alias) sym = checker.getAliasedSymbol(sym);
      for (const d of sym?.declarations ?? []) {
        const file = d.getSourceFile().fileName;
        if (!file.startsWith(path.join(front, 'src'))) continue;
        const name = nameOf(d);
        // a member of the object a function returns: named after the function, and not asked for
        for (let p = d.parent; !name && p; p = p.parent) if (ts.isFunctionDeclaration(p) && p.name && d.name) maybe.add(`${p.name.text}.${d.name.getText()}`);
        if (name) (generated(file) ? maybe : want).add((ts.isNewExpression(x) ? 'new ' : '') + name);
      }
      ts.forEachChild(x, visit);
    };
    visit(n);
    const got = (await ask('calls', { target: q, depth: 1 })).filter((r) => !/^[A-Z]+ \//.test(r.text)).map((r) => r.text.replace(/ {2}\[.*/, '').replace(/ x\d+$/, ''));
    if (want.size || got.length) calls.add(`calls ${q}`, want, maybe, new Set(got));
    const whole = ts.isVariableDeclaration(n) ? n.parent.parent : n;
    const m = new RegExp(`^${rel(s.fileName).replace(/[.\\[\\]()+$]/g, '\\$&')}:(\\d+)-(\\d+)  `, 'm').exec(await ask1('source', { target: q }));
    const starts = line(s, whole.getStart(s, true)) >= Number(m?.[1]) && Number(m?.[1]) >= line(s, whole.getFullStart());
    source.add(`source ${q}`, new Set([`ends ${line(s, whole.end)}, starts right`]), new Set(), new Set(m ? [`ends ${m[2]}, starts ${starts ? 'right' : m[1]}`] : []));
  }
  [type, klass, template, fn, member, search, calls, source].forEach((x) => x.print());
}
server.kill();
