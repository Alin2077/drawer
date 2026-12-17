const fs = require('fs');
const path = require('path');
const { JSDOM } = require('jsdom');

const html = fs.readFileSync(path.join(__dirname, '..', 'web', 'index.html'), 'utf8');
const dom = new JSDOM(html, { runScripts: 'dangerously', url: 'http://localhost/', pretendToBeVisual: true });
const { window } = dom;
const doc = window.document;
const ev = fn => window.eval(fn);

let pass = 0, fail = 0;
function ok(name, cond, extra) {
  if (cond) { pass++; console.log('  ✓ ' + name); }
  else { fail++; console.log('  ✗ ' + name + (extra !== undefined ? '  → 实际: ' + extra : '')); }
}
function click(sel) {
  const el = doc.querySelector(sel);
  if (!el) { console.log('    ! 找不到元素 ' + sel); return null; }
  el.dispatchEvent(new window.MouseEvent('click', { bubbles: true }));
  return el;
}
function type(sel, val) {
  const el = doc.querySelector(sel);
  if (!el) { console.log('    ! 找不到输入框 ' + sel); return null; }
  el.value = val;
  el.dispatchEvent(new window.Event('input', { bubbles: true }));
  return el;
}
const txt = sel => { const el = doc.querySelector(sel); return el ? el.textContent : ''; };
const count = sel => doc.querySelectorAll(sel).length;

console.log('== 启动 ==');
ok('首页标题', txt('.topbar .title') === '抽屉', txt('.topbar .title'));
ok('两个工具格', count('.tile') === 2);
ok('首页显示物品数', txt('.tile .ts').includes('10 件物品'), txt('.tile .ts'));

console.log('== 拆分与规范化 ==');
const pl = s => JSON.parse(ev(`JSON.stringify(parseLine(${JSON.stringify(s)}))`));
let r = pl('护照 放在 鞋柜上层蓝盒子');
ok('放在 → 拆成物品+位置', r.name === '护照' && r.place === '鞋柜上层蓝盒子', JSON.stringify(r));
r = pl('雨伞放在玄关');
ok('无空格也能拆', r.name === '雨伞' && r.place === '玄关', JSON.stringify(r));
r = pl('备用钥匙 收进 书房抽屉');
ok('收进 → 拆', r.name === '备用钥匙' && r.place === '书房抽屉', JSON.stringify(r));
r = pl('护照 鞋柜');
ok('无分隔词按空格拆', r.name === '护照' && r.place === '鞋柜', JSON.stringify(r));
r = pl('护照');
ok('只有物品名时位置为空', r.name === '护照' && r.place === '', JSON.stringify(r));
r = pl('放在桌上的台灯');
ok('分隔词在开头时不误拆', r.name !== '', JSON.stringify(r));
const nn = s => ev(`normPlaceName(${JSON.stringify(s)})`);
ok('多个空格合并为 ·', nn('鞋柜  上层 蓝盒子') === '鞋柜 · 上层 · 蓝盒子', nn('鞋柜  上层 蓝盒子'));
ok('已是 · 的保持不变', nn('鞋柜 · 上层蓝盒子') === '鞋柜 · 上层蓝盒子', nn('鞋柜 · 上层蓝盒子'));

console.log('== 寻物列表 ==');
click('.tile[data-to="find"]');
ok('进入寻物', txt('.topbar .title') === '寻物');
ok('按位置分成 5 组', count('.grouphd') === 5, count('.grouphd'));
ok('列出 10 件物品', count('#find-list .item') === 10, count('#find-list .item'));
ok('借出标签可见', txt('#find-list').includes('借给老王'));

console.log('== 搜索 ==');
type('#find-q', 'hz');
ok('拼音首字母 hz 命中护照与户口本', count('#find-list .item') === 3, count('#find-list .item'));
type('#find-q', '鞋柜');
ok('搜位置返回该位置物品', count('#find-list .item') === 3, count('#find-list .item'));
type('#find-q', '数据线');
ok('搜物品名', count('#find-list .item') === 2, count('#find-list .item'));
type('#find-q', '老王');
ok('搜借用人', count('#find-list .item') === 1, count('#find-list .item'));
type('#find-q', 'zzzz');
ok('无结果有提示', count('#find-list .item') === 0 && !!doc.querySelector('.empty'));
type('#find-q', '');
ok('清空后恢复全部', count('#find-list .item') === 10, count('#find-list .item'));

console.log('== 借出筛选 ==');
click('#find-lent');
ok('筛出 1 件借出', count('#find-list .item') === 1, count('#find-list .item'));
click('#find-lent');
ok('取消筛选', count('#find-list .item') === 10, count('#find-list .item'));

console.log('== 录入：复用已有位置 ==');
click('.fab[data-to="findAdd"]');
ok('进入录入页', txt('.topbar .title') === '记一笔');
type('#add-text', '钥匙 放在 书房第二个抽屉');
ok('拆出物品名', doc.querySelector('[data-in="addName"]').value === '钥匙');
ok('拆出位置', doc.querySelector('[data-in="addPlace"]').value === '书房第二个抽屉');
ok('识别为已有位置', txt('#add-match').includes('已有'), txt('#add-match').slice(0, 60));
click('[data-act="addSave"]');
ok('保存后回到寻物', txt('.topbar .title') === '寻物');
ok('物品数变 11', count('#find-list .item') === 11, count('#find-list .item'));
ok('位置数没增加', ev('db.places.length') === 5, ev('db.places.length'));

console.log('== 录入：新位置 ==');
click('.fab[data-to="findAdd"]');
type('#add-text', '相机 在 书房柜子顶层');
ok('用「在」拆分', doc.querySelector('[data-in="addName"]').value === '相机');
ok('提示为新位置', txt('#add-match').includes('新位置'), txt('#add-match').slice(0, 60));
click('[data-act="addSave"]');
ok('物品数变 12', count('#find-list .item') === 12, count('#find-list .item'));
ok('位置数变 6', ev('db.places.length') === 6, ev('db.places.length'));

console.log('== 录入：相近位置提示 ==');
click('.fab[data-to="findAdd"]');
type('#add-text', '镜头 放 书房柜子');
ok('给出相近位置候选', txt('#add-match').includes('相近'), txt('#add-match').slice(0, 80));
click('[data-act="addChoose"][data-id=""]');
ok('可选择新建', txt('#add-match').includes('拍一张全景'));
click('[data-act="addChoose"]');
ok('点候选后复用', ev('add.chosen') !== '');
click('[data-act="addSave"]');
ok('物品数变 13', count('#find-list .item') === 13, count('#find-list .item'));

console.log('== 规则模拟触发 ==');
ev('go("auto")');
ok('进入自动化', txt('.topbar .title') === '自动化');
ok('3 条规则', count('.rule') === 3, count('.rule'));
click('[data-act="ruleFire"][data-id="r1"]');
ok('弹出模拟通知', txt('#notif-root').includes('出门前带上'), txt('#notif-root').slice(0, 60));
ok('通知带出物品位置', txt('#notif-root').includes('鞋柜 · 上层蓝盒子'));
ok('通知列出两件物品', txt('#notif-root').includes('护照') && txt('#notif-root').includes('户口本'));
ev('go("autoLog")');
ok('生成触发记录', count('.log') === 1, count('.log'));
ok('记录标记已触发', txt('.log').includes('已触发'));

console.log('== 借出后联动跳过 ==');
ev('go("item",{id:"i1"})');
type('[data-in="itemBorrower"]', '小李');
click('[data-act="itemSave"]');
ok('物品已标记借出', ev('db.items.find(i=>i.id==="i1").borrower') === '小李');
ev('go("auto")');
click('[data-act="ruleFire"][data-id="r1"]');
ok('借出的物品被跳过', txt('#notif-root').includes('已借出，跳过 护照'), txt('#notif-root').slice(0, 90));
ok('在位物品仍提醒', txt('#notif-root').includes('户口本'));

console.log('== 全部借出则整条跳过 ==');
ev('go("item",{id:"i2"})');
type('[data-in="itemBorrower"]', '小王');
click('[data-act="itemSave"]');
ev('go("auto")');
click('[data-act="ruleFire"][data-id="r1"]');
ok('整条跳过并说明原因', txt('#toast-root').includes('已跳过'), txt('#toast-root'));
ok('记录里标记跳过', ev('db.logs[0].fired') === false);

console.log('== 新建规则 ==');
ev('go("autoEdit")');
type('[data-in="ruleName"]', '测试规则');
click('[data-act="actPick"][data-id="i4"]');
ok('选中一件物品', ev('ruleDraft.action.itemIds.length') === 1, ev('ruleDraft.action.itemIds.length'));
click('[data-act="ruleSave"]');
ok('规则数变 4', ev('db.rules.length') === 4, ev('db.rules.length'));
ok('回到规则列表', txt('.topbar .title') === '自动化');

console.log('== 持久化 ==');
const raw = window.localStorage.getItem('choutie.db.v1');
ok('已写入 localStorage', !!raw && JSON.parse(raw).items.length === 13, raw ? JSON.parse(raw).items.length : 'null');

console.log('== 删除位置级联 ==');
ev('go("place",{id:"p1"})');
ok('位置详情显示物品', txt('.main').includes('这里有'));
click('[data-act="placeDelete"]');
ok('弹出确认', !!doc.querySelector('#modal-root.show'));
click('[data-act="modalYes"]');
ok('位置被删除', ev('db.places.find(p=>p.id==="p1")') === undefined);
ok('该位置物品一并删除', ev('db.items.filter(i=>i.placeId==="p1").length') === 0);
ok('规则里的失效物品被清理', ev('db.rules.every(r=>r.action.type!=="NOTIFY_ITEM"||r.action.itemIds.every(id=>db.items.some(i=>i.id===id)))') === true);

console.log(`\n通过 ${pass} 项，失败 ${fail} 项`);
process.exit(fail ? 1 : 0);
