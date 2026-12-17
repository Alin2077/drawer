const fs = require('fs');
const path = require('path');
const dir = __dirname;

const tpl = fs.readFileSync(path.join(dir, 'template.html'), 'utf8');
const py = fs.readFileSync(path.join(dir, 'table.json'), 'utf8').trim();
if (!tpl.includes('/*__PY_TABLE__*/')) { console.error('占位符缺失'); process.exit(1); }

const out = tpl.replace('/*__PY_TABLE__*/', () => py);
const outDir = path.join(dir, '..', 'web');
fs.mkdirSync(outDir, { recursive: true });
fs.writeFileSync(path.join(outDir, 'index.html'), out);
console.log('已写出 index.html，字符数:', out.length);

const m = out.match(/<script>([\s\S]*?)<\/script>/);
fs.writeFileSync(path.join(dir, 'check.js'), m[1]);
console.log('脚本字符数:', m[1].length);
