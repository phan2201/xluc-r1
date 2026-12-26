/**
 * Nơi các loa báo về, chạy trong Google Sheet của người phát hành app. Cách cài:
 * 1. Tạo một Google Sheet mới → Tiện ích mở rộng → Apps Script, xóa hết rồi dán file này vào.
 * 2. Đổi MAT_KHAU bên dưới thành mật khẩu của bạn (đừng đăng công khai). Bấm Lưu.
 * 3. Triển khai → Tùy chọn triển khai mới → Ứng dụng web. Thực thi bằng: Tôi. Ai có quyền truy cập: Bất kỳ ai. Bấm Triển khai, cho phép.
 * 4. Chép “URL ứng dụng web” (dạng https://script.google.com/macros/s/…/exec) để gắn vào Report.URL.
 * Cập nhật bản mới của file này: dán đè, giữ mật khẩu cũ, Lưu → Triển khai → Quản lý các tùy chọn triển khai → hình bút chì →
 *    Phiên bản: Phiên bản mới → Triển khai. Làm vậy thì đường dẫn không đổi.
 * Loa chỉ gửi mã máy, phiên bản, có key hay chưa và ngày hết Premium. Google không cho script này biết địa chỉ mạng của loa.
 */
const MAT_KHAU = 'DOI-MAT-KHAU-NAY';
const TOI_DA = 5000;                                  // số loa tối đa, chặn người phá gửi mã giả
const COT = ['Mã máy', 'Tên', 'Lần đầu', 'Lần cuối', 'Phiên bản', 'Key', 'Hạn key (ngày, 0 = mãi)', 'Hết Premium', 'Khóa Premium'];
const BAN = 2;                                         // bản của file này, bảng của chủ app dựa vào đây để biết có cần dán lại không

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
function dau(ma) {
  return Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, 'khoa|' + ma, Utilities.Charset.UTF_8).slice(0, 8)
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
    const v = bang().getDataRange().getValues().slice(1);
    return tra({ ok: true, ban: BAN, list: v.map(function (r) { return { c: r[0], n: r[1], f: +r[2] || 0, l: +r[3] || 0, v: String(r[4]), k: r[5], h: r[6] === '' ? -1 : Number(r[6]), e: +r[7] || 0, x: r[8] === 'x' }; }) });
  }
  ghi(o.c, function (r) {
    const now = new Date();
    if (!r[2]) r[2] = now;
    r[3] = now; r[4] = String(o.v || '').replace(/[^0-9.]/g, '').slice(0, 12); r[5] = /^(trial|on|off|owner)$/.test(o.k) ? o.k : '';
    if (o.e !== undefined) r[7] = Number(o.e) > 0 ? new Date(Number(o.e)) : '';
  }, false);
  return tra({ ok: true });
}

function ghi(ma, sua, chuApp) {
  if (!/^R1-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/.test(ma || '')) return;
  const khoa = LockService.getScriptLock();
  if (!khoa.tryLock(20000)) throw new Error('bận');
  try {
    const t = bang(), n = t.getLastRow(), ds = n > 1 ? t.getRange(2, 1, n - 1, 1).getValues().map(function (r) { return r[0]; }) : [];
    const i = ds.indexOf(ma);
    if (i < 0 && !chuApp && ds.length >= TOI_DA) return;
    if (!sua) { if (i >= 0) t.deleteRow(i + 2); return; }
    const r = i < 0 ? [ma, '', '', '', '', '', '', '', ''] : t.getRange(i + 2, 1, 1, COT.length).getValues()[0];
    sua(r);
    r[1] = chu(r[1]); r[4] = "'" + String(r[4]).replace(/^'/, '');      // ghi lại dạng chữ, "2.20" không bị đổi thành số 2,2
    t.getRange(i < 0 ? n + 1 : i + 2, 1, 1, COT.length).setValues([r]);
  } finally { khoa.releaseLock(); }
}
