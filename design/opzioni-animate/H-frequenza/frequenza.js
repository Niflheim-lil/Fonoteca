/* Fonoteca, direzione H "Frequenza": motore comune delle tre schermate.
   Tutto quello che si muove qui si rifà in Android con Compose (animate*AsState, Canvas, Brush)
   e con un RuntimeShader AGSL per il disturbo del segnale e per l'onda di fondo. */
(function () {
'use strict';
const F = window.F = {};
F.calmo = matchMedia('(prefers-reduced-motion: reduce)').matches || /calmo/.test(location.search);
F.DPR = Math.min(2, window.devicePixelRatio || 1);
const T0 = performance.now();
F.t = () => (performance.now() - T0) / 1000;

/* ---------- colori e numeri a caso ripetibili ---------- */
F.hex = h => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
F.rgba = (c, a) => `rgba(${c[0] | 0},${c[1] | 0},${c[2] | 0},${a})`;
F.mix = (a, b, k) => a.map((v, i) => v + (b[i] - v) * k);
F.rng = function (seed) {
  let s = (seed * 2654435761) >>> 0 || 1;
  return () => { s ^= s << 13; s >>>= 0; s ^= s >>> 17; s ^= s << 5; s >>>= 0; return s / 4294967296; };
};
const HOLO = ['#9FF6FF', '#C9B8FF', '#FFA6E6', '#FFE7AE', '#9FF6FF'];

/* ---------- livello audio simulato (nell'app arriva dal motore audio) ---------- */
F.livello = function (t) {
  const beat = t * 112 / 60, ph = beat % 1;
  const cassa = Math.exp(-ph * 6.5);
  const piatto = Math.exp(-((beat * 2 + 0.5) % 1) * 10) * 0.35;
  const frase = 0.75 + 0.25 * Math.sin(t * 0.9);
  return Math.max(0, Math.min(1, 0.12 + 0.62 * cassa * frase + 0.2 * piatto + 0.05 * Math.sin(t * 13.7)));
};

/* ---------- catalogo inventato ---------- */
F.copertine = {
  onda:      { tipo: 'onda',    pal: ['#5CF2FF', '#FF4FB3', '#0A0A26'] },
  vetro:     { tipo: 'bolla',   pal: ['#7CF4FF', '#B07CFF', '#0B0C2E'] },
  segnale:   { tipo: 'griglia', pal: ['#E14BFF', '#38D6FF', '#0A0826'] },
  luna:      { tipo: 'cd',      pal: ['#FF6FD0', '#6A7CFF', '#0D0A2A'] },
  faro:      { tipo: 'stella',  pal: ['#B9A6FF', '#5CF2FF', '#090A28'] },
  riflessi:  { tipo: 'anelli',  pal: ['#FF4FB3', '#5CF2FF', '#0C0826'] },
  pixel:     { tipo: 'pixel',   pal: ['#C9B8FF', '#FF7AD9', '#0B0A24'] },
  nastro:    { tipo: 'onda',    pal: ['#C29BFF', '#FF5FA8', '#0B0824'] },
  lucio:     { tipo: 'volto',   pal: ['#FF3FA4', '#4D63FF', '#120A2E'] },
  mira:      { tipo: 'volto',   pal: ['#38D6FF', '#B04BFF', '#0A0B26'] },
  orizzonte: { tipo: 'griglia', pal: ['#FF6FB0', '#7A5CFF', '#0B0826'] },
  cromo:     { tipo: 'stella',  pal: ['#FF8FD8', '#8FA2FF', '#0B0926'] },
  bolle:     { tipo: 'bolla',   pal: ['#FF7AD9', '#6AE8FF', '#0C0A2A'] },
  sabbia:    { tipo: 'anelli',  pal: ['#7CF4FF', '#8B6BFF', '#080A22'] },
};
F.brani = [
  { fnt: '0042', titolo: 'Onde corte', artista: 'Lucio Vela', album: 'Frequenze di notte', anno: 2025, durata: 218, cop: 'onda', da: 102 },
  { fnt: '0043', titolo: 'Vetro liquido', artista: 'Mira Solano', album: 'Cromo', anno: 2024, durata: 245, cop: 'vetro', da: 0 },
  { fnt: '0044', titolo: 'Segnale debole', artista: 'I Sintonici', album: 'Banda FM', anno: 2023, durata: 192, cop: 'segnale', da: 0 },
  { fnt: '0045', titolo: 'Luna a 33 giri', artista: 'Lucio Vela', album: 'Lato B', anno: 2025, durata: 261, cop: 'luna', da: 0 },
];
F.mmss = s => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;

/* ---------- copertine disegnate ---------- */
function tela(w, h) { const c = document.createElement('canvas'); c.width = w; c.height = h || w; return c; }
function strisce(c, S, cx, cy, r, P, top, bot) { // sole a strisce
  const L = tela(Math.ceil(S)); const x = L.getContext('2d');
  const g = x.createLinearGradient(0, cy - r, 0, cy + r);
  g.addColorStop(0, top); g.addColorStop(1, bot);
  x.fillStyle = g; x.beginPath(); x.arc(cx, cy, r, 0, Math.PI * 2); x.fill();
  x.globalCompositeOperation = 'destination-out';
  for (let k = 0; k < 7; k++) {
    const y = cy + r * (0.05 + k * 0.14), h = r * (0.018 + k * 0.016);
    x.fillRect(0, y, S, h);
  }
  c.drawImage(L, 0, 0);
}
const disegna = {
  onda(c, S, P) {
    let g = c.createLinearGradient(0, 0, 0, S);
    g.addColorStop(0, F.rgba(P[2], 1)); g.addColorStop(1, F.rgba(F.mix(P[2], P[1], .28), 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    g = c.createRadialGradient(S * .5, S * .42, 0, S * .5, S * .42, S * .62);
    g.addColorStop(0, F.rgba(P[1], .55)); g.addColorStop(1, F.rgba(P[1], 0));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    const rr = F.rng(7);
    for (let k = 0; k < 40; k++) { c.fillStyle = `rgba(255,255,255,${.25 + rr() * .5})`; const z = S * (.003 + rr() * .004); c.fillRect(rr() * S, rr() * S * .5, z, z); }
    strisce(c, S, S * .5, S * .44, S * .27, P, '#FFE2F4', F.rgba(P[1], 1));
    c.globalCompositeOperation = 'lighter';
    for (let i = 0; i < 6; i++) {
      c.beginPath();
      for (let x = -4; x <= S + 4; x += S / 90) {
        const y = S * (.62 + i * .055) + Math.sin(x / S * Math.PI * (3 + i * .4) + i * .9) * S * (.06 - i * .006);
        x < 0 ? c.moveTo(x, y) : c.lineTo(x, y);
      }
      c.strokeStyle = F.rgba(P[0], .16); c.lineWidth = S * .03; c.stroke();
      c.strokeStyle = F.rgba(P[0], .95 - i * .12); c.lineWidth = S * .008; c.stroke();
    }
    c.globalCompositeOperation = 'source-over';
  },
  bolla(c, S, P) {
    let g = c.createRadialGradient(S * .3, S * .25, 0, S * .5, S * .5, S * .85);
    g.addColorStop(0, F.rgba(F.mix(P[2], P[1], .45), 1)); g.addColorStop(1, F.rgba(P[2], 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    const bolle = [[.56, .52, .3], [.22, .26, .12], [.82, .2, .08], [.24, .8, .07]];
    for (const [bx, by, br] of bolle) {
      const x = bx * S, y = by * S, r = br * S;
      c.save(); c.beginPath(); c.arc(x, y, r, 0, Math.PI * 2); c.clip();
      const cg = c.createConicGradient(bx * 9, x, y);
      HOLO.concat(HOLO.slice(1)).forEach((h, i, a) => cg.addColorStop(i / (a.length - 1), h));
      c.globalAlpha = .55; c.fillStyle = cg; c.fillRect(x - r, y - r, 2 * r, 2 * r); c.globalAlpha = 1;
      g = c.createRadialGradient(x - r * .15, y - r * .15, 0, x, y, r);
      g.addColorStop(0, F.rgba(P[2], .92)); g.addColorStop(.62, F.rgba(P[2], .55)); g.addColorStop(.9, F.rgba(P[1], .1)); g.addColorStop(1, 'rgba(255,255,255,.6)');
      c.fillStyle = g; c.fillRect(x - r, y - r, 2 * r, 2 * r);
      c.restore();
      c.fillStyle = 'rgba(255,255,255,.85)';
      c.beginPath(); c.ellipse(x - r * .45, y - r * .5, r * .2, r * .09, -.7, 0, Math.PI * 2); c.fill();
      c.fillStyle = 'rgba(255,255,255,.5)';
      c.beginPath(); c.arc(x + r * .5, y + r * .45, r * .05, 0, Math.PI * 2); c.fill();
    }
  },
  griglia(c, S, P) {
    const h = S * .56;
    let g = c.createLinearGradient(0, 0, 0, S);
    g.addColorStop(0, F.rgba(P[2], 1)); g.addColorStop(.55, F.rgba(F.mix(P[2], P[0], .35), 1)); g.addColorStop(.56, F.rgba(P[2], 1)); g.addColorStop(1, F.rgba(F.mix(P[2], P[1], .2), 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    strisce(c, S, S * .5, h, S * .24, P, '#FFF0FB', F.rgba(P[0], 1));
    c.fillStyle = F.rgba(P[2], 1); c.fillRect(0, h, S, S - h);
    c.save(); c.beginPath(); c.rect(0, h, S, S - h); c.clip();
    c.strokeStyle = F.rgba(P[1], .85); c.lineWidth = S * .006;
    for (let i = -12; i <= 12; i++) { c.beginPath(); c.moveTo(S * .5, h); c.lineTo(S * .5 + i * S * .14, S * 1.05); c.stroke(); }
    for (let k = 1; k < 9; k++) { const y = h + (S - h) * Math.pow(k / 8, 2); c.beginPath(); c.moveTo(0, y); c.lineTo(S, y); c.stroke(); }
    c.restore();
    g = c.createLinearGradient(0, h - S * .02, 0, h + S * .02);
    g.addColorStop(0, F.rgba(P[1], 0)); g.addColorStop(.5, F.rgba([255, 255, 255], .9)); g.addColorStop(1, F.rgba(P[1], 0));
    c.fillStyle = g; c.fillRect(0, h - S * .02, S, S * .04);
  },
  cd(c, S, P) {
    let g = c.createRadialGradient(S * .7, S * .2, 0, S * .5, S * .5, S * .8);
    g.addColorStop(0, F.rgba(F.mix(P[2], P[1], .55), 1)); g.addColorStop(1, F.rgba(P[2], 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    const x = S * .5, y = S * .5, r = S * .4;
    c.save(); c.shadowColor = F.rgba(P[0], .6); c.shadowBlur = S * .08;
    const cg = c.createConicGradient(-.6, x, y);
    ['#C9B8FF', '#9FF6FF', '#FFE7AE', '#FFA6E6', '#C9B8FF', '#9FF6FF', '#FFE7AE', '#FFA6E6', '#C9B8FF'].forEach((h, i, a) => cg.addColorStop(i / (a.length - 1), h));
    c.fillStyle = cg; c.beginPath(); c.arc(x, y, r, 0, Math.PI * 2); c.fill(); c.restore();
    g = c.createRadialGradient(x, y, r * .3, x, y, r);
    g.addColorStop(0, 'rgba(20,10,50,.5)'); g.addColorStop(.6, 'rgba(20,10,50,0)'); g.addColorStop(1, 'rgba(20,10,50,.25)');
    c.fillStyle = g; c.beginPath(); c.arc(x, y, r, 0, Math.PI * 2); c.fill();
    for (let k = 0; k < 14; k++) { c.strokeStyle = `rgba(255,255,255,${.05 + (k % 3) * .03})`; c.lineWidth = 1; c.beginPath(); c.arc(x, y, r * (.4 + k * .042), 0, Math.PI * 2); c.stroke(); }
    c.fillStyle = 'rgba(230,226,255,.9)'; c.beginPath(); c.arc(x, y, r * .3, 0, Math.PI * 2); c.fill();
    c.fillStyle = F.rgba(P[2], 1); c.beginPath(); c.arc(x, y, r * .27, 0, Math.PI * 2); c.fill();
    c.fillStyle = 'rgba(200,190,255,.8)'; c.beginPath(); c.arc(x, y, r * .1, 0, Math.PI * 2); c.fill();
    c.fillStyle = F.rgba(F.mix(P[2], P[1], .55), 1); c.beginPath(); c.arc(x, y, r * .07, 0, Math.PI * 2); c.fill();
    c.save(); c.beginPath(); c.arc(x, y, r, 0, Math.PI * 2); c.clip();
    g = c.createLinearGradient(S * .2, S * .2, S * .8, S * .8);
    g.addColorStop(.35, 'rgba(255,255,255,0)'); g.addColorStop(.48, 'rgba(255,255,255,.45)'); g.addColorStop(.6, 'rgba(255,255,255,0)');
    c.fillStyle = g; c.fillRect(0, 0, S, S); c.restore();
  },
  stella(c, S, P) {
    let g = c.createRadialGradient(S * .5, S * .5, 0, S * .5, S * .5, S * .75);
    g.addColorStop(0, F.rgba(F.mix(P[2], P[1], .5), 1)); g.addColorStop(1, F.rgba(P[2], 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    const star = (x, y, a, b) => { const p = new Path2D(); p.moveTo(x, y - a); p.quadraticCurveTo(x, y, x + b, y); p.quadraticCurveTo(x, y, x, y + a); p.quadraticCurveTo(x, y, x - b, y); p.quadraticCurveTo(x, y, x, y - a); return p; };
    const p = star(S * .5, S * .5, S * .42, S * .3);
    c.save(); c.shadowColor = F.rgba(P[0], .9); c.shadowBlur = S * .1;
    g = c.createLinearGradient(S * .25, S * .1, S * .75, S * .9);
    g.addColorStop(0, '#FFFFFF'); g.addColorStop(.35, '#9C98C4'); g.addColorStop(.5, '#FFFFFF'); g.addColorStop(.65, F.rgba(P[0], 1)); g.addColorStop(1, '#E9E6FF');
    c.fillStyle = g; c.fill(p); c.restore();
    c.strokeStyle = 'rgba(255,255,255,.7)'; c.lineWidth = S * .004; c.stroke(p);
    c.globalCompositeOperation = 'lighter';
    for (const [x, y, s] of [[.2, .22, .05], [.8, .74, .07], [.78, .22, .03]]) {
      c.fillStyle = F.rgba(P[1], .9); c.fill(star(S * x, S * y, S * s, S * s * .25));
      g = c.createRadialGradient(S * x, S * y, 0, S * x, S * y, S * s * .9); g.addColorStop(0, 'rgba(255,255,255,.8)'); g.addColorStop(1, 'rgba(255,255,255,0)');
      c.fillStyle = g; c.fillRect(0, 0, S, S);
    }
    c.globalCompositeOperation = 'source-over';
  },
  anelli(c, S, P) {
    let g = c.createRadialGradient(S * .5, S * .5, 0, S * .5, S * .5, S * .7);
    g.addColorStop(0, F.rgba(F.mix(P[2], P[1], .5), 1)); g.addColorStop(1, F.rgba(P[2], 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    c.globalCompositeOperation = 'lighter';
    for (const [cx, col] of [[.4, P[0]], [.6, P[1]]]) {
      for (let i = 0; i < 16; i++) {
        c.strokeStyle = F.rgba(col, .95 - i * .045); c.lineWidth = S * .014;
        c.beginPath(); c.arc(S * cx, S * .5, S * (.04 + i * .045), 0, Math.PI * 2); c.stroke();
      }
    }
    c.globalCompositeOperation = 'source-over';
  },
  pixel(c, S, P) {
    c.fillStyle = F.rgba(P[2], 1); c.fillRect(0, 0, S, S);
    const m = ['............', '..##....##..', '.####..####.', '#####..#####', '############', '############', '.##########.', '..########..', '...######...', '....####....', '.....##.....', '............'];
    const n = 12, u = S / n;
    for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) {
      if (m[y][x] !== '#') { if ((x + y) % 2 === 0) { c.fillStyle = 'rgba(201,184,255,.05)'; c.fillRect(x * u, y * u, u, u); } continue; }
      c.fillStyle = F.rgba(F.mix(P[0], P[1], y / n), 1); c.fillRect(x * u + 1, y * u + 1, u - 2, u - 2);
    }
    c.fillStyle = '#FFFFFF'; c.fillRect(2 * u + 1, 2 * u + 1, u - 2, u - 2); c.fillRect(3 * u + 1, 3 * u + 1, u - 2, u - 2);
  },
  volto(c, S, P) {
    let g = c.createLinearGradient(0, 0, S, S * .6);
    g.addColorStop(0, F.rgba(P[0], 1)); g.addColorStop(.5, F.rgba(P[2], 1)); g.addColorStop(1, F.rgba(P[1], 1));
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    g = c.createRadialGradient(S * .5, S * .4, S * .15, S * .5, S * .5, S * .8);
    g.addColorStop(0, 'rgba(4,3,15,0)'); g.addColorStop(1, 'rgba(4,3,15,.7)');
    c.fillStyle = g; c.fillRect(0, 0, S, S);
    const sag = new Path2D();
    sag.ellipse(S * .5, S * .43, S * .16, S * .2, 0, 0, Math.PI * 2);
    const sp = new Path2D();
    sp.moveTo(S * .44, S * .58); sp.lineTo(S * .44, S * .68);
    sp.bezierCurveTo(S * .26, S * .7, S * .12, S * .78, S * .08, S * 1.02); sp.lineTo(S * .92, S * 1.02);
    sp.bezierCurveTo(S * .88, S * .78, S * .74, S * .7, S * .56, S * .68); sp.lineTo(S * .56, S * .58); sp.closePath();
    sag.addPath(sp);
    // berretto con visiera, come nelle foto al neon
    const cap = new Path2D();
    cap.moveTo(S * .33, S * .38); cap.bezierCurveTo(S * .33, S * .16, S * .67, S * .16, S * .67, S * .38);
    cap.bezierCurveTo(S * .78, S * .38, S * .86, S * .4, S * .88, S * .43); cap.lineTo(S * .33, S * .41); cap.closePath();
    sag.addPath(cap);
    c.fillStyle = '#08061A'; c.fill(sag);
    c.save(); c.clip(sag);
    g = c.createLinearGradient(S * .3, 0, S * .72, 0);
    g.addColorStop(0, F.rgba(P[0], 1)); g.addColorStop(.38, F.rgba(P[0], 0)); g.addColorStop(.62, F.rgba(P[1], 0)); g.addColorStop(1, F.rgba(P[1], 1));
    c.strokeStyle = g; c.lineWidth = S * .05; c.stroke(sag);
    g = c.createLinearGradient(S * .3, 0, S * .7, 0);
    g.addColorStop(0, F.rgba(P[0], .55)); g.addColorStop(.45, F.rgba(P[0], 0)); g.addColorStop(.55, F.rgba(P[1], 0)); g.addColorStop(1, F.rgba(P[1], .5));
    c.fillStyle = g; c.fill(sag);
    c.restore();
  },
};
const cache = {};
F.copertina = function (key, px) {
  const k = key + '@' + px; if (cache[k]) return cache[k];
  const d = F.copertine[key]; const c = tela(px); const x = c.getContext('2d');
  disegna[d.tipo](x, px, d.pal.map(F.hex));
  return (cache[k] = c);
};
F.pal = key => F.copertine[key].pal.map(F.hex);

/* copertine statiche negli elenchi: <canvas data-c="onda" data-s="44"> */
F.disegnaCopertine = function (root) {
  (root || document).querySelectorAll('canvas[data-c]').forEach(cv => {
    const s = +cv.dataset.s || cv.clientWidth || 44, px = Math.round(s * F.DPR);
    cv.width = cv.height = px; cv.style.width = cv.style.height = s + 'px';
    cv.getContext('2d').drawImage(F.copertina(cv.dataset.c, px), 0, 0);
  });
};

/* ---------- disturbo del segnale (in Android: RuntimeShader AGSL) ---------- */
const canaliCache = new WeakMap();
function canali(src, fresca) {
  if (!fresca && canaliCache.has(src)) return canaliCache.get(src);
  const w = src.width, h = src.height, out = {};
  for (const [nome, col] of [['r', '#ff0000'], ['gb', '#00ffff']]) {
    const t = tela(w, h), x = t.getContext('2d');
    x.drawImage(src, 0, 0); x.globalCompositeOperation = 'multiply'; x.fillStyle = col; x.fillRect(0, 0, w, h);
    x.globalCompositeOperation = 'destination-in'; x.drawImage(src, 0, 0);
    out[nome] = t;
  }
  if (!fresca) canaliCache.set(src, out);
  return out;
}
F.disturba = function (c, src, I, seed, W, H, p) {
  const ch = canali(src), rnd = F.rng(seed + 11);
  c.fillStyle = '#05040F'; c.fillRect(0, 0, W, H);
  const split = I * W * .04, sw = src.width, sh = src.height;
  c.globalCompositeOperation = 'lighter';
  let y = 0;
  while (y < H) {
    const h = Math.min(H - y, Math.max(2, (.01 + rnd() * .09) * H));
    const dx = rnd() < .5 ? (rnd() - .5) * 2 * I * W * .14 : 0;
    const sy = y / H * sh, shh = h / H * sh;
    c.drawImage(ch.r, 0, sy, sw, shh, dx - split, y, W, h);
    c.drawImage(ch.gb, 0, sy, sw, shh, dx + split, y, W, h);
    y += h;
  }
  const by = ((p * 1.7) % 1) * H, bh = H * .07;
  const g = c.createLinearGradient(0, by - bh, 0, by + bh);
  g.addColorStop(0, 'rgba(140,235,255,0)'); g.addColorStop(.5, `rgba(170,240,255,${.4 * I})`); g.addColorStop(1, 'rgba(140,235,255,0)');
  c.fillStyle = g; c.fillRect(0, by - bh, W, bh * 2);
  c.globalCompositeOperation = 'source-over';
  const step = Math.max(3, Math.round(H / 100));
  c.fillStyle = `rgba(3,2,12,${.55 * I})`;
  for (let yy = 0; yy < H; yy += step) c.fillRect(0, yy, W, Math.ceil(step / 2.4));
  c.fillStyle = `rgba(225,245,255,${.75 * I})`;
  for (let k = 0; k < 70 * I; k++) c.fillRect(rnd() * W, rnd() * H, 1 + rnd() * W * .03, Math.max(1, H / 300));
};

/* ---------- copertina che si sintonizza ---------- */
F.CopertinaViva = class {
  constructor(cv, css, o = {}) {
    this.cv = cv; this.o = o; this.px = Math.round(css * F.DPR);
    cv.width = cv.height = this.px; cv.style.width = cv.style.height = css + 'px';
    this.c = cv.getContext('2d'); this.t0 = -1e9; this.dur = o.dur || 760; this.fermo = false;
  }
  imposta(key, anima) {
    const img = F.copertina(key, this.px);
    if (anima && this.cur) { this.prev = this.cur; this.t0 = performance.now(); }
    this.cur = img; this.fermo = false;
  }
  disegna(now) {
    const p = Math.max(0, (now - this.t0) / this.dur);
    if (p >= 1 && this.fermo) return;
    const c = this.c, W = this.px;
    c.clearRect(0, 0, W, W); c.save();
    c.beginPath();
    if (this.o.smusso) { const k = this.o.smusso * F.DPR; c.moveTo(k, 0); c.lineTo(W, 0); c.lineTo(W, W - k); c.lineTo(W - k, W); c.lineTo(0, W); c.lineTo(0, k); c.closePath(); }
    else if (this.o.tonda) c.arc(W / 2, W / 2, W / 2, 0, Math.PI * 2); else c.roundRect(0, 0, W, W, (this.o.raggio || 2) * F.DPR);
    c.clip();
    if (p < 1) {
      if (F.calmo) { c.drawImage(this.prev, 0, 0, W, W); c.globalAlpha = p; c.drawImage(this.cur, 0, 0, W, W); c.globalAlpha = 1; }
      else {
        const I = Math.pow(Math.sin(Math.PI * p), .6);
        F.disturba(c, p < .46 ? this.prev : this.cur, I, Math.floor(now / 55), W, W, p);
        if (p > .44 && p < .62) { c.fillStyle = `rgba(230,240,255,${.35 * (1 - Math.abs(p - .53) / .09)})`; c.fillRect(0, 0, W, W); }
      }
    } else { c.drawImage(this.cur, 0, 0, W, W); this.fermo = true; }
    c.restore();
  }
};

/* ---------- onda di fondo (in Android: shader AGSL a schermo intero) ---------- */
F.Sfondo = class {
  constructor(cv, o) {
    this.o = Object.assign({ y: .3, amp: 24, linee: 7, passo: 9, alfa: .5, onde: true, larg: 1, scossa: 70 }, o);
    this.W = cv.parentNode.clientWidth; this.H = cv.parentNode.clientHeight;
    cv.width = this.W * F.DPR; cv.height = this.H * F.DPR;
    this.c = cv.getContext('2d'); this.tc = -1e9;
  }
  colori(key, anima) {
    const P = F.pal(key);
    this.da = (anima && this.cc) ? this.cc : P; this.a = P; this.tc = anima ? performance.now() : -1e9;
  }
  disegna(now, liv) {
    const k = Math.min(1, (now - this.tc) / 1000), ke = k * k * (3 - 2 * k);
    const P = [0, 1, 2].map(i => F.mix(this.da[i], this.a[i], ke)); this.cc = P;
    if (F.calmo) { if (this.fatto && k >= 1) return; this.fatto = k >= 1; liv = .3; }
    const c = this.c, W = this.W, H = this.H, o = this.o, t = F.calmo ? 0 : now / 1000;
    c.setTransform(F.DPR, 0, 0, F.DPR, 0, 0);
    c.fillStyle = '#07071A'; c.fillRect(0, 0, W, H);
    const macchie = [
      [.18 + .1 * Math.sin(t * .11), .16 + .06 * Math.sin(t * .13 + 1), .8, P[1], .32],
      [.88 + .07 * Math.sin(t * .09 + 2), .46 + .07 * Math.cos(t * .12), .65, P[0], .2],
      [.3 + .12 * Math.sin(t * .07 + 3), .98, .9, [70, 34, 150], .6],
    ];
    for (const [x, y, r, col, a] of (o.macchie || macchie)) {
      const g = c.createRadialGradient(x * W, y * H, 0, x * W, y * H, r * W);
      g.addColorStop(0, F.rgba(col, a)); g.addColorStop(1, F.rgba(col, 0));
      c.fillStyle = g; c.fillRect(0, 0, W, H);
    }
    if (!o.onde) return;
    const det = F.calmo ? 0 : Math.min(1, Math.max(0, 1 - (now - this.tc) / 1100));
    const rnd = F.rng(Math.floor(now / 45));
    const n = o.linee, Y = o.y * H;
    for (let i = 0; i < n; i++) {
      const mid = 1 - Math.abs(i - (n - 1) / 2) / ((n - 1) / 2 || 1);
      c.beginPath();
      for (let x = -6; x <= W + 6; x += 6) {
        const s = Math.sin(Math.PI * Math.max(0, Math.min(1, x / W)));
        const env = o.piatto ? .45 + .55 * s : Math.pow(s, 1.1);
        let y = Y + (i - (n - 1) / 2) * o.passo
          + o.amp * (.45 + liv * .9) * env * Math.sin(x * .017 * o.larg * (1 + i * .05) + t * (1 + i * .06) + i * .55)
          + o.amp * .3 * Math.sin(x * .006 - t * .45);
        if (det > 0) y += (rnd() - .5) * det * det * o.scossa * env + Math.sin(x * .25 + i * 3) * det * o.scossa / 7;
        x < 0 ? c.moveTo(x, y) : c.lineTo(x, y);
      }
      const col = F.mix(P[0], P[1], i / Math.max(1, n - 1));
      c.strokeStyle = F.rgba(col, o.alfa * (.25 + .75 * mid)); c.lineWidth = 1.15; c.stroke();
      if (mid > .99 || (n % 2 === 0 && mid > .7)) { c.strokeStyle = F.rgba(col, o.alfa * .22); c.lineWidth = 5; c.stroke(); }
    }
  }
};

/* ---------- linea di sintonia (mini player) ---------- */
F.Sintonia = class {
  constructor(cv) {
    this.W = cv.clientWidth; this.H = cv.clientHeight; cv.width = this.W * F.DPR; cv.height = this.H * F.DPR;
    this.c = cv.getContext('2d'); this.tc = -1e9;
  }
  scuoti() { this.tc = performance.now(); }
  disegna(now, liv, P) {
    const c = this.c, W = this.W, H = this.H, t = F.calmo ? 0 : now / 1000;
    const det = F.calmo ? 0 : Math.min(1, Math.max(0, 1 - (now - this.tc) / 900)), rnd = F.rng(Math.floor(now / 45));
    c.setTransform(F.DPR, 0, 0, F.DPR, 0, 0); c.clearRect(0, 0, W, H);
    const g = c.createLinearGradient(0, 0, W, 0);
    g.addColorStop(0, F.rgba(P[0], 0)); g.addColorStop(.2, F.rgba(P[0], .9)); g.addColorStop(.5, 'rgba(232,224,255,.95)'); g.addColorStop(.8, F.rgba(P[1], .9)); g.addColorStop(1, F.rgba(P[1], 0));
    c.strokeStyle = g; c.lineWidth = 1.5; c.beginPath();
    for (let x = 0; x <= W; x += 2) {
      const env = Math.sin(Math.PI * x / W);
      let y = H / 2 + Math.sin(x * .085 - t * 7) * (1 + liv * H * .36) * env;
      if (det > 0) y += (rnd() - .5) * det * H * 1.1;
      x ? c.lineTo(x, y) : c.moveTo(x, y);
    }
    c.stroke();
  }
};

/* ---------- lettore simulato ---------- */
F.lettore = {
  i: 0, suona: true, pos: F.brani[0].da, liv: 0, ascolta: [], ultimo: performance.now(),
  get brano() { return F.brani[this.i]; },
  vai(d) { this.i = (this.i + (d || 1) + F.brani.length) % F.brani.length; this.pos = this.brano.da; this.ascolta.forEach(f => f(this.brano, true)); },
  scegli(i) { this.i = i; this.pos = this.brano.da; this.ascolta.forEach(f => f(this.brano, true)); },
  premi() { this.suona = !this.suona; this.ascolta.forEach(f => f(this.brano, false)); },
  su(f) { this.ascolta.push(f); },
  passo(now) {
    const dt = Math.min(.1, (now - this.ultimo) / 1000); this.ultimo = now;
    if (this.suona) this.pos = Math.min(this.brano.durata, this.pos + dt);
    const obiettivo = this.suona ? F.livello(now / 1000) : 0;
    this.liv += (obiettivo - this.liv) * (this.suona ? .5 : .08);
    return F.calmo ? (this.suona ? .3 : 0) : this.liv;
  },
};

/* ---------- ciclo dei fotogrammi e programma della dimostrazione ---------- */
const giri = [];
F.ogniFrame = f => giri.push(f);
(function loop() { const now = performance.now(); for (const f of giri) f(now); requestAnimationFrame(loop); })();

F.programma = function (periodo, eventi) {
  if (/foto/.test(location.search)) return;
  F.ogniFrame(() => {
    const t = F.t(), n = Math.floor(t / periodo), tl = t - n * periodo;
    for (const e of eventi) if (tl >= e.t && e.n !== n) { e.n = n; if (t > .4) e.f(); }
  });
};

/* ---------- dito che tocca ---------- */
F.Dito = class {
  constructor(root) {
    this.root = root; this.el = document.createElement('div'); this.el.className = 'dito';
    this.el.innerHTML = '<b></b>'; root.appendChild(this.el);
    this.x = root.clientWidth * .78; this.y = root.clientHeight + 40; this.porta(this.x, this.y, 0);
  }
  centro(el) {
    const r = el.getBoundingClientRect(), rr = this.root.getBoundingClientRect();
    return [r.left - rr.left + r.width / 2, r.top - rr.top + r.height / 2];
  }
  porta(x, y, dur) {
    this.el.animate([{ transform: `translate(${this.x}px,${this.y}px)` }, { transform: `translate(${x}px,${y}px)` }],
      { duration: dur, easing: 'cubic-bezier(.35,.7,.2,1)', fill: 'forwards' });
    this.x = x; this.y = y;
  }
  vai(el, dur = 600) { clearTimeout(this.h); this.el.classList.add('on'); const [x, y] = this.centro(el); this.porta(x + 4, y + 6, dur); }
  premi(el) {
    this.el.querySelector('b').animate([{ transform: 'scale(1)' }, { transform: 'scale(.74)' }, { transform: 'scale(1)' }], { duration: 260, easing: 'ease-out' });
    const o = document.createElement('i'); o.className = 'tocco'; o.style.left = this.x - 4 + 'px'; o.style.top = this.y - 6 + 'px';
    o.innerHTML = '<svg viewBox="0 0 100 100"><defs><linearGradient id="th" x1="0" x2="1" y1="0" y2="1"><stop offset="0" stop-color="#86F0FF"/><stop offset=".5" stop-color="#FF97E0"/><stop offset="1" stop-color="#FFE4A0"/></linearGradient></defs><polygon points="30,2 70,2 98,30 98,70 70,98 30,98 2,70 2,30" fill="rgba(201,184,255,.10)" stroke="url(#th)" stroke-width="2.2" vector-effect="non-scaling-stroke"/></svg>';
    this.root.appendChild(o);
    o.animate([{ transform: 'translate(-50%,-50%) scale(.2)', opacity: .9 }, { transform: 'translate(-50%,-50%) scale(1)', opacity: 0 }], { duration: 560, easing: 'cubic-bezier(.2,.7,.3,1)' }).onfinish = () => o.remove();
    if (el) el.animate([{ transform: 'scale(1)' }, { transform: 'scale(.9)' }, { transform: 'scale(1.03)' }, { transform: 'scale(1)' }], { duration: 380, easing: 'ease-out' });
    this.h = setTimeout(() => this.el.classList.remove('on'), 1000);
  }
  trascina(x0, y0, x1, y1, dur) {
    clearTimeout(this.h); this.el.classList.add('on'); this.porta(x0, y0, 400);
    setTimeout(() => { this.el.querySelector('b').style.transform = 'scale(.82)'; this.porta(x1, y1, dur); }, 420);
    setTimeout(() => { this.el.querySelector('b').style.transform = ''; this.h = setTimeout(() => this.el.classList.remove('on'), 300); }, 420 + dur);
  }
};

/* ---------- cambio di scheda o di vista: un lampo di segnale, poi pulito ---------- */
F.cambiaScena = function (cont, velo, scambia) {
  if (F.calmo) {
    cont.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 140, fill: 'forwards' }).onfinish = () => {
      scambia(); cont.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 220, fill: 'forwards' });
    };
    return;
  }
  const r1 = document.getElementById('rgb-r'), r2 = document.getElementById('rgb-gb');
  cont.style.filter = 'url(#rgb)'; velo.classList.add('on');
  const t0 = performance.now(); let fatto = false;
  (function tick() {
    const p = (performance.now() - t0) / 340;
    if (p >= .45 && !fatto) { fatto = true; scambia(); }
    if (p >= 1) { cont.style.filter = ''; cont.style.transform = ''; velo.classList.remove('on'); return; }
    const I = Math.sin(Math.PI * p), j = Math.random();
    r1.setAttribute('dx', (-I * (3 + j * 5)).toFixed(1)); r2.setAttribute('dx', (I * (3 + j * 5)).toFixed(1));
    cont.style.transform = `translateX(${((Math.random() - .5) * I * 8).toFixed(1)}px)`;
    velo.style.setProperty('--y', (p * 1.4 % 1 * 100).toFixed(1) + '%');
    velo.style.opacity = (.55 + .45 * I).toFixed(2);
    requestAnimationFrame(tick);
  })();
};

/* ---------- icone ---------- */
F.icone = {
  cerca: '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/>',
  x: '<path d="M7 7l10 10M17 7L7 17"/>',
  altro: '<rect x="4.3" y="10.7" width="2.6" height="2.6" fill="currentColor" stroke="none"/><rect x="10.7" y="10.7" width="2.6" height="2.6" fill="currentColor" stroke="none"/><rect x="17.1" y="10.7" width="2.6" height="2.6" fill="currentColor" stroke="none"/>',
  play: '<path d="M8 5.2v13.6a.8.8 0 001.2.7l10.9-6.8a.8.8 0 000-1.4L9.2 4.5A.8.8 0 008 5.2z" fill="currentColor" stroke="none"/>',
  pausa: '<rect x="6.5" y="5" width="4" height="14" rx="1.3" fill="currentColor" stroke="none"/><rect x="13.5" y="5" width="4" height="14" rx="1.3" fill="currentColor" stroke="none"/>',
  prec: '<path d="M18.5 6.2v11.6a.7.7 0 01-1.1.6L9.6 12.6a.7.7 0 010-1.2l7.8-5.8a.7.7 0 011.1.6z" fill="currentColor" stroke="none"/><path d="M6 6v12" stroke-width="2.4"/>',
  succ: '<path d="M5.5 6.2v11.6a.7.7 0 001.1.6l7.8-5.8a.7.7 0 000-1.2L6.6 5.6a.7.7 0 00-1.1.6z" fill="currentColor" stroke="none"/><path d="M18 6v12" stroke-width="2.4"/>',
  casuale: '<path d="M3 7h3.2c2 0 3.1 1 4.2 2.6l2.6 4.8c1.1 1.6 2.2 2.6 4.2 2.6H21"/><path d="M3 17h3.2c1.4 0 2.4-.5 3.2-1.3M14.6 8.3C15.4 7.5 16.4 7 17.8 7H21"/><path d="M18.5 4.5L21 7l-2.5 2.5M18.5 14.5L21 17l-2.5 2.5"/>',
  ripeti: '<path d="M4 11V9.5A3.5 3.5 0 017.5 6H20"/><path d="M17 3l3 3-3 3"/><path d="M20 13v1.5a3.5 3.5 0 01-3.5 3.5H4"/><path d="M7 21l-3-3 3-3"/>',
  cuore: '<path d="M12 20s-7.5-4.6-7.5-10.2A4.2 4.2 0 0112 7.2a4.2 4.2 0 017.5 2.6C19.5 15.4 12 20 12 20z"/>',
  giu: '<path d="M6 9.5l6 6 6-6"/>',
  testo: '<path d="M4.5 6h15M4.5 10.5h15M4.5 15h10M4.5 19.5h6"/>',
  audio: '<path d="M6 4v16M12 4v16M18 4v16"/><rect x="3.8" y="12.5" width="4.4" height="3.2" rx="1.2" fill="currentColor"/><rect x="9.8" y="6.8" width="4.4" height="3.2" rx="1.2" fill="currentColor"/><rect x="15.8" y="14.8" width="4.4" height="3.2" rx="1.2" fill="currentColor"/>',
  coda: '<path d="M4 6h12M4 11h12M4 16h7"/><path d="M15.5 14.5v6l5-3z" fill="currentColor" stroke="none"/>',
  timer: '<path d="M19.5 14.6A7.8 7.8 0 019.4 4.5a7.8 7.8 0 1010.1 10.1z"/>',
  playlist: '<path d="M4 6h11M4 11h11M4 16h6.5"/><circle cx="16.5" cy="17.5" r="2.5"/><path d="M19 17.5V8.5l2.2-1"/>',
  fonoteca: '<rect x="3.5" y="4.5" width="17" height="4.5" rx="1.2"/><path d="M5 9v9.5a1 1 0 001 1h12a1 1 0 001-1V9"/><path d="M9.5 13h5"/>',
  offline: '<path d="M7 3.5h13.5V17L17 20.5H3.5V7z"/><path d="M12 7.5v8M8.6 12.4L12 15.8l3.4-3.4"/>',
  ordina: '<path d="M7 4.5v15M4 7.5l3-3 3 3M17 19.5v-15M14 16.5l3 3 3-3"/>',
  nuvola: '<path d="M7 18.5h10.2a4 4 0 00.5-8 5.8 5.8 0 00-11.1-1.3A4.7 4.7 0 007 18.5z"/>',
  piu: '<path d="M12 5v14M5 12h14"/>',
  onda: '<path d="M2.5 12c2-5 3.5-5 5 0s3 5 4.5 0 3-5 4.5 0 3 5 5 0"/>',
};
F.disegnaIcone = function (root) {
  (root || document).querySelectorAll('i[data-i]').forEach(el => {
    el.classList.add('ic'); el.innerHTML = `<svg viewBox="0 0 24 24" aria-hidden="true">${F.icone[el.dataset.i]}</svg>`;
  });
};

/* ---------- avvio comune ---------- */
F.avvia = function (root) {
  F.disegnaIcone(root); F.disegnaCopertine(root);
  if (F.calmo) document.documentElement.classList.add('calmo');
  root.insertAdjacentHTML('beforeend', '<svg width="0" height="0" style="position:absolute" aria-hidden="true"><filter id="rgb" x="-5%" y="0" width="110%" height="100%" color-interpolation-filters="sRGB"><feColorMatrix in="SourceGraphic" type="matrix" values="1 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 1 0" result="r"/><feOffset id="rgb-r" in="r" dx="0" result="r2"/><feColorMatrix in="SourceGraphic" type="matrix" values="0 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0" result="gb"/><feOffset id="rgb-gb" in="gb" dx="0" result="gb2"/><feBlend in="r2" in2="gb2" mode="screen"/></filter></svg>');
  return new F.Dito(root);
};

/* ---------- mini player (Cerca e Fonoteca) ---------- */
F.Mini = class {
  constructor(el) {
    this.el = el;
    this.cop = new F.CopertinaViva(el.querySelector('.cv'), 46, { raggio: 2, dur: 700 });
    this.sint = new F.Sintonia(el.querySelector('.sint'));
    this.barra = el.querySelector('.fatto'); this.tasto = el.querySelector('.tp');
    this.tit = el.querySelector('.tt'); this.art = el.querySelector('.ta');
    F.lettore.su((b, nuovo) => this.imposta(b, nuovo));
    this.imposta(F.lettore.brano, false);
  }
  imposta(b, nuovo) {
    this.P = F.pal(b.cop);
    this.el.style.setProperty('--tinta', F.rgba(this.P[1], .34));
    this.tasto.querySelector('i').dataset.i = F.lettore.suona ? 'pausa' : 'play'; F.disegnaIcone(this.tasto);
    if (!nuovo && this.cop.cur) return;
    this.cop.imposta(b.cop, nuovo); if (nuovo) this.sint.scuoti();
    const swap = () => { this.tit.textContent = b.titolo; this.art.textContent = b.artista; };
    if (nuovo) { F.cambiaTesto(this.tit.parentNode, swap); } else swap();
  }
  disegna(now, liv) {
    this.cop.disegna(now); this.sint.disegna(now, liv, this.P);
    const b = F.lettore.brano; this.barra.style.width = (F.lettore.pos / b.durata * 100).toFixed(2) + '%';
  }
};
F.cambiaTesto = function (el, swap) {
  if (F.calmo) { el.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 150 }).onfinish = () => { swap(); el.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 250 }); }; return; }
  el.animate([{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateY(-4px)' }], { duration: 170, easing: 'ease-in' }).onfinish = () => {
    swap();
    el.animate([
      { opacity: 0, transform: 'translateX(5px)', textShadow: '-3px 0 rgba(255,46,140,.9), 3px 0 rgba(46,230,255,.9)' },
      { opacity: 1, transform: 'translateX(-2px)', textShadow: '-2px 0 rgba(255,46,140,.6), 2px 0 rgba(46,230,255,.6)', offset: .35 },
      { opacity: 1, transform: 'none', textShadow: '0 0 rgba(255,46,140,0), 0 0 rgba(46,230,255,0)' }], { duration: 420, easing: 'ease-out' });
  };
};
})();
