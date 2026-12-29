// Mở mọi thẻ, mọi trang cài đặt, mọi bảng nhập của giao diện với loa giả; có lỗi JavaScript là báo hỏng.
// Dùng: node tools/ui_check.js   (cần Playwright; có acorn thì soát thêm tên biến / hàm khai báo trùng)
const { spawn } = require('child_process'), fs = require('fs'), path = require('path');
const root = path.dirname(__dirname), port = 8791;
let bad = 0; const fail = m => { bad++; console.log('SAI  ' + m) };
try {
  let acorn; try { acorn = require('acorn') } catch (e) { acorn = require('/opt/node-tools/node_modules/acorn') }
  const js = [...fs.readFileSync(root + '/web/index.html', 'utf8').matchAll(/<script>([\s\S]*?)<\/script>/g)].map(m => m[1]).join('\n;');
  const seen = {};
  for (const n of acorn.parse(js, { ecmaVersion: 2020 }).body) {
    const names = n.type === 'FunctionDeclaration' ? [n.id.name] : n.type === 'VariableDeclaration' ? n.declarations.filter(d => d.init).map(d => d.id.name) : [];
    for (const x of names) { if (seen[x]) fail('khai báo trùng tên: ' + x); seen[x] = 1 }
  }
  console.log(Object.keys(seen).length + ' tên cấp ngoài cùng');
} catch (e) { if (e.code === 'MODULE_NOT_FOUND') console.log('(không có acorn, bỏ qua soát tên)'); else fail(e.message) }
(async () => {
  const srv = spawn('python3', [root + '/tools/ui_mock.py', 'none', String(port)], { stdio: 'ignore' });
  try {
    await new Promise(r => setTimeout(r, 1200));
    const b = await require('playwright').chromium.launch(), p = await b.newPage({ viewport: { width: 390, height: 844 } });
    let at = 'mở trang'; p.on('pageerror', e => fail(at + ': ' + e.message));
    await p.goto('http://127.0.0.1:' + port + '/'); await p.waitForTimeout(900); await p.evaluate(() => introEnd());
    const run = async (name, f, arg) => { at = name; try { await p.evaluate(f, arg) } catch (e) { fail(name + ': ' + e.message.split('\n')[0]) } await p.waitForTimeout(250) };
    for (const t of ['home', 'music', 'sleep', 'cal', 'set']) await run('thẻ ' + t, t => go(t), t);
    const pages = await p.evaluate(() => [].map.call(document.querySelectorAll('.pg'), e => e.id));
    for (const g of pages) await run('trang ' + g, g => go('set', g), g);
    const kieu = await p.evaluate(() => STYS.map(x => x[0]));
    for (const k of kieu.concat('')) {
      await run('kiểu ' + (k || 'kính lỏng'), k => { CFG.uiStyle = k; styApply(); go('home'); S.busy = true; S.state = 'đang nghe'; drawState(); S.state = 'đang nói'; drawState(); S.busy = false; S.state = 'sẵn sàng'; drawState(); go('set', 'p-look'); go('music'); go('home') }, k);
      const r = await p.evaluate(k => [document.documentElement.getAttribute('data-style') || '', document.querySelectorAll('#face button').length, document.documentElement.scrollWidth, [...document.querySelectorAll('#face [data-f]')].filter(e => e.textContent === 'undefined').length], k);
      if (r[0] !== k || (k && r[1] < 5) || r[2] > 390 || r[3]) fail('kiểu ' + k + ' hiện sai: ' + r);
    }
    console.log(kieu.length + ' kiểu giao diện');
    for (const [n, f] of [['thời tiết', () => { go('home'); wxSheet() }], ['chọn tỉnh', () => { wxPick() }], ['tìm tỉnh', () => { $('wxQ').value = 'binh'; wxFind() }], ['lưu tỉnh', () => document.querySelector('#wxL button').click()],
      ['tin nhắn', () => go('set', 'p-tin')], ['gửi tin', () => { $('tnX').value = 'thử'; tnSend() }], ['báo ngay', () => go('set', 'p-key')], ['đã xem bản mới', () => { go('home'); $('updB').click() }]]) await run(n, f);
    const tx = await p.evaluate(() => [CFG.weatherCity, $('wxN').textContent, TN.list.length, $('updBar').classList.contains('hidden')]); await p.waitForTimeout(300);
    if (tx[0] !== 'Bình Dương' || !/·/.test(tx[1]) || tx[2] < 4 || !tx[3]) fail('thời tiết / tin nhắn / bản mới hiện sai: ' + tx);
    await run('lịch', () => go('cal')); await p.waitForTimeout(500);
    const cal = await p.evaluate(() => [document.querySelectorAll('#calG .cd').length, document.getElementById('dayT').textContent.length]);
    if (cal[0] < 28 || !cal[1]) fail('lịch không hiện ngày nào: ' + cal);
    for (const [n, f] of [['tháng sau', () => calGo(1)], ['tháng trước', () => calGo(-1)], ['hôm nay', () => calGo(0)], ['ghi chú mới', () => ntEdit(0)], ['đóng', () => shClose()], ['báo thức mới', () => alEdit(0)], ['đóng', () => shClose()], ['nhắc việc mới', () => rmEdit(0)], ['đóng', () => shClose()],
      ['thiết bị', () => go('set', 'p-nha')], ['tải thiết bị', () => dvLoad()], ['mở đèn', () => dvOpen(DVD.list[0].key)], ['đổi màu', () => dvSet(dvOpen.k, { rgb: '#ff0000' })], ['mở công tắc', () => dvOpen(DVD.list[9].key)], ['mở đồ Tuya', () => dvOpen(DVD.list[5].key)], ['tắt hết đèn', () => dvAll(false)], ['mã TV', () => ytCode()], ['bảng key', () => keySheet('Phần này cần key.')], ['đóng', () => shClose()]]) await run(n, f);
    for (const th of await p.evaluate(() => Object.keys(THM))) await run('hình nền ' + th, th => { thmSel = th; thmApply() }, th);
    console.log('đã mở 5 thẻ, ' + pages.length + ' trang cài đặt, lịch ' + cal[0] + ' ngày');
    await b.close();
  } finally { srv.kill() }
  console.log(bad ? bad + ' lỗi giao diện' : 'Giao diện: không có lỗi'); process.exit(bad ? 1 : 0);
})();
