// Puts the frontend parts of dsw-guidelines together as bin/preset and bin/new do, unedited, for audit-web.mjs.
//   node corpus/audit/overlay.mjs GUIDELINES OUT NODE_MODULES
import fs from 'node:fs';
import path from 'node:path';

const [from, out, modules] = process.argv.slice(2).map((p) => path.resolve(p));
const front = path.join(out, 'frontend');
const parts = {};
fs.rmSync(front, { recursive: true, force: true });
function copy(src, dest) {
  const base = path.join(from, src);
  if (!fs.existsSync(base)) return;
  for (const f of fs.readdirSync(base, { recursive: true })) {
    if (!/\.(ts|html|json|js)$/.test(f) || !fs.statSync(path.join(base, f)).isFile()) continue;
    const to = path.join(dest, f);
    fs.mkdirSync(path.dirname(path.join(front, to)), { recursive: true });
    fs.copyFileSync(path.join(base, f), path.join(front, to));
    parts[to] = path.join(src, f);
  }
}
copy('templates/common/frontend', '');
copy('presets/angular/ui', 'src/app/shared/dsw');
copy('presets/angular/core', 'src/app/core');
copy('presets/angular/util', 'src/app/shared/util');
copy('presets/angular/testing', 'src/testing');
copy('presets/web/util', 'src/app/shared/util');
for (const m of fs.readdirSync(path.join(from, 'presets/modules'))) copy(`presets/modules/${m}/frontend/src`, 'src');
copy('templates/web/frontend', '');
fs.copyFileSync(path.join(from, 'presets/angular/tsconfig.dsw.json'), path.join(front, 'tsconfig.dsw.json'));
// what bin/preset and the client generator write; the repo has none of it, so no part names it
for (const [f, text] of [
  ['module.routes.ts', 'export const MODULE_ROUTES = [];'],
  ['shared/util/module-error-texts.ts', 'export const MODULE_ERROR_TEXTS = {};'],
  ['api/package.json', '{"type":"commonjs"}'],
  ['api/index.js', 'module.exports = {};'],
  ['api/constraints.js', 'module.exports = {};'],
]) {
  const to = path.join(front, 'src/app', f);
  fs.mkdirSync(path.dirname(to), { recursive: true });
  if (!fs.existsSync(to)) fs.writeFileSync(to, text);
}
fs.symlinkSync(modules, path.join(front, 'node_modules'));
fs.writeFileSync(path.join(out, 'parts.json'), JSON.stringify(parts));
