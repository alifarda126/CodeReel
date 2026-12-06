/* HypeFrame: pengganti user-runtime.js Kinetic Tech (MIT, MotionGit contributors).
   Tanpa merek MotionGit, tanpa urutan frame JPG: presenter digambar dari video/foto pengguna ke kanvas,
   dan waktu keluaran dipetakan ke jendela waktu mesin (dengan jeda baca) seperti adapter aslinya. */
const USER_INPUT = window.KINETIC_INPUT;
const TEXT_GLOBAL = (s) => String(s ?? '').replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;');
const RAW_TEXT = (id) => String(USER_INPUT.content[id] ?? '');
const TEXT = (id) => TEXT_GLOBAL(RAW_TEXT(id));
window.USER_OUTPUT_TIME = 0;
window.userPresenter = () => USER_INPUT.blank;
window.userFace = () => USER_INPUT.presenter.face || { cx: 0.5, cy: 0.4, h: 0.3 };
window.mediaPoster = () => USER_INPUT.blank;
window.resolveMedia = (src) => (src === 'assets/grain.png' || src === USER_INPUT.blank ? src : USER_INPUT.blank);

/** Waktu keluaran → waktu mesin (jeda baca diperpanjang di titik holdAt, seperti adapter.py). */
window.hfSumber = (t) => {
  const p = USER_INPUT.plan.find((p) => t >= p.outputStart && t < p.outputEnd) || USER_INPUT.plan.at(-1);
  const u = t - p.outputStart, extra = p.outputEnd - p.outputStart - (p.sourceEnd - p.sourceStart);
  const hold = p.holdAt === undefined ? Infinity : p.holdAt - p.sourceStart;
  return { p, s: p.sourceStart + (u < hold ? u : u < hold + extra ? hold : u - extra) };
};
/** Waktu mesin → waktu keluaran, untuk efek suara. */
window.hfKeluaran = (s, unit) => {
  for (const p of USER_INPUT.plan) {
    if (!p.activeUnits.includes(unit) || s < p.sourceStart - 1e-6 || s >= p.sourceEnd - 1e-7) continue;
    const extra = p.outputEnd - p.outputStart - (p.sourceEnd - p.sourceStart);
    return p.outputStart + s - p.sourceStart + (p.holdAt !== undefined && s >= p.holdAt ? extra : 0);
  }
  return null;
};

window.kineticInitialize = async () => {
  await READY;
  const native = window.renderAt;
  // judul bab di kiri atas dan jam di kanan atas (tanpa logo merek)
  const top = document.createElement('div'), clock = document.createElement('div');
  top.style.cssText = 'position:absolute;left:72px;top:40px;height:40px;display:flex;align-items:center;font:500 24px "Geist Mono",monospace;letter-spacing:3px;color:#a5b2c0;white-space:nowrap';
  clock.style.cssText = 'position:absolute;right:72px;top:40px;height:40px;display:flex;align-items:center;font:500 24px "Geist Mono",monospace;letter-spacing:3px;color:#a5b2c0';
  $('ov').append(top, clock);
  // presenter: kanvas di dalam jendela bicara, mengikuti ukuran dan posisi gambar asli
  const sumber = document.getElementById('hf-presenter');
  let kanvas = null;
  if (sumber && USER_INPUT.presenter.mode !== 'none') {
    kanvas = document.createElement('canvas');
    kanvas.width = 720; kanvas.height = 1280;
    TK._img.after(kanvas);
  }
  if (USER_INPUT.presenter.mode === 'none') {
    const asli = window.TK_EXTRA;
    window.TK_EXTRA = (t) => ({ ...asli?.(t), o: 0 });
  }
  const tunggu = (v, ev) => new Promise((ok) => { const f = () => { v.removeEventListener(ev, f); ok(); }; v.addEventListener(ev, f); setTimeout(f, 3000); });
  window.renderAt = async (t) => {
    t = Math.min(Math.max(0, t), USER_INPUT.duration - 1e-4);
    const { p, s } = window.hfSumber(t);
    window.USER_OUTPUT_TIME = t;
    native(s);
    $('fade').style.opacity = clamp((t - (USER_INPUT.duration - 0.5)) / 0.45);
    HUD.tl.style.opacity = HUD.tr.style.opacity = 0;
    top.textContent = p.title;
    clock.textContent = tcode(t);
    if (kanvas) {
      kanvas.style.cssText = TK._img.style.cssText;
      const c = kanvas.getContext('2d');
      if (sumber.tagName === 'VIDEO') {
        const mau = Math.min(t + (USER_INPUT.presenter.offset || 0), Math.max(0, (sumber.duration || 0) - 0.05));
        if (Math.abs(sumber.currentTime - mau) > 0.004) { sumber.currentTime = mau; await tunggu(sumber, 'seeked'); }
      } else if (!sumber.complete) await tunggu(sumber, 'load');
      const w = sumber.videoWidth || sumber.naturalWidth, h = sumber.videoHeight || sumber.naturalHeight;
      if (w && h) {
        // potong tengah ke 9:16 (720x1280), sama seperti persiapan ffmpeg adapter aslinya
        const k = Math.max(720 / w, 1280 / h), dw = w * k, dh = h * k;
        c.clearRect(0, 0, 720, 1280);
        c.drawImage(sumber, (720 - dw) / 2, (1280 - dh) / 2, dw, dh);
      }
    }
  };
  window.USER_READY = true;
};
