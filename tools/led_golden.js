// Sinh test/led-golden.txt từ bản JavaScript của bộ vẽ đèn (web/index.html): node tools/led_golden.js
// Tests.java vẽ lại bằng LedArt.java và so khớp, để hình xem trước trên trang luôn giống đèn thật.
const fs = require('fs'), path = require('path'), root = path.join(__dirname, '..');
const html = fs.readFileSync(path.join(root, 'web/index.html'), 'utf8');
const LA = new Function(html.split('/*LED-ART-BEGIN*/')[1].split('/*LED-ART-END*/')[0] + ';return LA')();
const java = fs.readFileSync(path.join(root, 'src/vn/r1/troly/LedArt.java'), 'utf8');
const kinds = part => [...new Set([...part.matchAll(/case "([a-z_]+)"/g)].map(m => m[1]))];
const [a, b] = java.split('static double rim(');
const ear = {level: .62, bass: .7, mid: .45, treb: .3, beat: .8, beatAge: .13, beats: 7, band: [.9, .7, .5, .6, .4, .3, .2, .1], hist: [.62, .5, .7, .3, .2, .6, .1, .4, .3, .2, .1, 0], hour: 15.4, dawn: .6};
const pal = LA.colors('ff0000,ffe000,00ffa8,5a00ff'), out = [];
for (const k of kinds(a)) for (const T of [0.37, 5.21, 143.9]) for (const i of [0, 4, 7, 11]) out.push(['B', k, i, T, ...LA.base(k, pal, i, T, 2, ear).map(x => x.toFixed(4))].join(' '));
for (const k of kinds(b)) for (const T of [0.37, 5.21, 143.9]) for (const j of [0, 5, 13, 23]) out.push(['R', k, j, T, LA.rim(k, j, T, ear).toFixed(4)].join(' '));
fs.writeFileSync(path.join(root, 'test/led-golden.txt'), out.join('\n') + '\n');
console.log(out.length + ' giá trị mẫu');
