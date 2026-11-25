/* F · Cromo: motore comune (fondo di metallo liquido, inclinazione simulata, livello audio, bagliori, dito della demo) */
(function () {
  const C = window.Cromo = {};
  const RID = C.ridotto = matchMedia('(prefers-reduced-motion: reduce)').matches;
  let uid = 0; const id = p => p + (++uid);

  /* ---------- dati inventati ---------- */
  C.BRANI = [
    { t: 'Vetro liquido', a: 'Lucio Selene', al: 'Millennio gentile', anno: 2025, d: '3:48', s: 228, fnt: 42, arte: 0 },
    { t: 'Quattro punte', a: 'Lucio Selene', al: 'Millennio gentile', anno: 2025, d: '4:05', s: 245, fnt: 43, arte: 1 },
    { t: 'Cuore di quarzo', a: 'Mara Quarzo', al: "Pixel d'amore", anno: 2024, d: '2:57', s: 177, fnt: 44, arte: 2 },
    { t: "Bolla d'argento", a: 'Lucio Selene', al: 'Superfici', anno: 2022, d: '3:21', s: 201, fnt: 45, arte: 3 },
  ];
  C.fnt = n => String(n).padStart(4, '0');

  /* ---------- icone ---------- */
  const s = (d, w = 24) => `<svg viewBox="0 0 24 24" width="${w}" height="${w}" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
  C.ICO = {
    cerca: s('<circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5 20 20"/>'),
    playlist: s('<path d="M4 6h11M4 11h11M4 16h6"/><path d="M18 18.5V8l3-1"/><circle cx="16.3" cy="18.5" r="1.9"/>'),
    fonoteca: s('<path d="M5 4v16M9.5 4v16"/><path d="m13.5 5 4.6 14.4"/><path d="M3 20h18"/>'),
    coda: s('<path d="M4 6h16M4 11h10M4 16h7"/><path d="m16 14 5 3-5 3z" fill="currentColor"/>'),
    play: '<svg viewBox="0 0 24 24" width="26" height="26"><path d="M8 5.2v13.6a.8.8 0 0 0 1.2.7l10.6-6.8a.8.8 0 0 0 0-1.4L9.2 4.5A.8.8 0 0 0 8 5.2z" fill="currentColor"/></svg>',
    pausa: '<svg viewBox="0 0 24 24" width="26" height="26"><rect x="6.5" y="5" width="4" height="14" rx="1.2" fill="currentColor"/><rect x="13.5" y="5" width="4" height="14" rx="1.2" fill="currentColor"/></svg>',
    succ: s('<path d="M6 5.5v13l9-6.5z" fill="currentColor"/><path d="M18 5.5v13"/>', 26),
    prec: s('<path d="M18 5.5v13l-9-6.5z" fill="currentColor"/><path d="M6 5.5v13"/>', 26),
    casuale: s('<path d="M3 7h3.5c4 0 6 10 11 10H21"/><path d="M3 17h3.5c1.6 0 2.8-1.5 3.9-3.4M13.6 10.4C14.7 8.5 15.9 7 17.5 7H21"/><path d="m18.5 4.5 2.5 2.5-2.5 2.5M18.5 14.5l2.5 2.5-2.5 2.5"/>'),
    ripeti: s('<path d="M4 11V9.5A3.5 3.5 0 0 1 7.5 6H20"/><path d="m17 3 3 3-3 3"/><path d="M20 13v1.5a3.5 3.5 0 0 1-3.5 3.5H4"/><path d="m7 21-3-3 3-3"/>'),
    cuore: '<svg viewBox="0 0 24 24" width="26" height="26"><path d="M12 20.3s-7.8-4.6-7.8-10.4A4.4 4.4 0 0 1 12 7.4a4.4 4.4 0 0 1 7.8 2.5c0 5.8-7.8 10.4-7.8 10.4z" fill="currentColor"/></svg>',
    altro: s('<circle cx="5.5" cy="12" r="1.3" fill="currentColor"/><circle cx="12" cy="12" r="1.3" fill="currentColor"/><circle cx="18.5" cy="12" r="1.3" fill="currentColor"/>'),
    giu: s('<path d="m5 9 7 7 7-7"/>'),
    testo: s('<path d="M4 6h16M4 11h16M4 16h9"/><path d="M17 15.5h3v3.5h-3z"/>'),
    audio: s('<path d="M6 4v16M12 4v16M18 4v16"/><circle cx="6" cy="14" r="2" fill="#08071A"/><circle cx="12" cy="8" r="2" fill="#08071A"/><circle cx="18" cy="16" r="2" fill="#08071A"/>'),
    chiudi: s('<path d="m7 7 10 10M17 7 7 17"/>'),
    ordina: s('<path d="M7 5v14M4 16l3 3 3-3"/><path d="M13 7h7M13 12h5M13 17h3"/>'),
  };
  /* pixel art: ogni riga e' una stringa, # = pixel acceso */
  C.pix = (righe, px, colore) => {
    const h = righe.length, w = righe[0].length; let r = '';
    righe.forEach((riga, y) => [...riga].forEach((c, x) => { if (c === '#') r += `<rect x="${x}" y="${y}" width="1.02" height="1.02"/>`; }));
    return `<svg viewBox="0 0 ${w} ${h}" width="${w * px}" height="${h * px}" fill="${colore}" shape-rendering="crispEdges">${r}</svg>`;
  };
  C.PIX = {
    offline: ['...#...', '...#...', '...#...', '.#####.', '..###..', '...#...', '#.....#', '#######'],
    clessidra: ['#######', '.#...#.', '..#.#..', '...#...', '..#.#..', '.#.#.#.', '#######'],
    nuvola: ['...###....', '..#...#.#.', '.#.....#.#', '#.........#', '#.........#', '.#########.'].map(r => r.slice(0, 11).padEnd(11, '.')),
  };

  /* ---------- copertine disegnate in SVG ---------- */
  C.arte = function (n) {
    const g = id('g');
    const cromo = `<linearGradient id="${g}c" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff"/><stop offset=".45" stop-color="#C9C5E0"/><stop offset=".52" stop-color="#4C4768"/><stop offset=".6" stop-color="#E8E5F8"/><stop offset="1" stop-color="#8F8AAE"/></linearGradient>`;
    const stella = (cx, cy, r, f) => `<path d="M${cx} ${cy - r}C${cx + r * .09} ${cy - r * .09} ${cx + r * .09} ${cy - r * .09} ${cx + r} ${cy}C${cx + r * .09} ${cy + r * .09} ${cx + r * .09} ${cy + r * .09} ${cx} ${cy + r}C${cx - r * .09} ${cy + r * .09} ${cx - r * .09} ${cy + r * .09} ${cx - r} ${cy}C${cx - r * .09} ${cy - r * .09} ${cx - r * .09} ${cy - r * .09} ${cx} ${cy - r}z" fill="${f}"/>`;
    const k = [
      // 0 Vetro liquido: goccia di cromo su olografico lilla-ciano
      `<linearGradient id="${g}a" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#2A1E6E"/><stop offset=".5" stop-color="#6C4FD8"/><stop offset="1" stop-color="#43C6E8"/></linearGradient>${cromo}
       <rect width="100" height="100" fill="url(#${g}a)"/>
       <path d="M30 22c14-10 34-4 38 10 3 10-6 14-4 24 3 12 18 12 16 26-2 13-22 17-36 9C28 82 34 66 26 58 16 48 18 30 30 22z" fill="url(#${g}c)"/>
       <circle cx="74" cy="22" r="6" fill="url(#${g}c)" opacity=".9"/>${stella(26, 80, 9, '#fff')}`,
      // 1 Quattro punte: stella cromata su notte con reticolo
      `<radialGradient id="${g}a" cx=".5" cy=".5" r=".7"><stop offset="0" stop-color="#3B2A8A"/><stop offset="1" stop-color="#0B0920"/></radialGradient>${cromo}
       <rect width="100" height="100" fill="url(#${g}a)"/>
       <g stroke="#8BE8FF" stroke-opacity=".35" stroke-width=".6" fill="none"><circle cx="50" cy="50" r="34"/><ellipse cx="50" cy="50" rx="34" ry="12"/><ellipse cx="50" cy="50" rx="12" ry="34"/><ellipse cx="50" cy="50" rx="25" ry="34"/></g>
       ${stella(50, 50, 40, `url(#${g}c)`)}${stella(80, 20, 6, '#FF9BD8')}`,
      // 2 Cuore di quarzo: cuore in pixel su rosa-oro
      `<linearGradient id="${g}a" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#FF9BD8"/><stop offset=".55" stop-color="#C77BE8"/><stop offset="1" stop-color="#FFE6A3"/></linearGradient>
       <rect width="100" height="100" fill="url(#${g}a)"/>
       <g transform="translate(22 24) scale(8)" shape-rendering="crispEdges"><path d="M1 0h2v1h1V0h2v1h1v3H6v1H5v1H4v1H3V6H2V5H1V4H0V1h1z" fill="#2A1450"/><path d="M1 1h1v1H1z" fill="#fff"/></g>
       <g fill="#fff" opacity=".85"><rect x="78" y="14" width="4" height="4"/><rect x="84" y="20" width="3" height="3"/><rect x="12" y="78" width="3" height="3"/></g>`,
      // 3 Bolla d'argento: bolle di metallo su viola profondo
      `<linearGradient id="${g}a" x1="0" y1="1" x2="1" y2="0"><stop offset="0" stop-color="#140F38"/><stop offset="1" stop-color="#5A3FB8"/></linearGradient>
       <radialGradient id="${g}b" cx=".35" cy=".3" r=".75"><stop offset="0" stop-color="#fff"/><stop offset=".35" stop-color="#D8D4F0"/><stop offset=".7" stop-color="#6E6896"/><stop offset="1" stop-color="#B49CFF"/></radialGradient>
       <rect width="100" height="100" fill="url(#${g}a)"/>
       <circle cx="44" cy="54" r="27" fill="url(#${g}b)"/><circle cx="76" cy="28" r="11" fill="url(#${g}b)"/><circle cx="20" cy="22" r="6" fill="url(#${g}b)"/>
       <path d="M0 86h100M0 93h100" stroke="#8BE8FF" stroke-opacity=".5" stroke-width=".7"/>`,
      // 4 Lucio e la luna: sfera a reticolo e falce
      `<rect width="100" height="100" fill="#0E1640"/>
       <g stroke="#8BE8FF" stroke-width=".8" fill="none" opacity=".8"><circle cx="52" cy="56" r="30"/><ellipse cx="52" cy="56" rx="30" ry="10"/><ellipse cx="52" cy="56" rx="30" ry="21"/><ellipse cx="52" cy="56" rx="10" ry="30"/><ellipse cx="52" cy="56" rx="21" ry="30"/></g>
       <path d="M78 12a14 14 0 1 0 8 24 11 11 0 1 1-8-24z" fill="#FFE6A3"/>`,
      // 5 Millennio gentile: orizzonte a reticolo e sole cromato
      `<linearGradient id="${g}a" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1A1250"/><stop offset=".55" stop-color="#8C5AD8"/><stop offset=".56" stop-color="#0B0920"/></linearGradient>${cromo}
       <rect width="100" height="100" fill="url(#${g}a)"/><circle cx="50" cy="48" r="20" fill="url(#${g}c)"/>
       <g stroke="#FF9BD8" stroke-width=".7" opacity=".9"><path d="M0 62h100M0 70h100M0 81h100M0 96h100"/><path d="M50 56 50 100M50 56 20 100M50 56 80 100M50 56-10 100M50 56 110 100"/></g>`,
      // 6 Superfici: strisce iridescenti
      `<linearGradient id="${g}a" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#8BE8FF"/><stop offset=".3" stop-color="#B49CFF"/><stop offset=".6" stop-color="#FF9BD8"/><stop offset="1" stop-color="#FFE6A3"/></linearGradient>
       <rect width="100" height="100" fill="#1B1442"/><g fill="url(#${g}a)"><path d="M-10 70 70-10h12L2 70z"/><path d="M10 90 90 10h8L18 90z" opacity=".8"/><path d="M30 110 110 30h5L35 110z" opacity=".6"/></g>`,
    ][n % 7];
    return `<svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice">${k}</svg>`;
  };

  /* ---------- tempo, inclinazione simulata, livello audio ---------- */
  const st = C.stato = { t: 0, liv: 0, suona: true, impulso: 0, seme: 0, semeMeta: 0, luce: -10, tx: 0, ty: 0 };
  C.livello = function (t) {            // simula il livello del brano: cassa a 112 bpm, charleston, respiro lento
    const b = 60 / 112, f = (t % b) / b, h = ((t + b / 2) % b) / b;
    const cassa = Math.exp(-f * 5.5), charl = .35 * Math.exp(-h * 10);
    const respiro = .5 + .5 * Math.sin(t * .7) * Math.sin(t * .23 + 1);
    return Math.min(1, .55 * cassa + .18 * charl + .3 * respiro);
  };
  const fns = [], attese = [];
  /* attese della demo legate all'orologio delle animazioni, cosi' tutto resta sincronizzato */
  const wait = C.wait = ms => new Promise(r => attese.push({ fino: st.t + ms / 1000, r }));
  C.su = fn => fns.push(fn);
  C.luccica = () => { st.luce = st.t; };       // fa partire subito il riflesso sul cromo
  C.impulso = () => { if (RID) return; st.impulso = 1; st.semeMeta += 1.9; };
  let t0 = performance.now(), prev = t0;
  function ciclo(now) {
    const dt = Math.min(.05, (now - prev) / 1000); prev = now;
    st.t = (now - t0) / 1000; const t = st.t;
    const lento = RID ? .25 : 1;
    // inclinazione: oscillazione lenta come un telefono tenuto in mano
    st.tx = Math.sin(t * .55 * lento) * .8 + Math.sin(t * 1.3 * lento) * .2;
    st.ty = Math.cos(t * .42 * lento) * .6;
    const meta = st.suona ? C.livello(t) * (RID ? .3 : 1) : 0;
    st.liv += (meta - st.liv) * Math.min(1, dt * (meta > st.liv ? 22 : 6));
    st.impulso = Math.max(0, st.impulso - dt / 1.3);
    st.seme += (st.semeMeta - st.seme) * Math.min(1, dt * 1.6);
    // riflesso che scorre sul cromo: ogni 5,5 s, o subito dopo un evento
    if (t - st.luce > 5.5) st.luce = t;
    const sw = Math.min(1, (t - st.luce) / 1.3);
    const r = document.documentElement.style;
    r.setProperty('--tx', st.tx.toFixed(3)); r.setProperty('--ty', st.ty.toFixed(3));
    r.setProperty('--liv', st.liv.toFixed(3)); r.setProperty('--sweep', (RID ? 1 : sw).toFixed(3));
    for (const fn of fns) fn(t, dt, st.liv);
    for (let i = attese.length - 1; i >= 0; i--) if (attese[i].fino <= t) { attese[i].r(); attese.splice(i, 1); }
    requestAnimationFrame(ciclo);
  }
  requestAnimationFrame(n => { t0 = prev = n; ciclo(n); });

  /* ---------- fondo: bolle di metallo liquido (stesso codice che diventa uno shader AGSL) ---------- */
  const FRAG = `precision mediump float;
  uniform vec2 uRes; uniform float uT, uLiv, uTx, uTy, uImp, uSeme, uDim; uniform vec4 uA[5];
  float campo(vec2 p, out vec2 g){
    float f=0.; g=vec2(0.);
    for(int i=0;i<5;i++){
      vec4 a=uA[i]; float fi=float(i);
      vec2 c=a.xy+vec2(.09*sin(uT*(.21+.05*fi)+a.w+uSeme*(1.+.3*fi)), .07*cos(uT*(.17+.04*fi)+a.w*1.7+uSeme*.8));
      c.y*=uRes.y/uRes.x;
      float r=a.z*(1.+.16*uLiv*(1.-.15*fi)+.32*uImp);
      vec2 d=p-c; float q=dot(d,d)+1e-4;
      f+=r*r/q; g+=-2.*r*r*d/(q*q);
    }
    return f;
  }
  void main(){
    vec2 uv=gl_FragCoord.xy/uRes; uv.y=1.-uv.y;
    vec2 p=vec2(uv.x, uv.y*uRes.y/uRes.x);
    vec2 g; float f=campo(p,g);
    vec3 n=normalize(vec3(-g*.11,1.));
    vec3 rf=reflect(vec3(0.,0.,-1.),n); rf.xy+=vec2(uTx,uTy)*.35;
    float y=-rf.y+.32;
    vec3 cielo=mix(vec3(.56,.54,.72),vec3(1.),smoothstep(.1,.85,y));
    vec3 terra=mix(vec3(.03,.025,.09),vec3(.24,.2,.4),smoothstep(-.95,-.1,y));
    vec3 env=mix(terra,cielo,smoothstep(-.02,.02,y));
    float h=fract(.85*rf.x+.55*rf.y+.18*uTx+.03*uT);
    vec3 ir=.62+.38*cos(6.2831*(h+vec3(.0,.33,.67)));
    ir=mix(ir,vec3(.72,.62,1.),.2);
    vec3 col=env*mix(vec3(1.),ir,.34);
    float bordo=1.-n.z;
    col=mix(col,ir*1.1,smoothstep(.72,.97,bordo)*.75);
    vec3 L=normalize(vec3(-.35+uTx*.5,-.55+uTy*.3,.75));
    col+=vec3(1.)*pow(max(dot(rf,L),0.),48.)*1.2;
    float a=smoothstep(.93,1.07,f);
    vec3 bg=mix(vec3(.031,.027,.102),vec3(.085,.055,.2),smoothstep(1.,.0,length(uv-vec2(.55,.2))));
    bg+=ir*.10*smoothstep(.25,.95,f)*(1.-a);
    gl_FragColor=vec4(mix(bg,col*uDim,a),1.);
  }`;
  C.fondo = function (canvas, ancore, dim = .8, scala = .5) {
    const W = canvas.clientWidth || 390, H = canvas.clientHeight || 844;
    canvas.width = Math.round(W * scala); canvas.height = Math.round(H * scala);
    let gl = null;
    try { gl = canvas.getContext('webgl', { antialias: false, premultipliedAlpha: false }); } catch (e) {}
    if (!gl) { document.documentElement.classList.add('no-gl'); return; }
    const sh = (tp, src) => { const o = gl.createShader(tp); gl.shaderSource(o, src); gl.compileShader(o); if (!gl.getShaderParameter(o, gl.COMPILE_STATUS)) console.error(gl.getShaderInfoLog(o)); return o; };
    const pr = gl.createProgram();
    gl.attachShader(pr, sh(gl.VERTEX_SHADER, 'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}'));
    gl.attachShader(pr, sh(gl.FRAGMENT_SHADER, FRAG)); gl.linkProgram(pr);
    if (!gl.getProgramParameter(pr, gl.LINK_STATUS)) { document.documentElement.classList.add('no-gl'); return; }
    gl.useProgram(pr);
    const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    const loc = gl.getAttribLocation(pr, 'p'); gl.enableVertexAttribArray(loc); gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
    const u = n => gl.getUniformLocation(pr, n);
    const U = { res: u('uRes'), t: u('uT'), liv: u('uLiv'), tx: u('uTx'), ty: u('uTy'), imp: u('uImp'), seme: u('uSeme'), dim: u('uDim'), a: u('uA') };
    gl.uniform4fv(U.a, new Float32Array(ancore.flat()));
    gl.viewport(0, 0, canvas.width, canvas.height);
    C.su(t => {
      gl.uniform2f(U.res, canvas.width, canvas.height); gl.uniform1f(U.t, RID ? t * .25 : t);
      gl.uniform1f(U.liv, st.liv); gl.uniform1f(U.tx, st.tx); gl.uniform1f(U.ty, st.ty);
      gl.uniform1f(U.imp, st.impulso); gl.uniform1f(U.seme, st.seme); gl.uniform1f(U.dim, dim);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    });
  };

  /* ---------- bagliore di lente a stella ---------- */
  C.stella = function (box, x, y, dim = 160) {
    if (RID) return;
    const g = id('s'), el = document.createElement('div');
    el.className = 'stella'; el.style.cssText = `left:${x}px;top:${y}px;width:${dim}px;height:${dim}px`;
    const raggio = (r, w) => `M0 ${-r}C${w} ${-w} ${w} ${-w} ${r} 0C${w} ${w} ${w} ${w} 0 ${r}C${-w} ${w} ${-w} ${w} ${-r} 0C${-w} ${-w} ${-w} ${-w} 0 ${-r}z`;
    el.innerHTML = `<svg viewBox="-50 -50 100 100">
      <defs><radialGradient id="${g}"><stop offset="0" stop-color="#fff" stop-opacity=".95"/><stop offset=".25" stop-color="#D9CCFF" stop-opacity=".55"/><stop offset="1" stop-color="#B49CFF" stop-opacity="0"/></radialGradient></defs>
      <circle r="30" fill="url(#${g})"/>
      <ellipse rx="50" ry="1.6" fill="#8BE8FF" opacity=".75"/>
      <path d="${raggio(48, 2.2)}" fill="#fff"/>
      <path d="${raggio(20, 1.4)}" fill="#FFE6A3" transform="rotate(45)" opacity=".9"/>
      <circle r="4" fill="#fff"/>
      <circle cx="22" cy="14" r="3" fill="none" stroke="#FF9BD8" stroke-width=".8" opacity=".7"/>
      <circle cx="-16" cy="-10" r="1.8" fill="#8BE8FF" opacity=".8"/></svg>`;
    box.appendChild(el);
    el.style.animation = 'lampo .85s cubic-bezier(.2,.8,.3,1) forwards';
    setTimeout(() => el.remove(), 900);
  };

  /* ---------- dito della dimostrazione ---------- */
  C.dito = function (root) {
    const d = document.createElement('div'); d.className = 'dito'; root.appendChild(d);
    const pos = el => { const r = el.getBoundingClientRect(), q = root.getBoundingClientRect(); return { x: r.left - q.left + r.width / 2, y: r.top - q.top + r.height / 2 }; };
    return {
      async vai(el) { const p = pos(el); d.style.opacity = 1; d.style.left = p.x + 'px'; d.style.top = p.y + 'px'; await wait(560); },
      async tocca(el, azione, bersaglio) {
        await this.vai(el); const p = pos(el);
        d.classList.add('giu'); (bersaglio || el).classList.add('premuto');
        const o = document.createElement('div'); o.className = 'onda'; o.style.left = p.x + 'px'; o.style.top = p.y + 'px'; root.appendChild(o); setTimeout(() => o.remove(), 650);
        if (azione) azione();
        await wait(170); d.classList.remove('giu'); (bersaglio || el).classList.remove('premuto');
      },
      via() { d.style.opacity = 0; },
      parti(x, y) { d.style.transition = 'none'; d.style.left = x + 'px'; d.style.top = y + 'px'; d.offsetWidth; d.style.transition = ''; },
    };
  };

  /* ---------- pezzi comuni: stato, mini player, schede ---------- */
  C.statoHTML = `<div class="stato"><span>21:42</span><span class="icone">
    <svg width="18" height="12" viewBox="0 0 18 12" fill="#EEF0F8"><rect x="0" y="8" width="3" height="4" rx=".6"/><rect x="5" y="5.5" width="3" height="6.5" rx=".6"/><rect x="10" y="3" width="3" height="9" rx=".6"/><rect x="15" y="0" width="3" height="12" rx=".6"/></svg>
    <svg width="27" height="13" viewBox="0 0 27 13"><rect x=".5" y=".5" width="23" height="12" rx="2" fill="none" stroke="#EEF0F8" opacity=".55"/><rect x="2.5" y="2.5" width="16" height="8" rx="1" fill="#EEF0F8"/><rect x="24.6" y="4.3" width="1.8" height="4.4" rx=".9" fill="#EEF0F8" opacity=".55"/></svg></span></div>`;

  C.schede = function (root, attiva) {
    const nomi = [['Cerca', 'cerca'], ['Playlist', 'playlist'], ['Fonoteca', 'fonoteca'], ['Coda', 'coda']];
    const nav = document.createElement('nav'); nav.className = 'schede';
    nav.innerHTML = '<div class="placca"></div><div class="filo"></div>' + nomi.map(([n, i], k) => `<button class="scheda${k === attiva ? ' attiva' : ''}" aria-label="${n}">${C.ICO[i]}<span>${n}</span></button>`).join('');
    root.appendChild(nav);
    const placca = nav.querySelector('.placca'), filo = nav.querySelector('.filo'), tabs = [...nav.querySelectorAll('.scheda')];
    const W = (390 - 16) / 4, PW = 64, L = k => 8 + k * W + (W - PW) / 2, F = k => 8 + k * W + 14;
    const metti = (l, w, fl, fw) => { placca.style.left = l + 'px'; placca.style.width = w + 'px'; filo.style.left = fl + 'px'; filo.style.width = fw + 'px'; filo.style.backgroundPosition = -fl + 'px 0'; };
    let cur = attiva; metti(L(cur), PW, F(cur), W - 28);
    return {
      tabs,
      async vai(k) {                   // la placca di cromo si allunga verso la nuova scheda, poi si ritira
        if (k === cur) return;
        tabs[cur].classList.remove('attiva');
        const a = L(cur), b = L(k);
        if (!RID) { const l = Math.min(a, b), fl = Math.min(F(cur), F(k)); metti(l, Math.abs(a - b) + PW, fl, Math.abs(F(cur) - F(k)) + W - 28); await wait(220); }
        metti(b, PW, F(k), W - 28);
        tabs[k].classList.add('attiva'); cur = k;
      },
    };
  };

  /* cubo a reticolo che ruota (dettaglio wireframe) */
  C.cubo = function (svg, t, r = 15) {
    const V = [], ay = t * .8, ax = .55 + Math.sin(t * .3) * .2;
    for (const x of [-1, 1]) for (const y of [-1, 1]) for (const z of [-1, 1]) {
      let X = x * Math.cos(ay) - z * Math.sin(ay), Z = x * Math.sin(ay) + z * Math.cos(ay);
      let Y = y * Math.cos(ax) - Z * Math.sin(ax); Z = y * Math.sin(ax) + Z * Math.cos(ax);
      V.push([X * r * .62, Y * r * .62, Z]);
    }
    let d = '';
    for (let i = 0; i < 8; i++) for (let j = i + 1; j < 8; j++) { const b = i ^ j; if (b === 1 || b === 2 || b === 4) d += `M${V[i][0].toFixed(1)} ${V[i][1].toFixed(1)}L${V[j][0].toFixed(1)} ${V[j][1].toFixed(1)}`; }
    svg.innerHTML = `<path d="${d}" fill="none" stroke="#8BE8FF" stroke-width="1" stroke-linejoin="bevel"/>` + V.map(v => `<rect x="${(v[0] - 1.3).toFixed(1)}" y="${(v[1] - 1.3).toFixed(1)}" width="2.6" height="2.6" fill="${v[2] > 0 ? '#fff' : '#B49CFF'}"/>`).join('');
  };

  C.mini = function (root, brano, inizio = 60) {
    const m = document.createElement('div'); m.className = 'mini vetro';
    m.innerHTML = `<div class="busta"><div class="cd"><div class="solchi"></div><div class="arte"></div><div class="foro"></div></div><div class="cop"></div></div>
      <div class="testi"><div class="t1"></div><div class="t2"></div></div>
      <div class="vu">${'<i></i>'.repeat(5)}</div>
      <button class="bolla" aria-label="Pausa">${C.ICO.pausa}</button>
      <button class="ico" aria-label="Successivo" style="color:var(--cromo)">${C.ICO.succ}</button>
      <div class="avanz"><i class="holo"></i></div>`;
    root.appendChild(m);
    const cd = m.querySelector('.cd'), vu = [...m.querySelectorAll('.vu i')], bar = m.querySelector('.avanz i'), bolla = m.querySelector('.bolla');
    const testi = m.querySelector('.testi'), cop = m.querySelector('.busta .cop');
    let br = brano, pos = inizio, ang = 0, giri = 0;
    const metti = b => { m.querySelector('.t1').textContent = b.t; m.querySelector('.t2').textContent = b.a; m.querySelector('.arte').innerHTML = C.arte(b.arte); cop.innerHTML = C.arte(b.arte); };
    metti(br);
    C.su((t, dt, liv) => {
      if (st.suona) pos += dt;
      giri = Math.max(0, giri - dt * 2.2);
      ang += dt * (st.suona ? 70 : 0) * (1 + giri * 6);
      cd.style.transform = `rotate(${ang % 360}deg)`;
      bar.style.width = Math.min(100, pos / br.s * 100) + '%';
      vu.forEach((v, k) => {
        const x = st.suona ? Math.min(1, liv * (.55 + .45 * Math.abs(Math.sin(t * (2.1 + k * .9) + k)))) : 0;
        const n = Math.max(1, Math.round(x * 5)); v.style.height = (n * 5 - 1) + 'px';
        v.style.background = `repeating-linear-gradient(0deg, ${['#8BE8FF', '#B49CFF', '#FF9BD8', '#B49CFF', '#8BE8FF'][k]} 0 4px, transparent 4px 5px)`;
      });
    });
    return {
      el: m, bolla, succ: m.querySelector('.ico'),
      cambia(b) {
        br = b; pos = 0; giri = 1;
        const r = m.getBoundingClientRect(), q = root.getBoundingClientRect();
        C.stella(root, r.left - q.left + 32, r.top - q.top + 32, 120);
        cop.animate([{ transform: 'none' }, { transform: 'perspective(200px) rotateY(90deg)' }], { duration: 160, easing: 'ease-in' });
        testi.classList.remove('forma'); testi.classList.add('fonde');
        setTimeout(() => { metti(b); testi.classList.remove('fonde'); testi.classList.add('forma');
          cop.animate([{ transform: 'perspective(200px) rotateY(-90deg)' }, { transform: 'none' }], { duration: 300, easing: 'cubic-bezier(.2,1.4,.4,1)' }); }, 160);
        C.luccica();
      },
      play(suona) {
        st.suona = suona; bolla.innerHTML = suona ? C.ICO.pausa : C.ICO.play;
        if (suona) { const r = bolla.getBoundingClientRect(), q = root.getBoundingClientRect(); C.stella(root, r.left - q.left + 22, r.top - q.top + 22, 110); }
      },
    };
  };
})();
