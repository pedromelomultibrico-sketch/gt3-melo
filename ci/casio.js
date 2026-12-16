const fs = require("fs");
const { createCanvas, ImageData } = require("@napi-rs/canvas");
global.window = global; global.ImageData = ImageData;
global.document = { createElement: () => createCanvas(1, 1) };
global.JSZip = require("jszip");
eval(fs.readFileSync(process.argv[2], "utf8"));
const L = 466;
const LCD = "#cfe3d4", FANT = "rgba(207,227,212,0.07)", OURO = "#d4af37", CINZA = "#7d8a80";

// ---------- algarismos de 7 segmentos ----------
const SEG = { 0: "abcdef", 1: "bc", 2: "abged", 3: "abgcd", 4: "fgbc", 5: "afgcd", 6: "afgedc", 7: "abc", 8: "abcdefg", 9: "abcfgd" };
function segmentos(g, x, y, w, h, t, ligados, cor) {
  const m = t / 2, hh = h / 2;
  const H = (cx, cy) => { g.beginPath(); g.moveTo(cx + m, cy); g.lineTo(cx + m + t / 2, cy - m); g.lineTo(cx + w - m - t / 2, cy - m); g.lineTo(cx + w - m, cy); g.lineTo(cx + w - m - t / 2, cy + m); g.lineTo(cx + m + t / 2, cy + m); g.closePath(); g.fill(); };
  const V = (cx, cy) => { g.beginPath(); g.moveTo(cx, cy + m); g.lineTo(cx + m, cy + m + t / 2); g.lineTo(cx + m, cy + hh - m - t / 2); g.lineTo(cx, cy + hh - m); g.lineTo(cx - m, cy + hh - m - t / 2); g.lineTo(cx - m, cy + m + t / 2); g.closePath(); g.fill(); };
  const sk = 0.12; // inclinação tipo LCD
  g.save(); g.transform(1, 0, -sk, 1, sk * (y + h), 0); g.fillStyle = cor;
  const S = { a: () => H(x, y + m), g: () => H(x, y + hh), d: () => H(x, y + h - m), f: () => V(x + m, y), b: () => V(x + w - m, y), e: () => V(x + m, y + hh), c: () => V(x + w - m, y + hh) };
  for (const s of ligados) S[s]();
  g.restore();
}
function telasDigitos(w, h, t, cor) {
  const r = [];
  for (let d = 0; d < 10; d++) { const c = createCanvas(w + 8, h + 4), g = c.getContext("2d"); segmentos(g, 4, 2, w, h, t, SEG[d], cor || LCD); r.push(c); }
  return r;
}
const fantasma = (w, h, t) => telasDigitos(w, h, t, FANT)[8];
function telasTexto(lista, w, h, px, cor) {
  return lista.map((s) => { const c = createCanvas(w, h), g = c.getContext("2d"); g.fillStyle = cor; g.font = "bold " + px + "px DejaVu Sans Mono, monospace"; g.textBaseline = "middle"; g.fillText(s, 2, h / 2); return c; });
}

// ---------- fundo ----------
const fundo = createCanvas(L, L), g = fundo.getContext("2d");
g.fillStyle = "#000"; g.fillRect(0, 0, L, L);
const grad = g.createRadialGradient(L / 2, L / 2, 120, L / 2, L / 2, 233); grad.addColorStop(0, "#0b0f0c"); grad.addColorStop(1, "#000"); g.fillStyle = grad; g.fillRect(0, 0, L, L);
// moldura LCD
function caixa(x, y, w, h, r) { g.beginPath(); g.moveTo(x + r, y); g.arcTo(x + w, y, x + w, y + h, r); g.arcTo(x + w, y + h, x, y + h, r); g.arcTo(x, y + h, x, y, r); g.arcTo(x, y, x + w, y, r); g.closePath(); }
g.strokeStyle = "#2a332c"; g.lineWidth = 2; caixa(48, 148, 370, 150, 14); g.stroke();
g.fillStyle = "#050806"; caixa(49, 149, 368, 148, 13); g.fill();
// tampa de cima: dia da semana e data
g.fillStyle = OURO; g.font = "bold 15px DejaVu Sans"; g.textAlign = "center"; g.fillText("GT3 · MELO", L / 2, 58);
g.fillStyle = CINZA; g.font = "11px DejaVu Sans"; g.fillText("ILLUMINATOR  ·  WATER RESIST", L / 2, 76); g.textAlign = "left";
// fantasmas dos algarismos grandes (88:88 e 88)
const BW = 58, BH = 104, BT = 12, BY = 172;
const bx = [70, 138, 228, 296];
for (const x of bx) g.drawImage(fantasma(BW, BH, BT), x - 4, BY - 2);
g.fillStyle = LCD; g.beginPath(); g.arc(214, BY + 34, 6, 0, 7); g.arc(208, BY + 72, 6, 0, 7); g.fill(); // dois pontos
const SW = 26, SH = 44, ST = 6, SY = 232, sx = [362, 392];
for (const x of sx) g.drawImage(fantasma(SW, SH, ST), x - 4, SY - 2);
// linha de cima dentro do LCD: semana e data
const DW = 18, DH = 30, DT = 5;
for (const x of [262, 288, 324, 350]) g.drawImage(fantasma(DW, DH, DT), x - 4, 118);
g.fillStyle = LCD; g.fillRect(314, 142, 5, 5);
// rótulos da linha de baixo
g.fillStyle = CINZA; g.font = "bold 12px DejaVu Sans";
g.fillText("BAT", 78, 330); g.fillText("PASSOS", 180, 330); g.fillText("BPM", 318, 330);
g.strokeStyle = "#1d241f"; g.beginPath(); g.moveTo(60, 372); g.lineTo(406, 372); g.stroke();
g.fillStyle = OURO; g.font = "bold 13px DejaVu Sans"; g.fillText("MT5 €", 118, 398);
g.fillStyle = "#3a4a3e"; g.font = "9px DejaVu Sans";
[[6,150],[10,200],[11,250],[16,300]].forEach(([n,x]) => g.fillText(String(n), x, 430));
g.fillText("22", 200, 450);

// ---------- valores vivos ----------
const grandes = telasDigitos(BW, BH, BT), pequenos = telasDigitos(SW, SH, ST), data = telasDigitos(DW, DH, DT);
const medios = telasDigitos(16, 26, 4);
const minis = telasDigitos(8, 13, 2);
const semana = telasTexto(["SEG", "TER", "QUA", "QUI", "SEX", "SAB", "DOM", "---", "---", "---"], 64, 32, 24, LCD);
const v = (fonte, telas, x, y) => ({ fonte, telas, x, y, aod: false });
const valores = [
  v(59, grandes, bx[0] - 4, BY - 2), v(60, grandes, bx[1] - 4, BY - 2), v(61, grandes, bx[2] - 4, BY - 2), v(62, grandes, bx[3] - 4, BY - 2),
  v(63, pequenos, sx[0] - 4, SY - 2), v(64, pequenos, sx[1] - 4, SY - 2),
  v(25, semana, 140, 119),
  v(17, data, 258, 118), v(24, data, 320, 118),
  v(9, medios, 74, 340), v(0, medios, 176, 340), v(2, medios, 314, 340),
  v(26, medios, 180, 382),
  v(6, minis, 162, 420), v(10, minis, 212, 420), v(11, minis, 262, 420), v(16, minis, 312, 420), v(22, minis, 214, 440),
];
(async () => {
  const buf = fs.readFileSync(process.argv[3]);
  const pac = await HWT.abrir({ arrayBuffer: async () => buf, name: "base.hwt" });
  // tirar os ponteiros e anéis (tipo 5): o mostrador é digital
  const p0 = HWT.partes(pac.bin), arv0 = HWT.pbArvore(p0.xml);
  let tirados = 0;
  HWT.varrerElementos(arv0, (e) => { if (e.tipo === 5) { const i = e.lista.indexOf(e.item); if (i >= 0) { e.lista.splice(i, 1); tirados++; } } });
  // varrerElementos itera sobre a lista enquanto se tira; repetir até não haver mais
  for (let k = 0; k < 10; k++) HWT.varrerElementos(arv0, (e) => { if (e.tipo === 5) { const i = e.lista.indexOf(e.item); if (i >= 0) { e.lista.splice(i, 1); tirados++; } } });
  p0.xml = HWT.pbBytes(arv0);
  pac.bin = HWT.montar(p0); pac.imgs = HWT.lerImagens(pac.bin);
  console.log("ponteiros tirados", tirados);
  const iF = HWT.indiceFundo(pac);
  const capa = (() => { const c = createCanvas(L, L), x = c.getContext("2d"); x.drawImage(fundo, 0, 0); return c; })();
  const feito = await HWT.construir(pac, [{ indice: iF, canvas: fundo }], null, process.argv[5] || "GT3 Casio", null, { valores });
  fs.writeFileSync(process.argv[4], Buffer.from(feito.bytes));
  // pré-visualização com valores de exemplo
  const pv = createCanvas(L, L), q = pv.getContext("2d"); q.drawImage(fundo, 0, 0);
  const ex = { 26: 37, 6: 88, 10: 12, 11: 64, 16: 23, 22: 7, 59: 0, 60: 6, 61: 3, 62: 5, 63: 4, 64: 2, 25: 2, 17: 16, 24: 12, 9: 85, 0: 4210, 2: 72 };
  for (const val of valores) { const s = String(ex[val.fonte]); let x = val.x; for (const ch of s) { const t = val.telas[+ch]; q.drawImage(t, x, val.y); x += t.width; } }
  q.globalCompositeOperation = "destination-in"; q.beginPath(); q.arc(L / 2, L / 2, L / 2, 0, 7); q.fill();
  fs.writeFileSync(process.argv[4].replace(/\.hwt$/, ".png"), pv.toBuffer("image/png"));
  console.log("ok", feito.bytes.length);
})().catch((e) => { console.error(e); process.exit(1); });
