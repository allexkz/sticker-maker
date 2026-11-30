// Codificação da figurinha em WebP dentro do limite de tamanho do WhatsApp.

export const STICKER_SIZE = 512;
export const MAX_BYTES = 100 * 1024;
const QUALITIES = [0.92, 0.85, 0.75, 0.65, 0.5, 0.35, 0.2];

let nativeWebp = null;
function supportsNativeWebp() {
  if (nativeWebp === null) {
    // ?forceWasm na URL força o codificador WASM (para testes)
    if (new URLSearchParams(location.search).has('forceWasm')) return (nativeWebp = false);
    const c = document.createElement('canvas');
    c.width = c.height = 1;
    nativeWebp = c.toDataURL('image/webp').startsWith('data:image/webp');
  }
  return nativeWebp;
}

let wasmModule = null;
async function wasmEncoder() {
  if (!wasmModule) {
    wasmModule = import('./vendor/webp/webp_enc.js').then((m) => m.default({ noInitialRun: true }));
  }
  return wasmModule;
}

// Opções padrão do libwebp (struct WebPConfig), as mesmas do @jsquash/webp.
const WASM_OPTIONS = {
  quality: 75, target_size: 0, target_PSNR: 0, method: 4, sns_strength: 50,
  filter_strength: 60, filter_sharpness: 0, filter_type: 1, partitions: 0,
  segments: 4, pass: 1, show_compressed: 0, preprocessing: 0, autofilter: 0,
  partition_limit: 0, alpha_compression: 1, alpha_filtering: 1, alpha_quality: 100,
  lossless: 0, exact: 0, image_hint: 0, emulate_jpeg_size: 0, thread_level: 0,
  low_memory: 0, near_lossless: 100, use_delta_palette: 0, use_sharp_yuv: 0,
};

async function encodeOnce(canvas, quality) {
  if (supportsNativeWebp()) {
    const blob = await new Promise((res) => canvas.toBlob(res, 'image/webp', quality));
    if (blob && blob.type === 'image/webp') return new Uint8Array(await blob.arrayBuffer());
    nativeWebp = false;
  }
  const mod = await wasmEncoder();
  const { data, width, height } = canvas.getContext('2d').getImageData(0, 0, canvas.width, canvas.height);
  const out = mod.encode(data, width, height, { ...WASM_OPTIONS, quality: Math.round(quality * 100) });
  if (!out) throw new Error('Falha ao codificar WebP');
  return new Uint8Array(out);
}

// Tenta qualidades decrescentes até o arquivo caber em MAX_BYTES.
export async function makeSticker(canvas) {
  let bytes, quality;
  for (quality of QUALITIES) {
    bytes = await encodeOnce(canvas, quality);
    if (bytes.length <= MAX_BYTES) break;
  }
  return {
    blob: new Blob([bytes], { type: 'image/webp' }),
    bytes: bytes.length,
    quality,
    tooBig: bytes.length > MAX_BYTES,
  };
}
