// Nối mã gốc của ViVút với chương trình trên loa (doc.c). esbuild gom các file của ViVút vào đây.
import { Core, Speech } from 'vivut/core.js';
import { loadEngine } from 'vivut/engine.js';
import { openVoices } from 'vivut/file.js';
import { loadText } from 'vivut/text/text.js';

const { MAY } = globalThis;
const may = { kind: 'loa', short: MAY.short, async make(size) { may.them = size; return { F: new Float32Array(MAY.room(size + 256)), kernels: MAY.nhan }; } };

(async () => {
  const engine = await loadEngine(new Uint8Array(MAY.model), may);
  // Hai việc làm mỗi khung (80 lần một giây tiếng) chuyển sang C: xung của giọng, và đặc trưng cho phần tạo tiếng.
  const { nhan } = MAY, V = engine.vocoder.constructor.prototype, E = engine.constructor.prototype, describe = E.describe;
  engine.F.set(engine.mean, may.them);
  V.pulses = function (row, r) {
    const a = this.rows[row - 1], b = this.rows[row], c = this.rows[row + 1];
    this.angle = nhan.pulses(this.frame, this.window, this.angle, r, a.pitch, b.pitch, c.pitch, a.voiced, b.voiced, c.voiced);
  };
  E.describe = function (at) {
    if (this.shade) return describe.call(this, at);
    const row = this.vocoder.next();
    row.pitch = nhan.describe(at, may.them, row.features, this.curves, this.bands, this.up);
    row.voiced = row.features[1];
  };
  const core = new Core(engine, openVoices(new Uint8Array(MAY.voices)), await loadText(new Uint8Array(MAY.text)), () => { throw new Error('không có'); });
  const noi = (voice, speed, text, out) => {
    const s = new Speech(core, { voice, speed, pitch: 0, volume: 1 }, text);
    let n = 0;
    try { for (const x of s.live.finish(s.text)) { out(x); n += x.length; } } finally { s.stop(); }
    return n;
  };
  for (const t of ['Xin chào các bạn!', 'Hẹn 8h30 ngày 15/3, giá 1.500.000đ.']) noi('kim-thanh', 1, t, () => {});   // câu đầu bao giờ cũng chậm: làm trước
  globalThis.doc = (line) => {
    const [voice, speed, ...text] = line.split('\t');
    return noi(core.manners.has(voice) ? voice : 'kim-thanh', +speed || 1, text.join(' '), MAY.ghi);
  };
})().catch((e) => { globalThis.loi = e; });
