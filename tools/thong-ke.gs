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
 * Mở “URL ứng dụng web” kèm ?web=1 ở cuối là trang quản lý các loa (tools/quan-ly.html), vào bằng mật khẩu ở dưới.
 * Tên hàm có dấu _ ở cuối là để trang web không gọi thẳng được: chỉ doGet, doPost và goi() là cửa vào, đều tự kiểm tra mật khẩu.
 */
const MAT_KHAU = 'DOI-MAT-KHAU-NAY';
const MAT_KHAU_2 = '';                                 // mật khẩu cho người quản lý cùng, khác mật khẩu trên, từ 6 chữ. Trống = không dùng. Người này làm được mọi việc nhưng không thấy loa chủ app và các loa bạn ẩn
const TOI_DA = 5000;                                  // số loa tối đa, chặn người phá gửi mã giả
const COT = ['Mã máy', 'Tên', 'Lần đầu', 'Lần cuối', 'Phiên bản', 'Key', 'Hạn key (ngày, 0 = mãi)', 'Hết Premium', 'Khóa Premium', 'Hộp thư', 'Ghi chú', 'Key đã cấp', 'Ẩn với người quản lý cùng'];
const BAN = 6;                                         // bản của file này, bảng của chủ app dựa vào đây để biết có cần dán lại không

function bang_() {
  const s = SpreadsheetApp.getActive();
  let t = s.getSheetByName('Loa');
  if (!t) { t = s.insertSheet('Loa'); t.appendRow(COT); t.setFrozenRows(1); }
  else if (t.getRange(1, COT.length, 1, 1).getValues()[0][0] !== COT[COT.length - 1]) t.getRange(1, 1, 1, COT.length).setValues([COT]);
  return t;
}
function tra_(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }
function chu_(x) { return String(x == null ? '' : x).slice(0, 60).replace(/^[=+\-@]/, "'$&"); }      // không cho chữ gửi lên thành công thức

// Loa tải danh sách này về rồi tự so mã của mình, không cần gửi mã lên. Chỉ có dấu băm, không có mã máy.
function dau_(ma) { return bam_('khoa|' + ma); }
function bam_(x) {
  return Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, x, Utilities.Charset.UTF_8).slice(0, 8)
    .map(function (b) { return ('0' + (b & 255).toString(16)).slice(-2); }).join('');
}
function doGet(e) {
  if (e && e.parameter && e.parameter.web) return HtmlService.createHtmlOutput(TRANG || 'Thiếu trang quản lý, hãy chép lại mã mới.').setTitle('Quản lý loa XLUC R1').addMetaTag('viewport', 'width=device-width, initial-scale=1');
  const v = bang_().getDataRange().getValues().slice(1);
  return tra_({ ok: true, ban: BAN, khoa: v.filter(function (r) { return r[8] === 'x'; }).map(function (r) { return dau_(r[0]); }) });
}

function doPost(e) {
  let o;
  try { o = JSON.parse(e.postData.contents.slice(0, 60000)); } catch (x) { return tra_({ ok: false }); }
  if (o.w !== undefined) return tra_(chuApp_(o));      // chủ app
  if (o.m !== undefined) return tra_(thu_(o));         // tin nhắn
  let moi = false, dau = false;
  ghi_(o.c, function (r) {
    const now = new Date();
    dau = !r[2]; moi = dau || !r[3] || ngay_(new Date(r[3])) !== ngay_(now);
    if (dau) r[2] = now;
    r[3] = now; r[4] = String(o.v || '').replace(/[^0-9.]/g, '').slice(0, 12); r[5] = /^(trial|on|off|owner)$/.test(o.k) ? o.k : '';
    if (r[5] === 'owner' && !r[12]) r[12] = 'x';          // loa chủ app: mặc định chỉ chủ chính thấy, kể cả sau này bị khóa
    if (o.e !== undefined) r[7] = Number(o.e) > 0 ? new Date(Number(o.e)) : '';
  }, false, function () { if (moi) dem_(dau); });
  return tra_({ ok: true });
}

/** Trang quản lý gọi vào đây (google.script.run). */
function goi(t) {
  let o;
  try { o = JSON.parse(String(t).slice(0, 60000)); } catch (x) { return '{"ok":false}'; }
  return JSON.stringify(chuApp_({ w: '', web: 1, ...o }));
}

/** Việc của chủ app; sai mật khẩu 30 lần trong 10 phút thì khóa cửa 10 phút, kể cả nhập đúng. */
function chuApp_(o) {
  const kho = CacheService.getScriptCache(), sai = Number(kho.get('sai')) || 0;
  if (sai >= 30) return { ok: false, loi: 'cho' };
  const phu = MAT_KHAU !== 'DOI-MAT-KHAU-NAY' && MAT_KHAU_2.length >= 6 && MAT_KHAU_2 !== MAT_KHAU && o.w === MAT_KHAU_2;
  if (!phu && (MAT_KHAU === 'DOI-MAT-KHAU-NAY' || o.w !== MAT_KHAU)) { kho.put('sai', String(sai + 1), 600); Utilities.sleep(1000); return { ok: false, loi: MAT_KHAU === 'DOI-MAT-KHAU-NAY' ? 'chuadat' : 'sai' }; }
  const nhieu = function (x) { return (Array.isArray(x.c) ? x.c : [x.c]).slice(0, 500); };
  const an = {};                                       // người quản lý cùng: các loa không được thấy, không được đụng tới
  if (phu) {
    const cu = PropertiesService.getScriptProperties().getProperty('CHU');
    if (cu) an[cu] = 1;
    bang_().getDataRange().getValues().slice(1).forEach(function (r) { if (anLoa_(r)) an[r[0]] = 1; else if (r[12] === '-') delete an[r[0]]; });
    delete o.hop; delete o.thoi; delete o.an;          // việc riêng của chủ chính
    ['add', 'name', 'doc'].forEach(function (k) { if (o[k] && an[o[k].c]) delete o[k]; });
    ['lock', 'del', 'tin'].forEach(function (k) { if (o[k]) o[k].c = nhieu(o[k]).filter(function (c) { return !an[c]; }); });
  }
  if (o.an) nhieu(o.an).forEach(function (c) { ghi_(c, function (r) { r[12] = o.an.on ? 'x' : '-'; }, true); });
  if (o.add) ghi_(o.add.c, function (r) { r[1] = o.add.n || r[1]; r[6] = Number(o.add.e) || 0; r[7] = r[6] > 0 ? new Date(Date.now() + r[6] * 864e5) : ''; if (/^[0-9A-Z-]{90,160}$/.test(o.add.k || '')) r[11] = o.add.k; }, true);
  if (o.name) ghi_(o.name.c, function (r) { r[1] = o.name.n || ''; if (o.name.g !== undefined) r[10] = o.name.g || ''; }, true);
  if (o.lock) nhieu(o.lock).forEach(function (c) { ghi_(c, function (r) { r[8] = o.lock.on ? 'x' : ''; }, true); });
  if (o.del) nhieu(o.del).forEach(function (c) { ghi_(c, null, true); PropertiesService.getScriptProperties().deleteProperty('D|' + c); });
  if (o.hop && MA.test(o.hop.c || '') && String(o.hop.t || '').length >= 20) PropertiesService.getScriptProperties().setProperties({ CHU: o.hop.c, HOP: 'h' + bam_('hop|' + o.hop.t) });
  if (o.thoi) { PropertiesService.getScriptProperties().deleteProperty('CHU'); PropertiesService.getScriptProperties().deleteProperty('HOP'); }      // loa chủ thôi nhận thư của mọi loa
  let loi = '';
  if (o.tin) nhieu(o.tin).forEach(function (c) { loi = (c === '*' || MA.test(c || '') ? gui_('chu', c, sach_(o.tin.x)) : 'den') || loi; });
  if (o.doc && MA.test(o.doc.c || '')) PropertiesService.getScriptProperties().setProperty('D|' + o.doc.c, String(Number(o.doc.i) || 0));      // đã đọc tới tin số mấy của loa đó
  const v = bang_().getDataRange().getValues().slice(1).filter(function (r) { return !an[r[0]]; });
  const k = { ok: true, ban: BAN, phu: phu, hai: !phu && MAT_KHAU_2.length >= 6 && MAT_KHAU_2 !== MAT_KHAU, list: v.map(function (r) { return { c: r[0], n: r[1], f: +r[2] || 0, l: +r[3] || 0, v: String(r[4]), k: r[5], h: r[6] === '' ? -1 : Number(r[6]), e: +r[7] || 0, x: r[8] === 'x', g: String(r[10] || ''), q: String(r[11] || ''), t: !!r[9], a: !phu && anLoa_(r) }; }) };
  if (loi) k.loi = loi;
  if (o.web) {
    k.tin = bangTin_().getDataRange().getValues().slice(1).filter(function (r) { return !an[r[2]] && !an[r[3]]; }).slice(-400).map(tin_);
    const p = PropertiesService.getScriptProperties().getProperties();
    k.doc = {}; k.chu = phu ? '' : p.CHU || '';
    Object.keys(p).forEach(function (x) { if (x.slice(0, 2) === 'D|' && !an[x.slice(2)]) k.doc[x.slice(2)] = Number(p[x]); });
    k.ngay = phu ? [] : bangNgay_().getDataRange().getValues().slice(1).slice(-60).map(function (r) { return [r[0] instanceof Date ? ngay_(r[0]) : String(r[0]), Number(r[1]), Number(r[2])]; });
  }
  return k;
}

/** Loa này có ẩn với người quản lý cùng không. */
function anLoa_(r) { return r[12] === 'x' || r[5] === 'owner' && r[12] !== '-'; }

/* ---- mỗi ngày bao nhiêu loa báo về, bao nhiêu loa mới ---- */
function ngay_(d) { return Utilities.formatDate(d, 'Asia/Ho_Chi_Minh', 'yyyy-MM-dd'); }
function bangNgay_() {
  const s = SpreadsheetApp.getActive();
  let t = s.getSheetByName('Ngày');
  if (!t) { t = s.insertSheet('Ngày'); t.appendRow(['Ngày', 'Loa hoạt động', 'Loa mới']); t.setFrozenRows(1); }
  return t;
}
function dem_(dau) {
  const t = bangNgay_(), n = t.getLastRow(), h = ngay_(new Date());
  const r = n > 1 ? t.getRange(n, 1, 1, 3).getValues()[0] : ['', 0, 0], cu = (r[0] instanceof Date ? ngay_(r[0]) : String(r[0])) === h;
  t.getRange(cu ? n : n + 1, 1, 1, 3).setValues([["'" + h, (cu ? Number(r[1]) : 0) + 1, (cu ? Number(r[2]) : 0) + (dau ? 1 : 0)]]);
}

const MA = /^R1-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/;
function ghi_(ma, sua, chuApp, sau) {
  if (!MA.test(ma || '')) return;
  const khoa = LockService.getScriptLock();
  if (!khoa.tryLock(20000)) throw new Error('bận');
  try {
    const t = bang_(), n = t.getLastRow(), ds = n > 1 ? t.getRange(2, 1, n - 1, 1).getValues().map(function (r) { return r[0]; }) : [];
    const i = ds.indexOf(ma);
    if (i < 0 && !chuApp && ds.length >= TOI_DA) return;
    if (!sua) { if (i >= 0) t.deleteRow(i + 2); return; }
    const r = i < 0 ? COT.map(function (x, i) { return i ? '' : ma; }) : t.getRange(i + 2, 1, 1, COT.length).getValues()[0];
    sua(r);
    r[1] = chu_(r[1]); r[10] = String(r[10] || '').slice(0, 300).replace(/^[=+\-@]/, "'$&"); r[11] = r[11] ? "'" + String(r[11]).replace(/^'/, '') : ''; r[4] = "'" + String(r[4]).replace(/^'/, '');      // ghi lại dạng chữ, "2.20" không bị đổi thành số 2,2
    t.getRange(i < 0 ? n + 1 : i + 2, 1, 1, COT.length).setValues([r]);
    if (sau) sau();
  } finally { khoa.releaseLock(); }
}

/* ---- tin nhắn: người dùng ↔ chủ app ----
 * Loa gửi {m:1, c: mã máy, t: mã hộp thư, a: số tin cuối đã có (−1 = lần đầu), x: nội dung, to: mã loa nhận hoặc '*' (chỉ chủ app)}.
 * Trả về {ok, tin:[{i, l, tu, den, x}], cuoi}; loa chủ app nhận thêm {ten:{mã: tên}, moi:[{c, f, v}]} = loa mới từ sau o.s. */
const MOI_NGAY = 20, DAI = 500, GIU = 1500;
function bangTin_() {
  const s = SpreadsheetApp.getActive();
  let t = s.getSheetByName('Tin');
  if (!t) { t = s.insertSheet('Tin'); t.appendRow(['Số', 'Lúc', 'Từ', 'Đến', 'Nội dung']); t.setFrozenRows(1); }
  return t;
}
function sach_(x) { return String(x || '').replace(/[\u0000-\u001f]+/g, ' ').trim().slice(0, DAI); }
function tin_(r) { return { i: Number(r[0]), l: +r[1], tu: r[2], den: r[3], x: String(r[4]) }; }
/** Ghi một tin; trả về mã lỗi, '' = xong. */
function gui_(tu, den, x) {
  if (!x) return 'trong';
  const khoa = LockService.getScriptLock(), p = PropertiesService.getScriptProperties();
  if (!khoa.tryLock(20000)) return 'ban';
  try {
    const t = bangTin_(), v = t.getDataRange().getValues().slice(1), n = Date.now();
    if (tu !== 'chu' && v.filter(function (r) { return r[2] === tu && n - +r[1] < 864e5; }).length >= MOI_NGAY) return 'nhieu';
    const i = Math.max(Number(p.getProperty('SO')) || 0, v.length ? Number(v[v.length - 1][0]) || 0 : 0) + 1;
    t.getRange(v.length + 2, 1, 1, 5).setValues([[i, new Date(n), tu, den, "'" + x]]);
    p.setProperty('SO', String(i));
    if (v.length > GIU) t.deleteRows(2, 300);
  } finally { khoa.releaseLock(); }
  return '';
}
function thu_(o) {
  if (!MA.test(o.c || '') || String(o.t || '').length < 20) return { ok: false, loi: 'ma' };
  const p = PropertiesService.getScriptProperties(), chuApp = p.getProperty('CHU') === o.c, h = 'h' + bam_('hop|' + o.t);           // có chữ h đứng đầu để Google Sheet không tưởng là số
  if (chuApp) { if (p.getProperty('HOP') !== h) return { ok: false, loi: 'chu' }; }
  else {
    let dung = false;
    const co = bang_().getDataRange().getValues().slice(1).filter(function (r) { return r[0] === o.c; })[0];
    if (co && co[9] === h) dung = true;
    else if (!co || !co[9]) ghi_(o.c, function (r) { if (!r[9]) r[9] = h; dung = r[9] === h; }, false);
    if (!dung) return { ok: false, loi: 'hop' };
  }
  const x = sach_(o.x);
  if (x) {
    const den = chuApp ? (o.to === '*' || MA.test(o.to || '') ? o.to : '') : 'chu', loi = den ? gui_(chuApp ? 'chu' : o.c, den, x) : 'den';
    if (loi) return { ok: false, loi: loi };
  }
  const a = Number(o.a), v = bangTin_().getDataRange().getValues().slice(1), tuan = Date.now() - 14 * 864e5;
  const tin = v.filter(function (r) { return (chuApp || r[2] === o.c || r[3] === o.c || r[3] === '*') && (a >= 0 ? r[0] > a : +r[1] > tuan && (chuApp || r[3] !== '*')); })
    .slice(-60).map(tin_);
  const k = { ok: true, ban: BAN, tin: tin, cuoi: v.length ? Number(v[v.length - 1][0]) : 0 };
  if (chuApp) {
    k.ten = {}; k.moi = [];
    bang_().getDataRange().getValues().slice(1).forEach(function (r) {
      if (r[0] === o.c) return;
      k.ten[r[0]] = String(r[1] || '');
      if (o.s > 0 && +r[2] > o.s) k.moi.push({ c: r[0], f: +r[2], v: String(r[4]) });
    });
    k.gio = Date.now();
  }
  return k;
}

/* ---- trang quản lý: tools/gen_ui.py chèn tools/quan-ly.html vào đây ---- */
const TRANG = '';
