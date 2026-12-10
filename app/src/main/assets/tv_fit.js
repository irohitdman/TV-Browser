/* Feather: make YouTube's TV page (youtube.com/tv) fit the screen exactly.
 * It is built for a 1920x1080 window. Ask for a 1920-wide layout; WebView's
 * overview mode then scales that to the TV. As a safety net, if the page still
 * ends up larger than the window, zoom it down to fit. */
(function () {
  if (window.__featherFit || !/^\/tv/.test(location.pathname)) return;
  window.__featherFit = true;
  var WANT = 'width=1920, user-scalable=no';

  function setMeta() {
    var m = document.querySelector('meta[name="viewport"]');
    if (!m) {
      if (!document.head) return;
      m = document.createElement('meta');
      m.name = 'viewport';
      document.head.appendChild(m);
    }
    if (m.getAttribute('content') !== WANT) m.setAttribute('content', WANT);
  }

  // Watch only while the page starts up, then stop (keeps it cheap).
  var obs = new MutationObserver(setMeta);
  obs.observe(document.documentElement, {childList: true, subtree: true, attributes: true, attributeFilter: ['content']});
  setTimeout(function () { obs.disconnect(); }, 8000);
  setMeta();

  function fit() {
    var d = document.documentElement;
    d.style.zoom = '';
    var sw = Math.max(d.scrollWidth, document.body ? document.body.scrollWidth : 0);
    var sh = Math.max(d.scrollHeight, document.body ? document.body.scrollHeight : 0);
    var z = Math.min(1, window.innerWidth / sw, window.innerHeight / sh);
    if (z < 0.995) d.style.zoom = String(z);
    window.scrollTo(0, 0);
  }
  window.addEventListener('load', function () { setTimeout(fit, 300); setTimeout(fit, 2500); });
  window.addEventListener('resize', fit);
})();
