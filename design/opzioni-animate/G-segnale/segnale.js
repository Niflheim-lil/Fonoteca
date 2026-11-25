/* G · Segnale: motore comune delle tre schermate.
   Copertine retinate o pixelate, oscilloscopio, glitch del cambio brano, statico di fondo, dito della demo.
   Tutto si traduce in Compose: Canvas/DrawScope per tracce e copertine, shader AGSL per righe, statico e glitch. */
(function () {
  const RIDOTTO = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const hex = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16));
  const FREDDA = ['#02040A', '#0A1B5C', '#1C4BD8', '#3AA0FF', '#5CF2FF', '#E8FCFF'].map(hex);
  const CALDA = ['#02040A', '#5E1604', '#C23C0E', '#FF6B2C', '#FFC9A0'].map(hex);
  const BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5].map(v => (v + .5) / 16);
  const cl = v => v < 0 ? 0 : v > 1 ? 1 : v;
  const fr = v => v - Math.floor(v);
  function rng(seed) { let s = (seed * 2654435761) >>> 0 || 7; return () => { s ^= s << 13; s ^= s >>> 17; s ^= s << 5; return (s >>> 0) / 4294967296; }; }

  /* ---------- motivi delle copertine: (x,y) in 0..1 -> [luminosita', caldo] ---------- */
  const lucciolePunti = (() => { const r = rng(11), p = []; for (let i = 0; i < 16; i++) p.push([.06 + r() * .88, .2 + r() * .5, .4 + r() * .6]); return p; })();
  const MOTIVI = {
    sole(x, y) {
      const oriz = .7, cx = .5, cy = .5, R = .27, d = Math.hypot(x - cx, (y - cy) * 1.02);
      if (y < oriz) {
        if (d < R) {
          const k = (y - (cy - .04)) / (oriz - cy + .04);
          if (k > 0 && fr(y * 26) < k * .75) return [.04, false];
          return [cl(1.02 - (y - (cy - R)) / (2 * R) * .55), true];
        }
        return [.06 + .3 * (y / oriz) + .32 * Math.exp(-(d - R) * 9), false];
      }
      const z = 1 / (y - oriz + .03);
      if (fr(z * .55) < .16 || fr((x - .5) * z * .9) < .07) return [.62, false];
      if (Math.abs(x - .5) < .2 * (1 - (y - oriz) * 1.6) && fr(y * 60) < .45) return [.55, true];
      return [.05 + .08 * (y - oriz), false];
    },
    lucciole(x, y) {
      const colle = .7 + .06 * Math.sin(x * 6 + 1) + .03 * Math.sin(x * 17);
      if (y > colle) return [.03 + .06 * (y > colle + .12 ? 1 : 0), false];
      let l = .1 + .24 * y;
      const lun = Math.hypot(x - .78, y - .2), lun2 = Math.hypot(x - .74, y - .18);
      if (lun < .085 && lun2 > .075) l = .95;
      for (const [px, py, s] of lucciolePunti) { const q = (x - px) ** 2 + (y - py) ** 2; l += s * (.95 * Math.exp(-q / .00045) + .22 * Math.exp(-q / .004)); }
      return [cl(l), false];
    },
    anelli(x, y) {
      const d = Math.hypot(x - .38, y - .42), s = x + y;
      let l = (.5 + .5 * Math.cos(d * 58)) * Math.exp(-d * 1.5) * .98;
      if (s > 1.22 && s < 1.44) l = 1 - l * .6;
      return [cl(l + .04), false];
    },
    ritratto(x, y) {
      const testa = ((x - .5) / .19) ** 2 + ((y - .4) / .24) ** 2 < 1;
      const collo = Math.abs(x - .5) < .08 && y > .55 && y < .74;
      const spalle = ((x - .5) / .46) ** 2 + ((y - 1.04) / .33) ** 2 < 1;
      if (testa || collo || spalle) return [cl(.1 + .82 * cl((x - .33) / .42)), false];
      const h = Math.hypot(x - .5, y - .42);
      return [.08 + .55 * Math.exp(-((h - .33) ** 2) / .0016) + .1 * (1 - y), false];
    },
    tunnel(x, y) {
      const dx = x - .5, dy = y - .5, r = Math.hypot(dx, dy), a = Math.atan2(dy, dx);
      let l = .5 + .5 * Math.sin(2.4 / (r + .04));
      l *= .55 + .45 * (Math.sin(a * 8) > 0 ? 1 : 0);
      return [cl(l * Math.min(1, r * 3.2)), false];
    },
    moire(x, y) { return [cl(.5 + .26 * Math.sin(x * 46 + Math.sin(y * 5) * 4) + .26 * Math.sin(y * 44 + Math.sin(x * 4) * 4)), false]; },
    onda(x, y) {
      for (let k = 0; k < 6; k++) { const yy = .5 + .19 * Math.sin(x * 7 + k * .55) * (1 - k * .1) + (k - 2.5) * .045; if (Math.abs(y - yy) < .013) return [.95 - k * .11, false]; }
      return [.06 + .12 * y, false];
    },
    nastro(x, y) {
      const corpo = x > .12 && x < .88 && y > .28 && y < .72, fin = x > .3 && x < .7 && y > .43 && y < .59;
      for (const cx of [.38, .62]) { const d = Math.hypot(x - cx, y - .51); if (d < .062) return [d < .02 ? .1 : (fr(Math.atan2(y - .51, x - cx) / 1.047) < .25 ? .3 : .92), false]; }
      if (fin) return [.08, false];
      if (corpo) return [y > .31 && y < .38 ? .78 : .34, false];
      return [.05 + .08 * Math.sin(x * 40) * Math.sin(y * 40), false];
    },
    monte(x, y) {
      const cima = .3 + Math.abs(x - .5) * 1.1;
      if (y > cima) return [x < .5 ? (fr(y * 22) < .5 ? .78 : .3) : .16 + .1 * y, false];
      return [.08 + .35 * y + (fr(x * 9 + y * 3) < .03 ? .5 : 0), false];
    },
    griglia(x, y) {
      const o = .46;
      if (y > o) { const z = 1 / (y - o + .02); return [fr(z * .5) < .12 || fr((x - .5) * z * .7) < .06 ? .85 : .07, false]; }
      return [.06 + .5 * Math.exp(-((y - o) ** 2) / .004) + (fr(Math.sin(x * 97 + y * 31) * 433) > .985 ? .9 : 0), false];
    },
  };

  /* ---------- rendering: "pixel" (retinatura ordinata) o "retino" (puntini) ---------- */
  const cache = {};
  function copertina(motivo, stile = 'pixel', ris = 106) {
    const key = motivo + stile + ris;
    if (cache[key]) return cache[key];
    const f = MOTIVI[motivo];
    let base;
    if (stile === 'pixel') {
      base = document.createElement('canvas'); base.width = base.height = ris;
      const ctx = base.getContext('2d'), img = ctx.createImageData(ris, ris);
      for (let j = 0; j < ris; j++) for (let i = 0; i < ris; i++) {
        const [l, caldo] = f((i + .5) / ris, (j + .5) / ris), pal = caldo ? CALDA : FREDDA;
        const v = l * (pal.length - 1) + (BAYER[(j & 3) * 4 + (i & 3)] - .5) * .95;
        const c = pal[Math.max(0, Math.min(pal.length - 1, Math.round(v)))], o = (j * ris + i) * 4;
        img.data[o] = c[0]; img.data[o + 1] = c[1]; img.data[o + 2] = c[2]; img.data[o + 3] = 255;
      }
      ctx.putImageData(img, 0, 0);
    } else {
      const S = ris; base = document.createElement('canvas'); base.width = base.height = S;
      const ctx = base.getContext('2d'), n = Math.round(S / 7), k = S / n;
      ctx.fillStyle = '#071A57'; ctx.fillRect(0, 0, S, S);
      for (let j = 0; j < n; j++) for (let i = 0; i < n; i++) {
        const [l, caldo] = f((i + .5) / n, (j + .5) / n), r = k * .64 * Math.sqrt(cl(l));
        if (r < .4) continue;
        ctx.fillStyle = caldo ? '#FF6B2C' : l > .8 ? '#E8FCFF' : '#5CF2FF';
        const q = Math.round(r * 1.7); ctx.fillRect(Math.round((i + .5) * k - q / 2), Math.round((j + .5) * k - q / 2), q, q);   // retino a quadretti, come il mosaico del televideo
      }
    }
    const canali = ['r', 'g', 'b'].map((_, ci) => {
      const c = document.createElement('canvas'); c.width = base.width; c.height = base.height;
      const x = c.getContext('2d'); x.drawImage(base, 0, 0);
      const d = x.getImageData(0, 0, c.width, c.height);
      for (let p = 0; p < d.data.length; p += 4) for (let q = 0; q < 3; q++) if (q !== ci) d.data[p + q] = 0;
      x.putImageData(d, 0, 0); return c;
    });
    return (cache[key] = { base, canali, stile });
  }

  /* copertina viva su un canvas: respira col ritmo, e al cambio brano si strappa */
  class Schermino {
    constructor(canvas, cov) {
      this.c = canvas; this.x = canvas.getContext('2d'); this.cov = cov; this.vecchia = null; this.g0 = -1; this.dur = 520;
      const r = canvas.getBoundingClientRect(); canvas.width = Math.round(r.width); canvas.height = Math.round(r.height);
      this.x.imageSmoothingEnabled = false; this.seme = 1;
    }
    cambia(cov, dur = 520) { this.vecchia = this.cov; this.cov = cov; this.g0 = performance.now(); this.dur = dur; this.seme++; }
    get inGlitch() { return this.g0 >= 0 && performance.now() - this.g0 < this.dur; }
    disegna(t, lvl) {
      const { x, c } = this, W = c.width, H = c.height, now = performance.now();
      x.imageSmoothingEnabled = false; x.globalAlpha = 1; x.globalCompositeOperation = 'source-over';
      x.fillStyle = '#02040A'; x.fillRect(0, 0, W, H);
      const p = this.g0 >= 0 ? (now - this.g0) / this.dur : 2;
      if (p < 1) {
        if (RIDOTTO) {   // versione calma: dissolvenza
          x.drawImage(this.vecchia.base, 0, 0, W, H); x.globalAlpha = p; x.drawImage(this.cov.base, 0, 0, W, H); x.globalAlpha = 1; return;
        }
        const cov = p < .5 ? this.vecchia : this.cov, I = Math.sin(p * Math.PI), r = rng(this.seme * 97 + Math.floor(now / 45));
        const scivola = I > .55 ? Math.floor(r() * H * .35 * I) : 0, dx = Math.round(W * .045 * I);
        x.globalCompositeOperation = 'lighter';
        [-dx, 0, dx].forEach((o, i) => { x.drawImage(cov.canali[i], o, -scivola, W, H); if (scivola) x.drawImage(cov.canali[i], o, H - scivola, W, H); });
        x.globalCompositeOperation = 'source-over';
        for (let i = 0; i < 7; i++) {   // strappi orizzontali
          const y0 = Math.floor(r() * H), h = 3 + Math.floor(r() * H * .09), off = Math.round((r() - .5) * W * .45 * I);
          x.drawImage(c, 0, y0, W, h, off, y0, W, h);
        }
        const nn = Math.floor(260 * I);   // rumore
        for (let i = 0; i < nn; i++) { x.fillStyle = r() < .5 ? '#E8FCFF' : r() < .5 ? '#5CF2FF' : '#02040A'; x.fillRect(r() * W, r() * H, 1 + r() * 4, 1 + r() * 2); }
        for (let i = 0; i < 3 * I; i++) { x.fillStyle = 'rgba(232,252,255,.35)'; x.fillRect(0, r() * H, W, 1 + r() * 3); }
        const lampo = Math.max(0, 1 - Math.abs(p - .5) * 7);
        if (lampo) { x.fillStyle = `rgba(232,252,255,${lampo * .7})`; x.fillRect(0, 0, W, H); }
        return;
      }
      x.drawImage(this.cov.base, 0, 0, W, H);
      if (!RIDOTTO) {
        x.globalCompositeOperation = 'lighter'; x.globalAlpha = lvl * .2; x.drawImage(this.cov.base, 0, 0, W, H);
        x.globalAlpha = 1; x.globalCompositeOperation = 'source-over';
        const ph = t % 5.3;   // microstrappo occasionale, solo sulla copertina
        if (ph < .09) { const y0 = Math.floor(H * (.3 + .4 * fr(t * .37))), h = Math.floor(H * .05); x.drawImage(c, 0, y0, W, h, Math.round(W * .03), y0, W, h); }
      }
    }
  }

  /* ---------- livello audio simulato (nell'app arriva dal motore audio, senza microfono) ---------- */
  const BATTITO = 60 / 112;
  function livello(t) {
    const ph = (t % BATTITO) / BATTITO, ph2 = ((t + BATTITO / 2) % BATTITO) / BATTITO;
    const cassa = Math.exp(-ph * 6.5), piatti = .28 * Math.exp(-ph2 * 11), fondo = .22 + .1 * Math.sin(t * .8) + .06 * Math.sin(t * 2.3);
    return cl(fondo + .55 * cassa + piatti);
  }

  /* ---------- oscilloscopio con persistenza del fosforo ---------- */
  class Oscillo {
    constructor(canvas, { colore = '#3DFFB0', spessore = 2, guadagno = 1, freq = 1 } = {}) {
      this.c = canvas; this.x = canvas.getContext('2d'); this.o = { colore, spessore, guadagno, freq };
      const r = canvas.getBoundingClientRect(), d = devicePixelRatio || 1;
      canvas.width = Math.round(r.width * d); canvas.height = Math.round(r.height * d); this.x.scale(d, d); this.W = r.width; this.H = r.height;
    }
    disegna(t, lvl, suona, disturbo = 0) {
      const { x, W, H, o } = this;
      x.globalCompositeOperation = 'destination-out'; x.fillStyle = `rgba(0,0,0,${RIDOTTO ? 1 : .38})`; x.fillRect(0, 0, W, H);
      x.globalCompositeOperation = 'source-over';
      x.strokeStyle = o.colore; x.lineWidth = o.spessore; x.shadowColor = o.colore; x.shadowBlur = 8; x.lineJoin = 'round';
      x.beginPath();
      const A = suona ? (RIDOTTO ? .18 : .2 + .8 * lvl) * o.guadagno : .02, f = o.freq, T = RIDOTTO ? t * .2 : t;
      for (let i = 0; i <= W; i += 1.5) {
        const u = i / W, env = Math.sin(u * Math.PI) ** .6;
        let v = Math.sin(u * 19 * f + T * 7.1) * .55 + Math.sin(u * 47 * f - T * 11.3) * .28 + Math.sin(u * 7 * f + T * 2.2) * .3;
        if (disturbo) v += (Math.random() - .5) * 2.4 * disturbo;
        const y = H / 2 + v * env * A * H * .46;
        i ? x.lineTo(i, y) : x.moveTo(i, y);
      }
      x.stroke(); x.shadowBlur = 0;
    }
  }

  /* ---------- statico di fondo: puntini che derivano, e strappi durante il glitch ---------- */
  class Statico {
    constructor(canvas) { this.c = canvas; canvas.width = 130; canvas.height = 282; this.x = canvas.getContext('2d'); this.n = 0; this.strappo = 0; this.zona = [0, 1]; }
    disegna(t, lvl) {
      if (RIDOTTO) { if (!this.n++) this.x.clearRect(0, 0, 130, 282); return; }
      if (this.n++ % 2) return;
      const x = this.x; x.clearRect(0, 0, 130, 282);
      for (let i = 0; i < 34; i++) { x.fillStyle = `rgba(92,242,255,${.06 + Math.random() * .18})`; x.fillRect(Math.random() * 130 | 0, Math.random() * 282 | 0, 1, 1); }
      const y = ((t * 9) % 320) - 20;   // fascia di disturbo lenta
      x.fillStyle = `rgba(28,75,216,${.05 + lvl * .05})`; x.fillRect(0, y, 130, 6);
      if (this.strappo > 0) {
        const I = this.strappo;
        for (let k = 0; k < 9 * I; k++) {
          const yy = (this.zona[0] + Math.random() * (this.zona[1] - this.zona[0])) * 282 | 0, h = 1 + Math.random() * 5 | 0;
          for (let i = 0; i < 130; i += 2) { if (Math.random() < .55) { x.fillStyle = Math.random() < .5 ? 'rgba(232,252,255,.34)' : 'rgba(92,242,255,.26)'; x.fillRect(i, yy, 2, h); } }
        }
        x.fillStyle = 'rgba(255,59,92,.18)'; x.fillRect(0, (this.zona[0] + Math.random() * (this.zona[1] - this.zona[0])) * 282, 130, 3);
      }
    }
  }

  /* ---------- dito della demo ---------- */
  function tocca(schermo, el, alPremere, dx = 0, dy = 0) {
    return new Promise(res => {
      const s = schermo.getBoundingClientRect(), r = el.getBoundingClientRect();
      const X = r.left - s.left + r.width / 2 + dx, Y = r.top - s.top + r.height / 2 + dy;
      let d = schermo.querySelector('.dito'); if (!d) { d = document.createElement('div'); d.className = 'dito'; schermo.appendChild(d); }
      d.style.left = X + 'px'; d.style.top = Y + 'px';
      d.animate([{ opacity: 0, transform: 'translate(34px,46px) scale(1.1)' }, { opacity: 1, transform: 'translate(0,0) scale(1)', offset: .45 },
        { opacity: 1, transform: 'scale(.8)', offset: .62 }, { opacity: 1, transform: 'scale(.95)', offset: .78 }, { opacity: 0, transform: 'translate(10px,26px) scale(1.05)' }],
        { duration: 900, easing: 'ease-out', fill: 'forwards' });
      setTimeout(() => {
        el.classList.remove('premuto'); void el.offsetWidth; el.classList.add('premuto');
        const a = document.createElement('div'); a.className = 'anello'; a.style.left = X + 'px'; a.style.top = Y + 'px'; schermo.appendChild(a);
        a.animate([{ transform: 'scale(.6)', opacity: 1 }, { transform: 'scale(4.2)', opacity: 0 }], { duration: 520, easing: 'cubic-bezier(.2,.7,.3,1)', fill: 'forwards' }).onfinish = () => a.remove();
        alPremere && alPremere();
      }, 520);
      setTimeout(res, 900);
    });
  }

  /* ---------- tabellone della demo: eventi [secondo, funzione] ripetuti ogni "periodo" ---------- */
  function ciclo(periodo, eventi) {
    const giro = () => eventi.forEach(([s, f]) => setTimeout(f, s * 1000));
    giro(); setInterval(giro, periodo * 1000);
  }

  /* ---------- icone (tratto quadrato, da televisore) ---------- */
  const P = 'fill="currentColor" stroke="none"';
  // icone a pixel: griglia 12 x 12, ogni "#" e' un quadratino da 2 unita' (niente curve)
  const PIX = {
    play:    ['............', '....#.......', '....##......', '....###.....', '....####....', '....#####...', '....#####...', '....####....', '....###.....', '....##......', '....#.......', '............'],
    pausa:   ['............', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '..###..###..', '............'],
    prec:    ['............', '..#......#..', '..#.....##..', '..#....###..', '..#...####..', '..#..#####..', '..#..#####..', '..#...####..', '..#....###..', '..#.....##..', '..#......#..', '............'],
    succ:    ['............', '..#......#..', '..##.....#..', '..###....#..', '..####...#..', '..#####..#..', '..#####..#..', '..####...#..', '..###....#..', '..##.....#..', '..#......#..', '............'],
    cuore:   ['............', '............', '...##...##..', '..#..#.#..#.', '..#...#...#.', '..#.......#.', '...#.....#..', '....#...#...', '.....#.#....', '......#.....', '............', '............'],
    cuorePieno: ['............', '............', '...##...##..', '..####.####.', '..#########.', '..#########.', '...#######..', '....#####...', '.....###....', '......#.....', '............', '............'],
    puntini: ['............', '............', '............', '............', '............', '.##..##..##.', '.##..##..##.', '............', '............', '............', '............', '............'],
  };
  const ICONE = {
    casuale: '<path d="M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3"/>',
    ripeti: '<path d="M4 12V6h16M17 3l3 3-3 3M20 12v6H4M7 21l-3-3 3-3"/>',
    cerca: '<rect x="4" y="4" width="11" height="11"/><path d="M15 15l5.5 5.5"/>',
    playlist: `<path d="M4 6h11M4 11h11M4 16h7M19 8v9"/><rect x="14" y="15" width="5" height="4" ${P}/>`,
    fonoteca: '<rect x="3.5" y="4" width="4" height="16"/><rect x="9.5" y="4" width="4" height="16"/><path d="M15.6 5.3l3.4-.9 3.1 15.1-3.4.9z"/>',
    coda: `<path d="M4 6h16M4 11h16M4 16h9"/><path d="M16.5 14l4.5 3-4.5 3z" ${P}/>`,
    giu: '<path d="M6 9l6 6 6-6"/>',
    chiudi: '<path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/>',
    testo: '<path d="M5 6h14M5 10h14M5 14h9M5 18h6"/>',
    audio: `<path d="M6 4v16M12 4v16M18 4v16"/><rect x="3.8" y="13" width="4.4" height="3.2" ${P}/><rect x="9.8" y="7" width="4.4" height="3.2" ${P}/><rect x="15.8" y="15" width="4.4" height="3.2" ${P}/>`,
    timer: '<rect x="5" y="7" width="14" height="13"/><path d="M12 10.5v4h3M9.5 3.5h5"/>',
    locale: '<path d="M12 4v10M7.8 10l4.2 4.2 4.2-4.2M5 19.5h14"/>',
    ordina: '<path d="M7 5v14M4 16l3 3 3-3M17 19V5M14 8l3-3 3 3"/>',
    radio: `<rect x="10.5" y="8.5" width="3" height="3" ${P}/><path d="M12 12v9M8.5 21h7M7.5 5.5h-2v9h2M16.5 5.5h2v9h-2M3.5 2.5H1.5v15h2M20.5 2.5h2v15h-2"/>`,
    wifi: `<rect x="3" y="16" width="3" height="4" ${P}/><rect x="8" y="12" width="3" height="8" ${P}/><rect x="13" y="8" width="3" height="12" ${P}/><rect x="18" y="4" width="3" height="16" ${P}/>`,
  };
  function pixel(nome) {
    let r = ''; PIX[nome].forEach((riga, y) => [...riga].forEach((c, x) => { if (c === '#') r += `<rect x="${x * 2}" y="${y * 2}" width="2.02" height="2.02"/>`; }));
    return `<g fill="currentColor">${r}</g>`;
  }
  function icona(nome, size = 24, sw = 2) {
    return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${sw}" stroke-linecap="square" stroke-linejoin="miter" aria-hidden="true">${PIX[nome] ? pixel(nome) : ICONE[nome]}</svg>`;
  }
  function batteria() { return `<svg width="24" height="12" viewBox="0 0 24 12" aria-hidden="true"><rect x=".75" y=".75" width="20" height="10.5" fill="none" stroke="currentColor" stroke-width="1.5"/><rect x="3" y="3" width="13" height="6" fill="currentColor"/><rect x="21.6" y="4" width="2" height="4" fill="currentColor"/></svg>`; }
  function barraStato(ora = '21:42') { return `<div class="stato"><span>${ora}</span><span class="icone">${icona('wifi', 14, 2)}${batteria()}</span></div>`; }

  /* metro del segnale nella testata: 8 tacche che seguono il livello */
  function metro(el) { el.innerHTML = '<b></b>'.repeat(8); const b = [...el.children]; b.forEach((e, i) => e.style.height = (5 + i * 1.8) + 'px');
    return lvl => { const n = Math.round(lvl * 8); b.forEach((e, i) => e.classList.toggle('on', i < n)); }; }

  /* testo che cambia con i canali separati per un istante */
  function sdoppia(el, testo) { el.textContent = testo; el.dataset.t = testo; el.classList.remove('attivo'); void el.offsetWidth; el.classList.add('attivo'); }

  /* numero di catalogo che "cerca la pagina" come il televideo */
  function cercaPagina(el, finale, dur = 420) {
    if (RIDOTTO) { el.textContent = finale; return; }
    const t0 = performance.now();
    (function passo() { const p = (performance.now() - t0) / dur;
      if (p >= 1) { el.textContent = finale; return; }
      el.textContent = finale.split('').map((ch, i) => (p * 4 > i + 1 || !/[0-9]/.test(ch)) ? ch : String(Math.random() * 10 | 0)).join('');
      requestAnimationFrame(passo); })();
  }

  /* ciclo di disegno comune */
  function anima(f) { const t0 = performance.now(); (function g(now) { const t = (now - t0) / 1000; f(t, livello(t)); requestAnimationFrame(g); })(t0); }

  window.SG = { RIDOTTO, copertina, Schermino, Oscillo, Statico, livello, tocca, ciclo, icona, barraStato, metro, sdoppia, cercaPagina, anima, rng };
})();
