// Tela de recorte: retângulo livre (ou quadrado) com alças nos cantos.

const HANDLE = 22; // raio de toque das alças, em px de tela

export function createCropper(canvas) {
  const ctx = canvas.getContext('2d');
  let img = null;
  let rect = null; // em coordenadas da imagem
  let square = false;
  let view = { k: 1, ox: 0, oy: 0 }; // imagem -> canvas
  let drag = null;
  const minSize = () => Math.max(8, Math.min(img.width, img.height) * 0.02);

  function layout() {
    const dpr = window.devicePixelRatio || 1;
    // altura acompanha o formato da imagem, até 70% da tela
    const cssW = canvas.getBoundingClientRect().width;
    canvas.style.height = `${Math.min(window.innerHeight * 0.7, (cssW - 32) * (img.height / img.width) + 32)}px`;
    const box = canvas.getBoundingClientRect();
    canvas.width = Math.round(box.width * dpr);
    canvas.height = Math.round(box.height * dpr);
    const pad = 16 * dpr;
    const k = Math.min((canvas.width - pad * 2) / img.width, (canvas.height - pad * 2) / img.height);
    view = { k, ox: (canvas.width - img.width * k) / 2, oy: (canvas.height - img.height * k) / 2 };
    draw();
  }

  function toImg(e) {
    const box = canvas.getBoundingClientRect();
    const sx = canvas.width / box.width;
    return {
      x: ((e.clientX - box.left) * sx - view.ox) / view.k,
      y: ((e.clientY - box.top) * sx - view.oy) / view.k,
    };
  }

  function clampRect(r) {
    const m = minSize();
    r.w = Math.max(m, Math.min(r.w, img.width));
    r.h = Math.max(m, Math.min(r.h, img.height));
    r.x = Math.max(0, Math.min(r.x, img.width - r.w));
    r.y = Math.max(0, Math.min(r.y, img.height - r.h));
    return r;
  }

  function draw() {
    if (!img) return;
    const { k, ox, oy } = view;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    ctx.drawImage(img, ox, oy, img.width * k, img.height * k);
    const r = { x: ox + rect.x * k, y: oy + rect.y * k, w: rect.w * k, h: rect.h * k };
    ctx.fillStyle = 'rgba(0,0,0,.55)';
    ctx.beginPath();
    ctx.rect(ox, oy, img.width * k, img.height * k);
    ctx.rect(r.x, r.y, r.w, r.h);
    ctx.fill('evenodd');
    const dpr = window.devicePixelRatio || 1;
    ctx.strokeStyle = '#fff';
    ctx.lineWidth = 2 * dpr;
    ctx.strokeRect(r.x, r.y, r.w, r.h);
    ctx.lineWidth = 1 * dpr;
    ctx.strokeStyle = 'rgba(255,255,255,.5)';
    ctx.beginPath();
    for (let i = 1; i < 3; i++) {
      ctx.moveTo(r.x + (r.w * i) / 3, r.y); ctx.lineTo(r.x + (r.w * i) / 3, r.y + r.h);
      ctx.moveTo(r.x, r.y + (r.h * i) / 3); ctx.lineTo(r.x + r.w, r.y + (r.h * i) / 3);
    }
    ctx.stroke();
    ctx.fillStyle = '#fff';
    for (const [cx, cy] of corners(r)) {
      ctx.beginPath();
      ctx.arc(cx, cy, 7 * dpr, 0, Math.PI * 2);
      ctx.fill();
    }
  }

  const corners = (r) => [[r.x, r.y], [r.x + r.w, r.y], [r.x, r.y + r.h], [r.x + r.w, r.y + r.h]];

  function onDown(e) {
    if (drag) return;
    canvas.setPointerCapture(e.pointerId);
    const p = toImg(e);
    const tol = (HANDLE * (window.devicePixelRatio || 1)) / view.k;
    const c = corners(rect).findIndex(([cx, cy]) => Math.hypot(cx - p.x, cy - p.y) <= tol);
    if (c >= 0) {
      // canto oposto fica fixo
      const [fx, fy] = corners(rect)[3 - c];
      drag = { id: e.pointerId, mode: 'resize', fx, fy };
    } else if (p.x >= rect.x && p.x <= rect.x + rect.w && p.y >= rect.y && p.y <= rect.y + rect.h) {
      drag = { id: e.pointerId, mode: 'move', dx: p.x - rect.x, dy: p.y - rect.y };
    } else {
      const fx = Math.max(0, Math.min(p.x, img.width)), fy = Math.max(0, Math.min(p.y, img.height));
      drag = { id: e.pointerId, mode: 'resize', fx, fy };
    }
  }

  function onMove(e) {
    if (!drag || e.pointerId !== drag.id) return;
    const p = toImg(e);
    if (drag.mode === 'move') {
      rect = clampRect({ ...rect, x: p.x - drag.dx, y: p.y - drag.dy });
    } else {
      const px = Math.max(0, Math.min(p.x, img.width)), py = Math.max(0, Math.min(p.y, img.height));
      let w = Math.abs(px - drag.fx), h = Math.abs(py - drag.fy);
      if (square) {
        const maxW = px < drag.fx ? drag.fx : img.width - drag.fx;
        const maxH = py < drag.fy ? drag.fy : img.height - drag.fy;
        w = h = Math.min(Math.max(w, h), maxW, maxH);
      }
      const m = minSize();
      w = Math.max(w, m); h = Math.max(h, m);
      rect = clampRect({ x: px < drag.fx ? drag.fx - w : drag.fx, y: py < drag.fy ? drag.fy - h : drag.fy, w, h });
    }
    draw();
  }

  function onUp(e) {
    if (drag && e.pointerId === drag.id) drag = null;
  }

  canvas.addEventListener('pointerdown', onDown);
  canvas.addEventListener('pointermove', onMove);
  canvas.addEventListener('pointerup', onUp);
  canvas.addEventListener('pointercancel', onUp);
  window.addEventListener('resize', () => img && canvas.offsetParent && layout());

  function makeSquare() {
    const s = Math.min(rect.w, rect.h);
    rect = clampRect({ x: rect.x + (rect.w - s) / 2, y: rect.y + (rect.h - s) / 2, w: s, h: s });
  }

  return {
    open(image, initial) {
      img = image;
      rect = initial ? { ...initial } : { x: 0, y: 0, w: img.width, h: img.height };
      if (square) makeSquare();
      layout();
    },
    setSquare(on) {
      square = on;
      if (on && img) { makeSquare(); draw(); }
    },
    get rect() { return { ...rect }; },
    set rect(r) { rect = clampRect({ ...r }); draw(); },
  };
}
