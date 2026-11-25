/* Fonoteca "Neon": motore comune delle tre schermate.
   Tiene il tempo, simula il livello audio, gestisce il cambio di brano (insegna che si spegne e si riaccende),
   disegna le copertine in bicromia e muove il dito della dimostrazione. */
window.Neon = (function () {
  const RM = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const root = document.documentElement;

  /* ---------- brani (nomi inventati) ---------- */
  const B = {
    insegna:  { fnt: '0042', titolo: 'Insegna rossa',       artista: 'Lucio Vela',        album: 'Ultima corsa', anno: 2025, durata: '3:48', sec: 228, c1: '#FF2E9A', c2: '#22E4FF', tipo: 'volto' },
    lucciole: { fnt: '0038', titolo: 'Lucciole al casello', artista: 'Lucio Vela',        album: 'Ultima corsa', anno: 2025, durata: '4:05', sec: 245, c1: '#FFB23D', c2: '#8A5CFF', tipo: 'profilo' },
    corsia:   { fnt: '0033', titolo: 'Corsia di sorpasso',  artista: 'Lucio Vela, Mira Solenne', album: 'Luci basse', anno: 2023, durata: '3:21', sec: 201, c1: '#FF5A5F', c2: '#2EF2C4', tipo: 'freccia' },
    piscine:  { fnt: '0041', titolo: 'Piscine di notte',    artista: 'Mira Solenne',      album: 'Cloro',        anno: 2024, durata: '4:12', sec: 252, c1: '#FF6A3D', c2: '#8A5CFF', tipo: 'palma' },
    fari:     { fnt: '0040', titolo: 'Fari sul Tevere',     artista: 'Gli Ultravioletti', album: 'Lungotevere',  anno: 2024, durata: '3:05', sec: 185, c1: '#C6FF3A', c2: '#3D7BFF', tipo: 'auto' },
    mani:     { fnt: '0039', titolo: 'Mani alzate',         artista: 'Kasa Dorea',        album: 'Luci basse',   anno: 2023, durata: '3:57', sec: 237, c1: '#FF5A5F', c2: '#2EF2C4', tipo: 'mano' },
  };

  /* ---------- copertine: soggetto illuminato da due lati (bicromia al neon) ---------- */
  let uid = 0;
  const SOGG = {
    volto: '<path d="M10 100C12 83 27 75 42 72L43 58L57 58L58 72C73 75 88 83 90 100Z"/><ellipse cx="50" cy="47" rx="17" ry="20"/><path d="M32 38C32 24 41 18 51 18C61 18 69 24 69 36Z"/><path d="M29 38.5L77 36C81 36 83 38.5 80 40.5L31 42Z"/>',
    profilo: '<path d="M22 100L26 80C18 72 16 58 18 48C20 28 34 16 52 16C66 16 74 24 76 36L76 42C77 45 80 49 83 54L78 57L79 61L76 63L78 66L75 68C75 73 72 75 66 75L60 76L60 86C62 92 66 96 70 100Z"/>',
    palma: '<path d="M55 100C53 84 50 66 52 47L56 47C55 66 58 84 61 100Z"/><path d="M53 47C43 37 29 36 17 44C31 40 43 42 53 49Z"/><path d="M53 47C47 33 37 26 25 25C38 30 46 38 52 49Z"/><path d="M53 47C57 33 67 26 80 27C67 32 59 39 54 49Z"/><path d="M53 47C63 39 77 38 88 46C75 42 63 44 54 49Z"/><path d="M53 47C55 40 53 30 48 21C57 29 57 39 55 48Z"/><rect x="0" y="94" width="100" height="6"/>',
    auto: '<path d="M5 76L7 63C8 58 13 56 19 55L30 54L40 44C43 41 47 40 52 40L66 40C70 40 73 42 76 45L84 54L90 56C94 57 96 60 96 64L96 76Z"/><rect x="0" y="80" width="100" height="20"/>',
    mano: '<rect x="36" y="27" width="7.5" height="38" rx="3.7"/><rect x="45" y="20" width="7.5" height="44" rx="3.7"/><rect x="54" y="23" width="7.5" height="42" rx="3.7"/><rect x="63" y="32" width="6.5" height="32" rx="3.2"/><rect x="25" y="50" width="7.5" height="24" rx="3.7" transform="rotate(-38 29 62)"/><path d="M35 58L70 58L69 76C68 82 64 86 58 86L46 86C40 86 36 82 35 76Z"/><rect x="42" y="84" width="22" height="16"/>',
    microfono: '<rect x="37" y="12" width="26" height="36" rx="13"/><rect x="35" y="40" width="30" height="5" rx="2"/><path d="M42 47L58 47L54 70L46 70Z"/><rect x="48" y="70" width="4" height="22"/><ellipse cx="50" cy="94" rx="17" ry="4"/>',
  };
  const TUBI = {
    freccia: 'M16 58L58 58L58 42L86 66L58 90L58 74L16 74Z',
    onde: 'M14 86A10 10 0 0 1 24 76M14 86A22 22 0 0 1 36 64M14 86A34 34 0 0 1 48 52M14 86A46 46 0 0 1 60 40M14 86A58 58 0 0 1 72 28',
  };
  function cover(tipo, c1, c2) {
    const id = 'n' + (uid++);
    const defs = `<defs>
      <radialGradient id="${id}b" cx="50%" cy="42%" r="78%"><stop offset="0" stop-color="#1D1150"/><stop offset="1" stop-color="#06041A"/></radialGradient>
      <radialGradient id="${id}l" cx="0" cy="22%" r="85%"><stop offset="0" stop-color="${c1}" stop-opacity=".8"/><stop offset=".55" stop-color="${c1}" stop-opacity=".12"/><stop offset="1" stop-color="${c1}" stop-opacity="0"/></radialGradient>
      <radialGradient id="${id}r" cx="100%" cy="78%" r="85%"><stop offset="0" stop-color="${c2}" stop-opacity=".7"/><stop offset=".55" stop-color="${c2}" stop-opacity=".1"/><stop offset="1" stop-color="${c2}" stop-opacity="0"/></radialGradient>
      <linearGradient id="${id}s" x1="0" x2="1" y1="0" y2="0"><stop offset="0" stop-color="${c1}" stop-opacity=".95"/><stop offset=".2" stop-color="${c1}" stop-opacity=".6"/><stop offset=".42" stop-color="${c1}" stop-opacity="0"/><stop offset=".6" stop-color="${c2}" stop-opacity="0"/><stop offset=".8" stop-color="${c2}" stop-opacity=".55"/><stop offset="1" stop-color="${c2}" stop-opacity=".95"/></linearGradient>
      <linearGradient id="${id}e" x1="0" x2="1" y1="0" y2="0"><stop offset="0" stop-color="#FFE9F6"/><stop offset=".25" stop-color="${c1}"/><stop offset=".5" stop-color="${c1}" stop-opacity="0"/><stop offset=".75" stop-color="${c2}"/><stop offset="1" stop-color="#E9FDFF"/></linearGradient>
      <linearGradient id="${id}f" x1="0" y1="0" x2="0" y2="1"><stop offset=".5" stop-color="${c1}" stop-opacity="0"/><stop offset="1" stop-color="${c1}" stop-opacity=".42"/></linearGradient>
    </defs>`;
    let corpo;
    if (SOGG[tipo]) {
      corpo = SOGG[tipo].match(/<[^>]+\/>/g).map(e => `<g fill="#0B0824">${e}</g><g fill="url(#${id}s)">${e}</g><g fill="none" stroke="url(#${id}e)" stroke-width=".9" stroke-opacity=".9" stroke-linejoin="round">${e}</g>`).join('');
      if (tipo === 'auto') corpo += `<path d="M95 60L100 52L100 72Z" fill="${c2}" opacity=".55"/><circle cx="24" cy="76" r="9" fill="#05030F" stroke="${c1}" stroke-width="1.4"/><circle cx="78" cy="76" r="9" fill="#05030F" stroke="${c2}" stroke-width="1.4"/><path d="M0 80H100" stroke="${c2}" stroke-width=".8" opacity=".7"/>`;
      if (tipo === 'microfono') corpo += `<path d="M40 22H60M39 28H61M39 34H61" stroke="#07051A" stroke-width="1.6"/>`;
    } else {
      const d = TUBI[tipo];
      corpo = `<path d="${d}" fill="none" stroke="${c1}" stroke-width="8" stroke-opacity=".22" stroke-linecap="round" stroke-linejoin="round"/>
        <path d="${d}" fill="none" stroke="${c1}" stroke-width="3.6" stroke-linecap="round" stroke-linejoin="round"/>
        <path d="${d}" fill="none" stroke="#FFF3FA" stroke-width="1.2" stroke-opacity=".9" stroke-linecap="round" stroke-linejoin="round"/>`;
      if (tipo === 'freccia') corpo = `<path d="M10 36H70" stroke="${c2}" stroke-width="2.4" stroke-linecap="round" opacity=".85"/><path d="M10 36H70" stroke="${c2}" stroke-width="7" stroke-opacity=".2" stroke-linecap="round"/>` + corpo;
    }
    return `<svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true">${defs}
      <rect width="100" height="100" fill="url(#${id}b)"/><rect width="100" height="100" fill="url(#${id}l)"/><rect width="100" height="100" fill="url(#${id}r)"/>
      ${corpo}<rect width="100" height="100" fill="url(#${id}f)"/></svg>`;
  }
  /* riempie tutti gli elementi con data-cop="tipo c1 c2" */
  function copertine(scope) {
    (scope || document).querySelectorAll('[data-cop]').forEach(el => {
      const [t, a, b] = el.dataset.cop.split(' ');
      el.innerHTML = cover(t, a || B.insegna.c1, b || B.insegna.c2);
    });
  }

  /* ---------- icone ---------- */
  const I = (d, s = 24, extra = '') => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" ${extra}>${d}</svg>`;
  const ICO = {
    cerca: s => I('<circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5l5 5"/>', s),
    playlist: s => I('<path d="M4 6h11M4 11h11M4 16h6"/><path d="M18 5v11"/><circle cx="16" cy="17" r="2.4"/>', s),
    fonoteca: s => I('<rect x="3.5" y="4" width="17" height="5.5" rx="1.5"/><path d="M5 9.5v10h14v-10"/><path d="M10 13.5h4"/>', s),
    coda: s => I('<path d="M4 6h16M4 11h16M4 16h8"/><path d="M15.5 14v6l5-3z" fill="currentColor"/>', s),
    piu: s => `<svg width="${s||22}" height="${s||22}" viewBox="0 0 24 24" fill="currentColor"><circle cx="5" cy="12" r="1.8"/><circle cx="12" cy="12" r="1.8"/><circle cx="19" cy="12" r="1.8"/></svg>`,
    play: s => `<svg width="${s||22}" height="${s||22}" viewBox="0 0 24 24" fill="currentColor"><path d="M8 5.2v13.6c0 .8.9 1.3 1.6.9l10.6-6.8c.6-.4.6-1.4 0-1.8L9.6 4.3C8.9 3.9 8 4.4 8 5.2z"/></svg>`,
    pausa: s => `<svg width="${s||22}" height="${s||22}" viewBox="0 0 24 24" fill="currentColor"><rect x="6" y="4.5" width="4.4" height="15" rx="1.3"/><rect x="13.6" y="4.5" width="4.4" height="15" rx="1.3"/></svg>`,
    offline: s => I('<path d="M12 4v10M7.5 9.8L12 14.3l4.5-4.5M5.5 19h13"/>', s || 14),
  };

  /* barra di stato */
  const STATO = `<div class="stato"><span>21:47</span><span class="icone">
    <svg width="16" height="12" viewBox="0 0 16 12" fill="currentColor"><rect x="0" y="8" width="3" height="4" rx="1"/><rect x="4.3" y="5.5" width="3" height="6.5" rx="1"/><rect x="8.6" y="3" width="3" height="9" rx="1"/><rect x="12.9" y="0" width="3" height="12" rx="1"/></svg>
    <svg width="24" height="12" viewBox="0 0 24 12"><rect x=".5" y=".5" width="20" height="11" rx="3" fill="none" stroke="currentColor" opacity=".6"/><rect x="2" y="2" width="13" height="8" rx="1.6" fill="currentColor"/><rect x="21.5" y="4" width="2" height="4" rx="1" fill="currentColor" opacity=".6"/></svg></span></div>`;
  const SCENA = `<div class="scena"><div class="alone v"></div><div class="alone a"></div><div class="alone b"></div><div class="fascio sx"></div><div class="fascio dx"></div></div><div class="grana"></div>`;

  /* ---------- stato e tempo ---------- */
  const st = { t: 0, dt: 0, L: 1, lv: 0, play: 1, playing: true, trans: null, spin: 1, brano: B.insegna };
  function setColori(b) { root.style.setProperty('--c1', b.c1); root.style.setProperty('--c2', b.c2); }

  /* livello audio simulato: cassa a 112 bpm, charleston, un po' di variazione */
  const BEAT = 60 / 112;
  function livello(t) {
    const ph = (t % BEAT) / BEAT;
    const cassa = Math.exp(-ph * 5.2);
    const ph2 = ((t + BEAT / 2) % BEAT) / BEAT;
    const rullante = (Math.floor((t + BEAT / 2) / BEAT) % 2 ? .45 : .15) * Math.exp(-ph2 * 8);
    const hat = .07 * (.5 + .5 * Math.sin(t * Math.PI * 4 / BEAT));
    const frase = .1 * Math.sin(t * .9) + .06 * Math.sin(t * 2.3);
    return Math.max(0, Math.min(1, .14 + .6 * cassa + rullante + hat + frase));
  }
  /* bande per i raggi dello spettro attorno al disco */
  function banda(i, n, t, lv) {
    const a = i / n * Math.PI * 2;
    const forma = .5 + .5 * Math.sin(a * 3 + t * 1.3) * Math.cos(a * 2 - t * .7);
    const fine = .5 + .5 * Math.sin(a * 11 + t * 6.1 + Math.sin(t * 2 + i));
    return lv * (.25 + .55 * forma + .2 * fine);
  }

  /* l'insegna: sequenze di sfarfallio (tempo in s, luce 0..1) */
  const SPEGNI = RM ? [[0, 1], [.3, 0]] : [[0, 1], [.04, .3], [.08, .85], [.13, .12], [.19, .55], [.26, 0]];
  const ACCENDI = RM ? [[0, 0], [.45, 1]] : [[0, 0], [.1, 0], [.12, .9], [.17, .05], [.26, .08], [.28, 1], [.34, .4], [.4, 1], [.62, .85], [.7, 1]];
  const PAUSA_BUIO = .1;
  function campiona(seq, x) {
    if (x <= seq[0][0]) return seq[0][1];
    for (let i = 1; i < seq.length; i++) if (x <= seq[i][0]) {
      const [t0, v0] = seq[i - 1], [t1, v1] = seq[i];
      return v0 + (v1 - v0) * (x - t0) / (t1 - t0);
    }
    return seq[seq.length - 1][1];
  }
  const durSpegni = SPEGNI[SPEGNI.length - 1][0], durAccendi = ACCENDI[ACCENDI.length - 1][0];
  /* cambio di brano: al buio si scambiano colori e contenuti, poi l'insegna si riaccende */
  function cambia(b, alBuio) { st.trans = { t0: st.t, b, alBuio, fatto: false }; }

  /* ---------- dimostrazione: eventi su un ciclo ---------- */
  let LOOP = 12, eventi = [], perFrame = [], prev = -1, t0 = null, lastT = 0;
  function ciclo(sec, lista) { LOOP = sec; eventi = lista.sort((a, b) => a[0] - b[0]); }
  function ogniFrame(fn) { perFrame.push(fn); }

  function frame(now) {
    if (t0 === null) t0 = now;
    const t = (now - t0) / 1000;
    st.dt = Math.min(.05, Math.max(0, t - lastT)); lastT = t; st.t = t;
    const lt = t % LOOP;
    if (prev >= 0) {
      for (const [et, fn] of eventi) {
        if ((prev < lt && et > prev && et <= lt) || (prev > lt && (et > prev || et <= lt))) fn();
      }
    } else for (const [et, fn] of eventi) if (et <= lt) fn();
    prev = lt; st.lt = lt;

    st.play += ((st.playing ? 1 : 0) - st.play) * Math.min(1, st.dt * 3.5);
    st.lv += (livello(t) * st.play - st.lv) * Math.min(1, st.dt * 30);
    let L = .3 + .7 * st.play;          // in pausa l'insegna resta in penombra
    if (st.trans) {
      const x = t - st.trans.t0;
      if (x < durSpegni) L *= campiona(SPEGNI, x);
      else {
        if (!st.trans.fatto) { st.trans.fatto = true; st.brano = st.trans.b; setColori(st.trans.b); st.trans.alBuio && st.trans.alBuio(st.trans.b); }
        const y = x - durSpegni - PAUSA_BUIO;
        L *= y < 0 ? 0 : campiona(ACCENDI, y);
        if (y > durAccendi) st.trans = null;
      }
    }
    st.L = L;
    root.style.setProperty('--L', L.toFixed(3));
    root.style.setProperty('--lv', st.lv.toFixed(3));
    for (const fn of perFrame) fn(st);
  }
  /* Fermo immagine: se Chrome stampa la pagina senza disegnare fotogrammi (screenshot headless a tempo virtuale),
     la dimostrazione si ferma e resta lo stato di riposo della schermata, pulito, con la luce accesa. */
  let fermo = false, ultimoRaf = 0, ripresa = 0;
  function giro(now) {
    ultimoRaf = performance.now();
    if (fermo && ++ripresa > 5) fermo = false;   // se i fotogrammi riprendono davvero, riparte la dimostrazione
    if (!fermo) frame(now);
    requestAnimationFrame(giro);
  }
  const controllo = setInterval(() => {
    if (!ultimoRaf) return;
    if (st.t > 6) { clearInterval(controllo); return; }        // la pagina si muove: niente fermo immagine
    if (fermo || performance.now() - ultimoRaf < 1000) return; // fotogrammi fermi da un secondo: e' una stampa
    fermo = true; ripresa = 0;
    document.getAnimations().forEach(a => a.cancel());
    document.querySelectorAll('.dito, .onda').forEach(e => e.remove());
    st.trans = null; st.L = 1; st.lv = .6; st.play = 1; st.t = 1.2; st.dt = 0;
    root.style.setProperty('--L', '1'); root.style.setProperty('--lv', '.6');
    for (const fn of perFrame) fn(st);
  }, 50);

  /* ---------- il dito ---------- */
  function tocca(el, fn, opz = {}) {
    const sch = document.querySelector('.schermo');
    const r = el.getBoundingClientRect(), s = sch.getBoundingClientRect();
    const x = r.left - s.left + r.width / 2 + (opz.dx || 0), y = r.top - s.top + r.height / 2 + (opz.dy || 0);
    const d = document.createElement('div'); d.className = 'dito';
    d.style.left = (x - 23) + 'px'; d.style.top = (y - 23) + 'px'; sch.appendChild(d);
    d.animate([
      { opacity: 0, transform: 'translate(30px,44px) scale(1.15)' },
      { opacity: 1, transform: 'translate(0,0) scale(1)', offset: .42 },
      { opacity: 1, transform: 'translate(0,0) scale(.78)', offset: .54 },
      { opacity: 1, transform: 'translate(0,0) scale(1)', offset: .68 },
      { opacity: 0, transform: 'translate(14px,30px) scale(1.05)' }], { duration: 1100, easing: 'ease-out' }).onfinish = () => d.remove();
    setTimeout(() => {
      if (fermo) return;
      const o = document.createElement('div'); o.className = 'onda';
      o.style.left = (x - 30) + 'px'; o.style.top = (y - 30) + 'px'; sch.appendChild(o);
      o.animate([{ opacity: .95, transform: 'scale(.35)' }, { opacity: 0, transform: 'scale(1.9)' }], { duration: 620, easing: 'cubic-bezier(.2,.7,.3,1)' }).onfinish = () => o.remove();
      el.classList.add('premuto'); setTimeout(() => el.classList.remove('premuto'), 200);
      fn && fn();
    }, 560);
  }

  /* barra schede con il tubo al neon che scorre */
  function schede(attiva) {
    const nomi = ['cerca', 'playlist', 'fonoteca', 'coda'], et = ['Cerca', 'Playlist', 'Fonoteca', 'Coda'];
    return `<nav class="schede"><span class="tubo"></span>${nomi.map((n, i) => `<button class="scheda${n === attiva ? ' attiva' : ''}" data-s="${n}">${ICO[n](24)}${et[i]}</button>`).join('')}</nav>`;
  }
  function posaTubo(nav) {
    const a = nav.querySelector('.scheda.attiva'), tubo = nav.querySelector('.tubo');
    tubo.style.left = (a.offsetLeft + a.offsetWidth / 2 - 14) + 'px';
  }
  function attivaScheda(nav, nome) {
    nav.querySelectorAll('.scheda').forEach(s => s.classList.toggle('attiva', s.dataset.s === nome));
    posaTubo(nav);
  }

  function avvia() { setColori(st.brano); requestAnimationFrame(giro); }

  return { RM, B, st, cover, copertine, ICO, STATO, SCENA, setColori, cambia, ciclo, ogniFrame, tocca, schede, posaTubo, attivaScheda, avvia, banda, BEAT };
})();
