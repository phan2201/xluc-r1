/**
 * Nơi các loa báo về, chạy trong Google Sheet của người phát hành app. Cách cài:
 * 1. Tạo một Google Sheet mới → Tiện ích mở rộng → Apps Script, xóa hết rồi dán file này vào.
 * 2. Đổi MAT_KHAU bên dưới thành mật khẩu của bạn (đừng đăng công khai). Bấm Lưu.
 * 3. Triển khai → Tùy chọn triển khai mới → Ứng dụng web. Thực thi bằng: Tôi. Ai có quyền truy cập: Bất kỳ ai. Bấm Triển khai, cho phép.
 * 4. Chép “URL ứng dụng web” (dạng https://script.google.com/macros/s/…/exec) để gắn vào Report.URL.
 * Loa chỉ gửi mã máy, phiên bản và có key hay chưa. Google không cho script này biết địa chỉ mạng của loa.
 */
const MAT_KHAU = 'DOI-MAT-KHAU-NAY';
const TOI_DA = 5000;                                  // số loa tối đa, chặn người phá gửi mã giả
const COT = ['Mã máy', 'Tên', 'Lần đầu', 'Lần cuối', 'Phiên bản', 'Key', 'Hạn key (ngày, 0 = mãi)'];

function bang() {
  const s = SpreadsheetApp.getActive();
  let t = s.getSheetByName('Loa');
  if (!t) { t = s.insertSheet('Loa'); t.appendRow(COT); t.setFrozenRows(1); }
  return t;
}
function tra(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }
function chu(x) { return String(x == null ? '' : x).slice(0, 60).replace(/^[=+\-@]/, "'$&"); }      // không cho chữ gửi lên thành công thức

function doPost(e) {
  let o;
  try { o = JSON.parse(e.postData.contents.slice(0, 2000)); } catch (x) { return tra({ ok: false }); }
  if (o.w !== undefined) {                            // chủ app xem danh sách, hoặc ghi key vừa tạo
    if (MAT_KHAU === 'DOI-MAT-KHAU-NAY' || o.w !== MAT_KHAU) { Utilities.sleep(1000); return tra({ ok: false }); }
    if (o.add) ghi(o.add.c, function (r) { r[1] = o.add.n || r[1]; r[6] = Number(o.add.e) || 0; }, true);
    const v = bang().getDataRange().getValues().slice(1);
    return tra({ ok: true, list: v.map(function (r) { return { c: r[0], n: r[1], f: +r[2] || 0, l: +r[3] || 0, v: String(r[4]), k: r[5] }; }) });
  }
  ghi(o.c, function (r) {
    const now = new Date();
    if (!r[2]) r[2] = now;
    r[3] = now; r[4] = String(o.v || '').replace(/[^0-9.]/g, '').slice(0, 12); r[5] = /^(trial|on|off|owner)$/.test(o.k) ? o.k : '';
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
    const r = i < 0 ? [ma, '', '', '', '', '', ''] : t.getRange(i + 2, 1, 1, COT.length).getValues()[0];
    sua(r);
    r[1] = chu(r[1]); r[4] = "'" + String(r[4]).replace(/^'/, '');      // ghi lại dạng chữ, "2.20" không bị đổi thành số 2,2
    t.getRange(i < 0 ? n + 1 : i + 2, 1, 1, COT.length).setValues([r]);
  } finally { khoa.releaseLock(); }
}
