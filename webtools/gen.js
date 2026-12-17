const { pinyin } = require('pinyin-pro');

const dec = new TextDecoder('gbk');
console.error('API check:', pinyin('护照', { pattern: 'first', toneType: 'none' }));
console.error('decode check:', dec.decode(Uint8Array.from([0xB0, 0xA1])));

const groups = {};
let count = 0;
for (let q = 0xB0; q <= 0xD7; q++) {
  for (let w = 0xA1; w <= 0xFE; w++) {
    if (q === 0xD7 && w > 0xF9) break;
    const ch = dec.decode(Uint8Array.from([q, w]));
    if (!ch || ch === '\uFFFD') continue;
    const first = pinyin(ch, { pattern: 'first', toneType: 'none' }).toLowerCase();
    const letter = (first || '?')[0];
    if (letter < 'a' || letter > 'z') continue;
    (groups[letter] ||= []).push(ch);
    count++;
  }
}

const out = {};
for (const k of Object.keys(groups).sort()) out[k] = groups[k].join('');
console.error('chars:', count, 'letters:', Object.keys(out).length);
console.log(JSON.stringify(out));
