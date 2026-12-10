// Feather select mode: the remote's arrows jump between clickable things by
// position on screen, like a TV app. Down goes to what is below, not to the
// next item in the row. Installed once per page; Java calls __fnav.move/act.
if (!window.__fnav) (function () {
  var SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[contenteditable=""],[contenteditable=true],' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=option],[role=checkbox],[role=radio],[role=switch],' +
    '[role=treeitem],[tabindex]:not([tabindex="-1"]),[onclick]';
  var cur = null, ring = null, raf = 0, glide = false;

  function vw() { return window.innerWidth; }
  function vh() { return window.innerHeight; }

  // The part of the screen where el can actually be seen: the viewport cut down
  // by every scrolling or clipping box around it.
  function clipOf(el) {
    var c = { left: 0, top: 0, right: vw(), bottom: vh() };
    var p = el.parentElement;
    while (p && p !== document.body && p !== document.documentElement) {
      var s = getComputedStyle(p);
      if (s.overflowX !== 'visible' || s.overflowY !== 'visible') {
        var r = p.getBoundingClientRect();
        c.left = Math.max(c.left, r.left); c.top = Math.max(c.top, r.top);
        c.right = Math.min(c.right, r.right); c.bottom = Math.min(c.bottom, r.bottom);
      }
      if (s.position === 'fixed') break;
      p = p.parentElement;
    }
    return c;
  }
  function shown(r, c) {
    var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
    return cx > c.left && cx < c.right && cy > c.top && cy < c.bottom;
  }

  function visible(el, r) {
    if (r.width < 6 || r.height < 6) return false;
    if (el.disabled) return false;
    var s = getComputedStyle(el);
    if (s.visibility === 'hidden' || s.display === 'none' || +s.opacity === 0) return false;
    // In view: make sure nothing else (a dialog, a sticky header) sits on top.
    if (shown(r, clipOf(el))) {
      var hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
      if (hit && hit !== el && !el.contains(hit) && !hit.contains(el)) {
        var p = hit.closest && hit.closest(SEL);
        if (p !== el) return false;
      }
    }
    return true;
  }

  function candidates() {
    var list = [], seen = new Set();
    var els = document.querySelectorAll(SEL);
    for (var i = 0; i < els.length; i++) seen.add(els[i]);
    // Div-based cards and buttons: things that show a hand cursor.
    var all = document.body ? document.body.getElementsByTagName('*') : [];
    for (var j = 0; j < all.length && j < 6000; j++) {
      var e = all[j];
      if (seen.has(e)) continue;
      var cs = getComputedStyle(e);
      if (cs.cursor === 'pointer' && (!e.parentElement || getComputedStyle(e.parentElement).cursor !== 'pointer')) seen.add(e);
    }
    var area = vw() * vh();
    seen.forEach(function (el) {
      var r = el.getBoundingClientRect();
      // Far away? skip, keeps things quick on long pages.
      if (r.bottom < -3 * vh() || r.top > 4 * vh()) return;
      if (!visible(el, r)) return;
      // Inside another small clickable? The outer one is the real target.
      var anc = el.parentElement && el.parentElement.closest(SEL);
      if (anc && anc !== el) {
        var ar = anc.getBoundingClientRect();
        if (ar.width * ar.height < area * 0.4 && ar.width >= 6 && ar.height >= 6) return;
      }
      list.push({ el: el, r: r });
    });
    return list;
  }

  function score(dir, a, b) {
    // a: current rect, b: candidate rect. Lower is better; null = wrong side.
    var primary, ortho, overlap;
    if (dir === 'down') {
      if (b.top < a.bottom - 4 && (b.top + b.bottom) / 2 <= (a.top + a.bottom) / 2 + 4) return null;
      if (b.top <= a.top + 2) return null;
      primary = Math.max(0, b.top - a.bottom);
      overlap = Math.min(a.right, b.right) - Math.max(a.left, b.left);
      ortho = overlap > 0 ? 0 : Math.min(Math.abs(b.left - a.right), Math.abs(a.left - b.right));
    } else if (dir === 'up') {
      if (b.bottom > a.top + 4 && (b.top + b.bottom) / 2 >= (a.top + a.bottom) / 2 - 4) return null;
      if (b.bottom >= a.bottom - 2) return null;
      primary = Math.max(0, a.top - b.bottom);
      overlap = Math.min(a.right, b.right) - Math.max(a.left, b.left);
      ortho = overlap > 0 ? 0 : Math.min(Math.abs(b.left - a.right), Math.abs(a.left - b.right));
    } else if (dir === 'right') {
      if (b.left < a.right - 4 && (b.left + b.right) / 2 <= (a.left + a.right) / 2 + 4) return null;
      if (b.left <= a.left + 2) return null;
      primary = Math.max(0, b.left - a.right);
      overlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
      ortho = overlap > 0 ? 0 : Math.min(Math.abs(b.top - a.bottom), Math.abs(a.top - b.bottom));
    } else {
      if (b.right > a.left + 4 && (b.left + b.right) / 2 >= (a.left + a.right) / 2 - 4) return null;
      if (b.right >= a.right - 2) return null;
      primary = Math.max(0, a.left - b.right);
      overlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
      ortho = overlap > 0 ? 0 : Math.min(Math.abs(b.top - a.bottom), Math.abs(a.top - b.bottom));
    }
    // Staying in line matters far more than being close: rows and columns win.
    var centre = (dir === 'down' || dir === 'up')
      ? Math.abs((a.left + a.right) / 2 - (b.left + b.right) / 2)
      : Math.abs((a.top + a.bottom) / 2 - (b.top + b.bottom) / 2);
    return primary + ortho * 6 + (overlap > 0 ? centre * 0.15 : centre * 0.5) + (overlap > 0 ? 0 : 400);
  }

  function onScreen(r) { return r.bottom > 0 && r.top < vh() && r.right > 0 && r.left < vw(); }

  function startRect(dir) {
    // Nothing selected yet (or it scrolled away): start from the edge we come from.
    var w = vw(), h = vh();
    if (dir === 'down') return { left: 0, right: w, top: -2, bottom: -1 };
    if (dir === 'up') return { left: 0, right: w, top: h + 1, bottom: h + 2 };
    if (dir === 'right') return { left: -2, right: -1, top: 0, bottom: h };
    return { left: w + 1, right: w + 2, top: 0, bottom: h };
  }

  function draw() {
    raf = 0;
    if (!cur || !cur.isConnected) { if (ring) ring.style.display = 'none'; return; }
    if (!ring) {
      ring = document.createElement('div');
      ring.setAttribute('aria-hidden', 'true');
      ring.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483647;border:4px solid #FF6A1A;' +
        'border-radius:12px;box-shadow:0 0 0 3px rgba(20,20,20,.55),0 0 24px rgba(255,106,26,.45);' +
        'box-sizing:border-box;';
      (document.body || document.documentElement).appendChild(ring);
    }
    var r = cur.getBoundingClientRect(), pad = 5;
    ring.style.transition = glide ? 'left .14s ease,top .14s ease,width .14s ease,height .14s ease' : 'none';
    glide = false;
    ring.style.display = 'block';
    ring.style.left = (r.left - pad) + 'px';
    ring.style.top = (r.top - pad) + 'px';
    ring.style.width = (r.width + pad * 2) + 'px';
    ring.style.height = (r.height + pad * 2) + 'px';
  }
  function redraw() { if (!raf) raf = requestAnimationFrame(draw); }
  window.addEventListener('scroll', redraw, true);
  window.addEventListener('resize', redraw);

  function select(el) {
    glide = !!cur;
    cur = el;
    try { el.focus({ preventScroll: true }); } catch (e) {}
    el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' });
    // Keep a little room above and below so the next row peeks in.
    setTimeout(function () {
      var r = el.getBoundingClientRect(), m = vh() * 0.18;
      if (r.top < m) scrollBy(el, r.top - m);
      else if (r.bottom > vh() - m) scrollBy(el, r.bottom - (vh() - m));
      redraw();
    }, 220);
    redraw();
  }

  function scroller(el) {
    while (el && el !== document.body && el !== document.documentElement) {
      var s = getComputedStyle(el);
      if (el.scrollHeight > el.clientHeight + 2 && /(auto|scroll|overlay)/.test(s.overflowY)) return el;
      el = el.parentElement;
    }
    return null;
  }
  function scrollBy(el, dy) {
    var sc = scroller(el);
    if (sc) sc.scrollBy({ top: dy, behavior: 'smooth' }); else window.scrollBy({ top: dy, behavior: 'smooth' });
  }

  function pageScroll(dir) {
    var dy = dir === 'down' ? vh() * 0.6 : dir === 'up' ? -vh() * 0.6 : 0;
    var dx = dir === 'right' ? vw() * 0.6 : dir === 'left' ? -vw() * 0.6 : 0;
    var probe = document.elementFromPoint(vw() / 2, vh() / 2);
    var el = probe;
    while (el && el !== document.body && el !== document.documentElement) {
      var s = getComputedStyle(el);
      if ((dy && el.scrollHeight > el.clientHeight + 2 && /(auto|scroll|overlay)/.test(s.overflowY)) ||
          (dx && el.scrollWidth > el.clientWidth + 2 && /(auto|scroll|overlay)/.test(s.overflowX))) {
        el.scrollBy({ left: dx, top: dy, behavior: 'smooth' }); return;
      }
      el = el.parentElement;
    }
    window.scrollBy({ left: dx, top: dy, behavior: 'smooth' });
  }

  window.__fnav = {
    move: function (dir) {
      var from = cur && cur.isConnected ? cur.getBoundingClientRect() : null;
      if (from && !shown(from, clipOf(cur))) from = null;
      if (!from) from = startRect(dir);
      var best = null, bestScore = Infinity, list = candidates();
      for (var i = 0; i < list.length; i++) {
        if (list[i].el === cur) continue;
        var sc = score(dir, from, list[i].r);
        if (sc !== null && sc < bestScore) { bestScore = sc; best = list[i]; }
      }
      // Too far off screen? Scroll a page instead, the next press finds it.
      if (best) {
        var r = best.r;
        var far = dir === 'down' ? r.top > vh() * 1.6 : dir === 'up' ? r.bottom < -vh() * 0.6 : false;
        if (!far) { select(best.el); return 'moved'; }
      }
      pageScroll(dir);
      return 'scrolled';
    },
    // Where to tap for the selected item, in CSS pixels, plus the viewport width.
    act: function () {
      if (!cur || !cur.isConnected) return '';
      var r = cur.getBoundingClientRect();
      if (!onScreen(r)) return '';
      var x = Math.min(Math.max(r.left + r.width / 2, 1), vw() - 1);
      var y = Math.min(Math.max(r.top + r.height / 2, 1), vh() - 1);
      return x + ',' + y + ',' + vw();
    },
    clear: function () { cur = null; redraw(); },
    get current() { return cur; }
  };
})();
