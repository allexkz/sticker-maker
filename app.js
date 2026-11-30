import { STICKER_SIZE, MAX_BYTES, makeSticker } from './export.js';
import { createCropper } from './crop.js';
import { initPacks } from './packs.js';

const S = STICKER_SIZE;
const MAX_SOURCE = 4096; // lado máximo guardado da imagem original
const FRAME = 0.8; // fração do palco ocupada pelo quadro da figurinha

const $ = (id) => document.getElementById(id);
const screens = {
  packs: $('screen-packs'), pack: $('screen-pack'),
  pick: $('screen-pick'), edit: $('screen-edit'), crop: $('screen-crop'),
};
const stage = $('stage');
const sctx = stage.getContext('2d');
const zoom = $('zoom');
const statusEl = $('status');
const preview = $('preview');

const state = {
  original: null, // canvas com a imagem inteira
  cropRect: null, // recorte aplicado (coordenadas da original) ou null
  source: null, // o que é enquadrado (original ou recorte)
  t: { x: S / 2, y: S / 2, s: 1 }, // centro da imagem e escala, em coordenadas da figurinha
  result: null, // { blob, bytes, ... } da última exportação
};

// ---------- telas ----------

let current = null;
function show(name) {
  current = name;
  for (const [k, el] of Object.entries(screens)) el.hidden = k !== name;
  $('btn-change').hidden = name !== 'edit';
  $('btn-back').hidden = !packs.app || name === 'packs';
  packs.onShow(name);
  if (name === 'edit') { layoutStage(); }
  window.scrollTo(0, 0);
}

// voltar (botão do topo e botão "voltar" do Android); devolve false quando não há para onde voltar
function back() {
  if (current === 'crop') return show('edit'), true;
  if (current === 'edit' && packs.app) return show('pack'), true;
  if (current === 'pack') return show('packs'), true;
  return false;
}
window.__onBack = back;
$('btn-back').addEventListener('click', back);

// ---------- carregar imagem ----------

async function loadFile(file) {
  if (!file || !file.type.startsWith('image/')) return;
  state.result = null; // não deixa baixar a figurinha anterior enquanto carrega
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.src = url;
    await img.decode();
    const k = Math.min(1, MAX_SOURCE / Math.max(img.naturalWidth, img.naturalHeight));
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.round(img.naturalWidth * k));
    c.height = Math.max(1, Math.round(img.naturalHeight * k));
    const cx = c.getContext('2d');
    cx.imageSmoothingQuality = 'high';
    cx.drawImage(img, 0, 0, c.width, c.height);
    state.original = c;
    state.cropRect = null;
    setSource(c);
    show('edit');
  } catch (err) {
    console.error(err);
    alert('Não foi possível abrir esta imagem.');
  } finally {
    URL.revokeObjectURL(url);
  }
}

function setSource(src) {
  state.source = src;
  fit('contain');
}

$('file').addEventListener('change', (e) => { loadFile(e.target.files[0]); e.target.value = ''; });
$('btn-change').addEventListener('click', () => $('file').click());
const drop = $('drop');
document.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
document.addEventListener('dragleave', () => drop.classList.remove('over'));
document.addEventListener('drop', (e) => {
  e.preventDefault();
  drop.classList.remove('over');
  loadFile(e.dataTransfer.files[0]);
});
document.addEventListener('paste', (e) => {
  const item = [...(e.clipboardData?.items || [])].find((i) => i.type.startsWith('image/'));
  if (item) loadFile(item.getAsFile());
});

// ---------- transformação ----------

function scaleLimits() {
  const { width: w, height: h } = state.source;
  const fitS = Math.min(S / w, S / h);
  return { min: fitS * 0.05, max: Math.max(fitS * 20, 8) };
}

function setScale(s, ax = S / 2, ay = S / 2) {
  const { min, max } = scaleLimits();
  const ns = Math.min(max, Math.max(min, s));
  const r = ns / state.t.s;
  // mantém o ponto (ax, ay) sobre o mesmo ponto da imagem
  state.t.x = ax + (state.t.x - ax) * r;
  state.t.y = ay + (state.t.y - ay) * r;
  state.t.s = ns;
}

function fit(mode) {
  const { width: w, height: h } = state.source;
  if (mode === 'contain') state.t.s = Math.min(S / w, S / h);
  if (mode === 'cover') state.t.s = Math.max(S / w, S / h);
  state.t.x = S / 2;
  state.t.y = S / 2;
  changed();
}

document.querySelectorAll('[data-fit]').forEach((b) => b.addEventListener('click', () => fit(b.dataset.fit)));

// zoom em escala logarítmica
function syncZoom() {
  const { min, max } = scaleLimits();
  zoom.value = String(Math.round((Math.log(state.t.s / min) / Math.log(max / min)) * 1000));
}
zoom.addEventListener('input', () => {
  const { min, max } = scaleLimits();
  setScale(min * Math.pow(max / min, zoom.value / 1000));
  draw();
  scheduleExport();
});

// ---------- palco ----------

let view = { k: 1, off: 0 }; // coordenadas da figurinha -> pixels do canvas

function layoutStage() {
  const dpr = window.devicePixelRatio || 1;
  const size = Math.round(stage.getBoundingClientRect().width * dpr);
  if (!size) return;
  stage.width = stage.height = size;
  const frame = size * FRAME;
  view = { k: frame / S, off: (size - frame) / 2 };
  draw();
}
window.addEventListener('resize', () => { if (!screens.edit.hidden) layoutStage(); });

let checker = null;
function checkerPattern() {
  if (!checker) {
    const c = document.createElement('canvas');
    c.width = c.height = 16;
    const x = c.getContext('2d');
    const css = getComputedStyle(document.documentElement);
    x.fillStyle = css.getPropertyValue('--check-b').trim() || '#fff';
    x.fillRect(0, 0, 16, 16);
    x.fillStyle = css.getPropertyValue('--check-a').trim() || '#e3ebed';
    x.fillRect(0, 0, 8, 8);
    x.fillRect(8, 8, 8, 8);
    checker = sctx.createPattern(c, 'repeat');
  }
  return checker;
}
matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => { checker = null; draw(); });

function drawImageTo(ctx) {
  const { x, y, s } = state.t;
  const src = state.source;
  ctx.imageSmoothingEnabled = true;
  ctx.imageSmoothingQuality = 'high';
  ctx.drawImage(src, x - (src.width * s) / 2, y - (src.height * s) / 2, src.width * s, src.height * s);
}

function draw() {
  if (!state.source || !stage.width) return;
  const { k, off } = view;
  const dpr = window.devicePixelRatio || 1;
  sctx.setTransform(1, 0, 0, 1, 0, 0);
  sctx.clearRect(0, 0, stage.width, stage.height);
  const fpx = S * k;
  sctx.fillStyle = checkerPattern();
  sctx.fillRect(off, off, fpx, fpx);

  sctx.setTransform(k, 0, 0, k, off, off);
  // parte da imagem fora da figurinha, esmaecida
  sctx.globalAlpha = 0.3;
  drawImageTo(sctx);
  sctx.globalAlpha = 1;
  sctx.save();
  sctx.beginPath();
  sctx.rect(0, 0, S, S);
  sctx.clip();
  drawImageTo(sctx);
  sctx.restore();

  sctx.setTransform(1, 0, 0, 1, 0, 0);
  sctx.strokeStyle = getComputedStyle(document.documentElement).getPropertyValue('--accent').trim();
  sctx.lineWidth = 2 * dpr;
  sctx.setLineDash([8 * dpr, 6 * dpr]);
  sctx.strokeRect(off - dpr, off - dpr, fpx + 2 * dpr, fpx + 2 * dpr);
  sctx.setLineDash([]);
}

function changed() {
  syncZoom();
  draw();
  scheduleExport();
}

// ---------- gestos ----------

const pointers = new Map();

function toSticker(e) {
  const box = stage.getBoundingClientRect();
  const r = stage.width / box.width;
  return {
    x: ((e.clientX - box.left) * r - view.off) / view.k,
    y: ((e.clientY - box.top) * r - view.off) / view.k,
  };
}

stage.addEventListener('pointerdown', (e) => {
  stage.setPointerCapture(e.pointerId);
  pointers.set(e.pointerId, toSticker(e));
});

stage.addEventListener('pointermove', (e) => {
  if (!pointers.has(e.pointerId)) return;
  const prev = new Map(pointers);
  pointers.set(e.pointerId, toSticker(e));
  const ids = [...pointers.keys()];
  if (ids.length === 1) {
    const a0 = prev.get(ids[0]), a1 = pointers.get(ids[0]);
    state.t.x += a1.x - a0.x;
    state.t.y += a1.y - a0.y;
  } else {
    const [i, j] = ids;
    const a0 = prev.get(i), b0 = prev.get(j), a1 = pointers.get(i), b1 = pointers.get(j);
    const m0 = { x: (a0.x + b0.x) / 2, y: (a0.y + b0.y) / 2 };
    const m1 = { x: (a1.x + b1.x) / 2, y: (a1.y + b1.y) / 2 };
    const d0 = Math.hypot(a0.x - b0.x, a0.y - b0.y);
    const d1 = Math.hypot(a1.x - b1.x, a1.y - b1.y);
    // primeiro arrasta junto com o ponto médio, depois dá zoom em volta dele
    state.t.x += m1.x - m0.x;
    state.t.y += m1.y - m0.y;
    if (d0 > 0) setScale(state.t.s * (d1 / d0), m1.x, m1.y);
  }
  syncZoom();
  draw();
});

function endPointer(e) {
  if (!pointers.delete(e.pointerId)) return;
  if (pointers.size === 0) scheduleExport();
}
stage.addEventListener('pointerup', endPointer);
stage.addEventListener('pointercancel', endPointer);

stage.addEventListener('wheel', (e) => {
  e.preventDefault();
  const p = toSticker(e);
  setScale(state.t.s * Math.exp(-e.deltaY * 0.0015), p.x, p.y);
  changed();
}, { passive: false });

// ---------- recorte ----------

const cropper = createCropper($('crop-canvas'));
const cropSquare = $('crop-square');

$('btn-crop').addEventListener('click', () => {
  show('crop');
  cropper.open(state.original, state.cropRect);
});
cropSquare.addEventListener('change', () => cropper.setSquare(cropSquare.checked));
$('crop-reset').addEventListener('click', () => {
  cropSquare.checked = false;
  cropper.setSquare(false);
  cropper.rect = { x: 0, y: 0, w: state.original.width, h: state.original.height };
});
$('crop-cancel').addEventListener('click', () => show('edit'));
$('crop-apply').addEventListener('click', () => {
  const r = cropper.rect;
  const o = state.original;
  const whole = r.x <= 0.5 && r.y <= 0.5 && r.w >= o.width - 1 && r.h >= o.height - 1;
  if (whole) {
    state.cropRect = null;
    show('edit');
    setSource(o);
    return;
  }
  const c = document.createElement('canvas');
  c.width = Math.max(1, Math.round(r.w));
  c.height = Math.max(1, Math.round(r.h));
  c.getContext('2d').drawImage(o, r.x, r.y, r.w, r.h, 0, 0, c.width, c.height);
  state.cropRect = r;
  show('edit');
  setSource(c);
});

// ---------- exportação ----------

let exportTimer = 0;
let exportSeq = 0;

function scheduleExport() {
  state.result = null;
  exportSeq++; // invalida exportações em andamento
  clearTimeout(exportTimer);
  statusEl.textContent = 'Gerando…';
  statusEl.classList.remove('warn');
  exportTimer = setTimeout(runExport, 300);
}

function renderSticker() {
  const c = document.createElement('canvas');
  c.width = c.height = S;
  drawImageTo(c.getContext('2d'));
  return c;
}

async function runExport() {
  clearTimeout(exportTimer);
  if (!state.source) return null;
  const seq = ++exportSeq;
  try {
    const res = await makeSticker(renderSticker());
    if (seq !== exportSeq) return res;
    state.result = res;
    if (preview.dataset.url) URL.revokeObjectURL(preview.dataset.url);
    preview.dataset.url = URL.createObjectURL(res.blob);
    preview.src = preview.dataset.url;
    const kb = (res.bytes / 1024).toFixed(1);
    statusEl.textContent = res.tooBig
      ? `${kb} KB. Acima do limite de ${MAX_BYTES / 1024} KB do WhatsApp: simplifique a imagem.`
      : `512×512 · ${kb} KB · pronto`;
    statusEl.classList.toggle('warn', res.tooBig);
    return res;
  } catch (err) {
    console.error(err);
    if (seq === exportSeq) {
      statusEl.textContent = 'Erro ao gerar a figurinha.';
      statusEl.classList.add('warn');
    }
    return null;
  }
}

async function currentResult() {
  return state.result || (await runExport());
}

const fileName = () => `figurinha-${Date.now().toString(36)}.webp`;

$('btn-download').addEventListener('click', async () => {
  const res = await currentResult();
  if (!res) return;
  const a = document.createElement('a');
  a.href = URL.createObjectURL(res.blob);
  a.download = fileName();
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 10_000);
});

// ---------- início ----------

const packs = initPacks({ show, currentResult, openPicker: () => $('file').click() });
show(packs.app ? 'packs' : 'pick');
