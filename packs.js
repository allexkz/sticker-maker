// Modo app (Android): pacotes de figurinhas guardados pelo app nativo via window.StickerBridge.

const $ = (id) => document.getElementById(id);
const MIN = 3, MAX = 30, TRAY = 96;

function call(method, ...args) {
  const res = JSON.parse(window.StickerBridge[method](...args));
  if (!res.ok) throw new Error(res.error || 'Erro');
  return res.data;
}

const fileUrl = (pack, file) => `/packs/${pack.id}/${file}?v=${pack.version}`;

function blobToBase64(blob) {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve(String(r.result).split(',')[1]);
    r.onerror = () => reject(r.error);
    r.readAsDataURL(blob);
  });
}

async function loadImage(src) {
  const img = new Image();
  img.src = src;
  await img.decode();
  return img;
}

// capa 96×96 em PNG feita a partir de uma figurinha
export async function makeTray(src) {
  const img = src instanceof Blob ? await loadImage(URL.createObjectURL(src)) : await loadImage(src);
  const c = document.createElement('canvas');
  c.width = c.height = TRAY;
  const x = c.getContext('2d');
  x.imageSmoothingQuality = 'high';
  x.drawImage(img, 0, 0, TRAY, TRAY);
  if (src instanceof Blob) URL.revokeObjectURL(img.src);
  return new Promise((res) => c.toBlob(res, 'image/png'));
}

// separa o texto em emojis (1 a 3), ignorando o resto
export function parseEmojis(text) {
  const seg = typeof Intl.Segmenter === 'function'
    ? [...new Intl.Segmenter('pt', { granularity: 'grapheme' }).segment(text)].map((s) => s.segment)
    : [...text];
  return seg.filter((g) => /\p{Extended_Pictographic}|\p{Regional_Indicator}/u.test(g));
}

export function initPacks({ show, currentResult, openPicker }) {
  if (!window.StickerBridge) return { app: false, onShow() {} };
  document.body.classList.add('app-mode');

  let pack = null; // pacote aberto
  let saving = false;
  const nameIn = $('pack-name');
  const pubIn = $('pack-publisher');
  const status = $('pack-status');
  const emojiIn = $('sticker-emojis');
  const grid = $('sticker-grid');
  const addTile = $('btn-add-sticker');
  const btnWa = $('btn-add-wa');

  $('emoji-field').hidden = false;
  $('btn-save').hidden = false;
  $('btn-download').hidden = true;

  const setStatus = (msg, warn = false) => {
    status.textContent = msg;
    status.classList.toggle('warn', warn);
  };

  // ---------- lista ----------

  function renderList() {
    const packs = call('listPacks');
    const list = $('pack-list');
    list.replaceChildren();
    $('packs-empty').hidden = packs.length > 0;
    for (const p of packs) {
      const li = document.createElement('li');
      const btn = document.createElement('button');
      btn.className = 'pack-item';
      const thumb = document.createElement('span');
      thumb.className = 'pack-thumb';
      if (p.hasTray && p.stickers.length) {
        const img = document.createElement('img');
        img.src = fileUrl(p, 'tray.png');
        img.alt = '';
        thumb.append(img);
      }
      const txt = document.createElement('span');
      txt.className = 'pack-text';
      const strong = document.createElement('strong');
      strong.textContent = p.name || 'Sem título';
      strong.classList.toggle('blank', !p.name);
      const small = document.createElement('small');
      small.textContent = `${p.publisher || 'sem autor'} · ${p.stickers.length}/${MAX}`;
      txt.append(strong, small);
      btn.append(thumb, txt);
      btn.addEventListener('click', () => openPack(p.id));
      li.append(btn);
      list.append(li);
    }
  }

  $('btn-new-pack').addEventListener('click', () => {
    let author = '';
    try { author = localStorage.getItem('sz.author') || ''; } catch {}
    const p = call('createPack', '', author);
    openPack(p.id);
    nameIn.focus();
  });

  // ---------- um pacote ----------

  function openPack(id) {
    pack = call('getPack', id);
    show('pack');
  }

  function renderPack() {
    nameIn.value = pack.name;
    pubIn.value = pack.publisher;
    grid.querySelectorAll('.tile.sticker').forEach((el) => el.remove());
    for (const s of pack.stickers) {
      const tile = document.createElement('div');
      tile.className = 'tile sticker';
      const img = document.createElement('img');
      img.src = fileUrl(pack, s.file);
      img.alt = s.emojis.join(' ');
      const del = document.createElement('button');
      del.className = 'del';
      del.setAttribute('aria-label', 'Apagar figurinha');
      del.textContent = '×';
      del.addEventListener('click', () => deleteSticker(s.file));
      tile.append(img, del);
      grid.insertBefore(tile, addTile);
    }
    addTile.hidden = pack.stickers.length >= MAX;
    const missing = MIN - pack.stickers.length;
    btnWa.disabled = missing > 0;
    let inWa = false;
    try { inWa = call('isInWhatsApp', pack.id); } catch {}
    btnWa.textContent = inWa ? 'Já está no WhatsApp ✓' : 'Adicionar ao WhatsApp';
    if (missing > 0) setStatus(`${pack.stickers.length}/${MAX} figurinhas · faltam ${missing} para poder adicionar ao WhatsApp`);
    else setStatus(inWa
      ? `${pack.stickers.length}/${MAX} figurinhas · as alterações aparecem automaticamente no WhatsApp`
      : `${pack.stickers.length}/${MAX} figurinhas · pronto para o WhatsApp`);
  }

  function saveMeta() {
    if (!pack) return;
    const name = nameIn.value.trim();
    const pub = pubIn.value.trim();
    if (name === pack.name && pub === pack.publisher) return;
    try {
      pack = call('updatePack', pack.id, name, pub);
      try { localStorage.setItem('sz.author', pub); } catch {}
      $('top-title').textContent = pack.name || 'Sem título';
      renderPack();
    } catch (e) {
      setStatus(e.message, true);
    }
  }
  nameIn.addEventListener('change', saveMeta);
  pubIn.addEventListener('change', saveMeta);

  async function refreshTray() {
    if (!pack.stickers.length) return;
    const tray = await makeTray(fileUrl(pack, pack.stickers[0].file));
    call('setTray', pack.id, await blobToBase64(tray));
    pack = call('getPack', pack.id);
  }

  async function deleteSticker(file) {
    if (!confirm('Apagar esta figurinha?')) return;
    try {
      const wasFirst = pack.stickers[0]?.file === file;
      call('deleteSticker', pack.id, file);
      pack = call('getPack', pack.id);
      if (wasFirst) await refreshTray();
      renderPack();
    } catch (e) {
      setStatus(e.message, true);
    }
  }

  addTile.addEventListener('click', openPicker);

  $('btn-del-pack').addEventListener('click', () => {
    if (!confirm(`Apagar o pacote "${pack.name || 'Sem título'}" e todas as figurinhas dele?`)) return;
    call('deletePack', pack.id);
    pack = null;
    show('packs');
  });

  btnWa.addEventListener('click', () => {
    saveMeta();
    try {
      call('addToWhatsApp', pack.id);
      setStatus('Abrindo o WhatsApp…');
    } catch (e) {
      setStatus(e.message, true);
    }
  });

  window.__onWhatsAppResult = ({ status: st, detail }) => {
    if (st === 'added' && pack) renderPack(); // atualiza o botão "Já está no WhatsApp"
    if (st === 'added') setStatus('Pacote adicionado ao WhatsApp. Ele aparece na aba de figurinhas.');
    else if (st === 'canceled') setStatus('O WhatsApp não adicionou o pacote (cancelado ou já existente).');
    else setStatus(`O WhatsApp recusou o pacote: ${detail}`, true);
  };

  // ---------- salvar figurinha do editor ----------

  const saveStatus = $('status');
  $('btn-save').addEventListener('click', async () => {
    if (saving || !pack) return;
    const emojis = parseEmojis(emojiIn.value);
    if (!emojis.length || emojis.length > 3) {
      saveStatus.textContent = 'Informe de 1 a 3 emojis.';
      saveStatus.classList.add('warn');
      return;
    }
    saving = true;
    $('btn-save').disabled = true;
    try {
      const res = await currentResult();
      if (!res) throw new Error('Não foi possível gerar a figurinha');
      if (res.tooBig) throw new Error('Figurinha acima de 100 KB');
      call('addSticker', pack.id, await blobToBase64(res.blob), emojis.join(','));
      pack = call('getPack', pack.id);
      if (pack.stickers.length === 1 || !pack.hasTray) await refreshTray();
      try { localStorage.setItem('sz.emojis', emojiIn.value); } catch {}
      show('pack');
    } catch (e) {
      saveStatus.textContent = e.message;
      saveStatus.classList.add('warn');
    } finally {
      saving = false;
      $('btn-save').disabled = false;
    }
  });
  try { emojiIn.value = localStorage.getItem('sz.emojis') || emojiIn.value; } catch {}

  return {
    app: true,
    onShow(name) {
      $('top-title').textContent = name === 'pack' && pack ? pack.name || 'Sem título' : 'Sticker Maker';
      if (name === 'packs') renderList();
      if (name === 'pack' && pack) renderPack();
    },
  };
}
