/**
 * Nơi các loa báo về, chạy trong Google Sheet của người phát hành app. Cách cài:
 * 1. Tạo một Google Sheet mới → Tiện ích mở rộng → Apps Script, xóa hết rồi dán file này vào.
 * 2. Đổi MAT_KHAU bên dưới thành mật khẩu của bạn (đừng đăng công khai). Bấm Lưu.
 * 3. Triển khai → Tùy chọn triển khai mới → Ứng dụng web. Thực thi bằng: Tôi. Ai có quyền truy cập: Bất kỳ ai. Bấm Triển khai, cho phép.
 * 4. Chép “URL ứng dụng web” (dạng https://script.google.com/macros/s/…/exec) để gắn vào Report.URL.
 * Cập nhật bản mới của file này: dán đè, giữ mật khẩu cũ, Lưu → Triển khai → Quản lý các tùy chọn triển khai → hình bút chì →
 *    Phiên bản: Phiên bản mới → Triển khai. Làm vậy thì đường dẫn không đổi.
 * Loa chỉ gửi mã máy, phiên bản, có key hay chưa và ngày hết Premium. Google không cho script này biết địa chỉ mạng của loa.
 * Tin nhắn giữa loa người dùng và loa chủ app nằm ở trang tính “Tin”. Mỗi loa tự tạo một mã hộp thư, lần đầu nhắn thì ghi dấu băm của mã đó
 * vào cột cuối, về sau phải đúng mã mới đọc được thư. Loa của chủ app chỉ được nhận khi có mật khẩu (bảng của chủ app tự làm).
 */
const MAT_KHAU = 'DOI-MAT-KHAU-NAY';
const TOI_DA = 5000;                                  // số loa tối đa, chặn người phá gửi mã giả
const COT = ['Mã máy', 'Tên', 'Lần đầu', 'Lần cuối', 'Phiên bản', 'Key', 'Hạn key (ngày, 0 = mãi)', 'Hết Premium', 'Khóa Premium', 'Hộp thư'];
const BAN = 3;                                         // bản của file này, bảng của chủ app dựa vào đây để biết có cần dán lại không

function bang() {
  const s = SpreadsheetApp.getActive();
  let t = s.getSheetByName('Loa');
  if (!t) { t = s.insertSheet('Loa'); t.appendRow(COT); t.setFrozenRows(1); }
  else if (t.getRange(1, COT.length, 1, 1).getValues()[0][0] !== COT[COT.length - 1]) t.getRange(1, 1, 1, COT.length).setValues([COT]);
  return t;
}
function tra(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }
function chu(x) { return String(x == null ? '' : x).slice(0, 60).replace(/^[=+\-@]/, "'$&"); }      // không cho chữ gửi lên thành công thức

// Loa tải danh sách này về rồi tự so mã của mình, không cần gửi mã lên. Chỉ có dấu băm, không có mã máy.
function dau(ma) { return bam('khoa|' + ma); }
function bam(x) {
  return Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, x, Utilities.Charset.UTF_8).slice(0, 8)
    .map(function (b) { return ('0' + (b & 255).toString(16)).slice(-2); }).join('');
}
function doGet() {
  const v = bang().getDataRange().getValues().slice(1);
  return tra({ ok: true, ban: BAN, khoa: v.filter(function (r) { return r[8] === 'x'; }).map(function (r) { return dau(r[0]); }) });
}

function doPost(e) {
  let o;
  try { o = JSON.parse(e.postData.contents.slice(0, 2000)); } catch (x) { return tra({ ok: false }); }
  if (o.w !== undefined) {                            // chủ app xem danh sách, hoặc ghi key vừa tạo
    if (MAT_KHAU === 'DOI-MAT-KHAU-NAY' || o.w !== MAT_KHAU) { Utilities.sleep(1000); return tra({ ok: false }); }
    if (o.add) ghi(o.add.c, function (r) { r[1] = o.add.n || r[1]; r[6] = Number(o.add.e) || 0; r[7] = r[6] > 0 ? new Date(Date.now() + r[6] * 864e5) : ''; }, true);
    if (o.name) ghi(o.name.c, function (r) { r[1] = o.name.n || ''; }, true);
    if (o.lock) ghi(o.lock.c, function (r) { r[8] = o.lock.on ? 'x' : ''; }, true);
    if (o.del) ghi(o.del.c, null, true);
    if (o.hop && MA.test(o.hop.c || '') && String(o.hop.t || '').length >= 20) PropertiesService.getScriptProperties().setProperties({ CHU: o.hop.c, HOP: 'h' + bam('hop|' + o.hop.t) });
    const v = bang().getDataRange().getValues().slice(1);
    return tra({ ok: true, ban: BAN, list: v.map(function (r) { return { c: r[0], n: r[1], f: +r[2] || 0, l: +r[3] || 0, v: String(r[4]), k: r[5], h: r[6] === '' ? -1 : Number(r[6]), e: +r[7] || 0, x: r[8] === 'x' }; }) });
  }
  if (o.m !== undefined) return tra(thu(o));           // tin nhắn
  ghi(o.c, function (r) {
    const now = new Date();
    if (!r[2]) r[2] = now;
    r[3] = now; r[4] = String(o.v || '').replace(/[^0-9.]/g, '').slice(0, 12); r[5] = /^(trial|on|off|owner)$/.test(o.k) ? o.k : '';
    if (o.e !== undefined) r[7] = Number(o.e) > 0 ? new Date(Number(o.e)) : '';
  }, false);
  return tra({ ok: true });
}

const MA = /^R1-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/;
function ghi(ma, sua, chuApp) {
  if (!MA.test(ma || '')) return;
  const khoa = LockService.getScriptLock();
  if (!khoa.tryLock(20000)) throw new Error('bận');
  try {
    const t = bang(), n = t.getLastRow(), ds = n > 1 ? t.getRange(2, 1, n - 1, 1).getValues().map(function (r) { return r[0]; }) : [];
    const i = ds.indexOf(ma);
    if (i < 0 && !chuApp && ds.length >= TOI_DA) return;
    if (!sua) { if (i >= 0) t.deleteRow(i + 2); return; }
    const r = i < 0 ? [ma, '', '', '', '', '', '', '', '', ''] : t.getRange(i + 2, 1, 1, COT.length).getValues()[0];
    sua(r);
    r[1] = chu(r[1]); r[4] = "'" + String(r[4]).replace(/^'/, '');      // ghi lại dạng chữ, "2.20" không bị đổi thành số 2,2
    t.getRange(i < 0 ? n + 1 : i + 2, 1, 1, COT.length).setValues([r]);
  } finally { khoa.releaseLock(); }
}

/* ---- tin nhắn: người dùng ↔ chủ app ----
 * Loa gửi {m:1, c: mã máy, t: mã hộp thư, a: số tin cuối đã có (−1 = lần đầu), x: nội dung, to: mã loa nhận hoặc '*' (chỉ chủ app)}.
 * Trả về {ok, tin:[{i, l, tu, den, x}], cuoi}; loa chủ app nhận thêm {ten:{mã: tên}, moi:[{c, f, v}]} = loa mới từ sau o.s. */
const MOI_NGAY = 20, DAI = 500, GIU = 1500;
function bangTin() {
  const s = SpreadsheetApp.getActive();
  let t = s.getSheetByName('Tin');
  if (!t) { t = s.insertSheet('Tin'); t.appendRow(['Số', 'Lúc', 'Từ', 'Đến', 'Nội dung']); t.setFrozenRows(1); }
  return t;
}
function thu(o) {
  if (!MA.test(o.c || '') || String(o.t || '').length < 20) return { ok: false, loi: 'ma' };
  const p = PropertiesService.getScriptProperties(), chuApp = p.getProperty('CHU') === o.c, h = 'h' + bam('hop|' + o.t);           // có chữ h đứng đầu để Google Sheet không tưởng là số
  if (chuApp) { if (p.getProperty('HOP') !== h) return { ok: false, loi: 'chu' }; }
  else {
    let dung = false;
    const co = bang().getDataRange().getValues().slice(1).filter(function (r) { return r[0] === o.c; })[0];
    if (co && co[9] === h) dung = true;
    else if (!co || !co[9]) ghi(o.c, function (r) { if (!r[9]) r[9] = h; dung = r[9] === h; }, false);
    if (!dung) return { ok: false, loi: 'hop' };
  }
  const x = String(o.x || '').replace(/[\u0000-\u001f]+/g, ' ').trim().slice(0, DAI);
  if (x) {
    const den = chuApp ? (o.to === '*' || MA.test(o.to || '') ? o.to : '') : 'chu';
    if (!den) return { ok: false, loi: 'den' };
    const khoa = LockService.getScriptLock();
    if (!khoa.tryLock(20000)) return { ok: false, loi: 'ban' };
    try {
      const t = bangTin(), v = t.getDataRange().getValues().slice(1), n = Date.now();
      if (!chuApp && v.filter(function (r) { return r[2] === o.c && n - +r[1] < 864e5; }).length >= MOI_NGAY) return { ok: false, loi: 'nhieu' };
      const i = Math.max(Number(p.getProperty('SO')) || 0, v.length ? Number(v[v.length - 1][0]) || 0 : 0) + 1;
      t.getRange(v.length + 2, 1, 1, 5).setValues([[i, new Date(n), chuApp ? 'chu' : o.c, den, "'" + x]]);
      p.setProperty('SO', String(i));
      if (v.length > GIU) t.deleteRows(2, 300);
    } finally { khoa.releaseLock(); }
  }
  const a = Number(o.a), v = bangTin().getDataRange().getValues().slice(1), tuan = Date.now() - 14 * 864e5;
  const tin = v.filter(function (r) { return (chuApp || r[2] === o.c || r[3] === o.c || r[3] === '*') && (a >= 0 ? r[0] > a : +r[1] > tuan && (chuApp || r[3] !== '*')); })
    .slice(-60).map(function (r) { return { i: Number(r[0]), l: +r[1], tu: r[2], den: r[3], x: String(r[4]) }; });
  const k = { ok: true, ban: BAN, tin: tin, cuoi: v.length ? Number(v[v.length - 1][0]) : 0 };
  if (chuApp) {
    k.ten = {}; k.moi = [];
    bang().getDataRange().getValues().slice(1).forEach(function (r) {
      if (r[0] === o.c) return;
      k.ten[r[0]] = String(r[1] || '');
      if (o.s > 0 && +r[2] > o.s) k.moi.push({ c: r[0], f: +r[2], v: String(r[4]) });
    });
    k.gio = Date.now();
  }
  return k;
}
