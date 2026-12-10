/* Feather: YouTube ad filter. Runs at document start on YouTube origins.
 * 1. Strips ad fields from player/browse JSON before YouTube's code reads them
 *    (same idea as uBlock Origin's json-prune).
 * 2. Fallback skipper: if an ad still plays, mute it, jump to its end, press Skip.
 * YouTube changes often; if ads come back, the key lists below are what to update. */
(function () {
  'use strict';
  if (window.__featherYT) return;
  window.__featherYT = true;

  var AD_KEYS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams',
                 'adBreakParams', 'adInferredBlockingStatus'];
  var AD_RENDERERS = ['adSlotRenderer', 'promotedSparklesWebRenderer', 'displayAdRenderer',
                      'promotedVideoRenderer', 'compactPromotedVideoRenderer', 'statementBannerRenderer',
                      'brandVideoSingletonRenderer', 'brandVideoShelfRenderer', 'tvMastheadRenderer',
                      'adActionInterstitialRenderer', 'bannerPromoRenderer', 'searchPyvRenderer'];
  var SNIFF = /"(adPlacements|adSlots|playerAds|adSlotRenderer|promoted\w*Renderer|displayAdRenderer|tvMastheadRenderer|searchPyvRenderer)"/;

  function isAdItem(o) {
    if (!o || typeof o !== 'object') return false;
    for (var i = 0; i < AD_RENDERERS.length; i++) if (AD_RENDERERS[i] in o) return true;
    // Shelves/rich items wrap renderers one level down.
    var c = o.richItemRenderer && o.richItemRenderer.content;
    if (c) for (var j = 0; j < AD_RENDERERS.length; j++) if (AD_RENDERERS[j] in c) return true;
    return false;
  }

  function prune(o, depth) {
    if (!o || typeof o !== 'object' || depth > 40) return o;
    if (Array.isArray(o)) {
      for (var i = o.length - 1; i >= 0; i--) {
        if (isAdItem(o[i])) o.splice(i, 1); else prune(o[i], depth + 1);
      }
      return o;
    }
    for (var k = 0; k < AD_KEYS.length; k++) if (AD_KEYS[k] in o) delete o[AD_KEYS[k]];
    for (var key in o) {
      var v = o[key];
      if (v && typeof v === 'object') prune(v, depth + 1);
    }
    return o;
  }

  // --- JSON.parse ---------------------------------------------------------
  var origParse = JSON.parse;
  JSON.parse = function (text, reviver) {
    var r = origParse.apply(this, arguments);
    try { if (typeof text === 'string' && SNIFF.test(text)) prune(r, 0); } catch (e) {}
    return r;
  };

  // --- fetch Response.json / text ------------------------------------------
  if (window.Response) {
    var RP = Response.prototype;
    var origText = RP.text;
    RP.json = function () {
      return origText.call(this).then(function (t) { return JSON.parse(t); });
    };
    RP.text = function () {
      var url = this.url || '';
      return origText.call(this).then(function (t) {
        if (url.indexOf('/youtubei/') !== -1 && SNIFF.test(t)) {
          try { return JSON.stringify(prune(origParse(t), 0)); } catch (e) {}
        }
        return t;
      });
    };
  }

  // --- XMLHttpRequest ------------------------------------------------------
  try {
    var XP = XMLHttpRequest.prototype;
    var dText = Object.getOwnPropertyDescriptor(XP, 'responseText');
    var dResp = Object.getOwnPropertyDescriptor(XP, 'response');
    var cleaned = function (xhr, raw) {
      if (typeof raw !== 'string' || !SNIFF.test(raw)) return raw;
      if (xhr.__fRaw === raw) return xhr.__fOut;
      var out = raw;
      try { out = JSON.stringify(prune(origParse(raw), 0)); } catch (e) {}
      xhr.__fRaw = raw; xhr.__fOut = out;
      return out;
    };
    if (dText && dText.get) Object.defineProperty(XP, 'responseText', {
      configurable: true, get: function () { return cleaned(this, dText.get.call(this)); }
    });
    if (dResp && dResp.get) Object.defineProperty(XP, 'response', {
      configurable: true, get: function () {
        var r = dResp.get.call(this);
        if (typeof r === 'string') return cleaned(this, r);
        if (r && typeof r === 'object' && !(r instanceof ArrayBuffer) && !(r instanceof Blob)) {
          try { prune(r, 0); } catch (e) {}
        }
        return r;
      }
    });
  } catch (e) {}

  // --- Inline globals on the mobile/desktop site ----------------------------
  ['ytInitialPlayerResponse', 'ytInitialData'].forEach(function (name) {
    var val;
    try {
      Object.defineProperty(window, name, {
        configurable: true,
        get: function () { return val; },
        set: function (v) { try { prune(v, 0); } catch (e) {} val = v; }
      });
    } catch (e) {}
  });

  // --- Fallback skipper ------------------------------------------------------
  var SKIP_SEL = '.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,' +
                 'button[class*="skip-ad"],ytlr-skip-button-renderer,ytlr-skip-ad-renderer';
  var AD_SEL = '.ad-showing,.ad-interrupting,ytlr-ad-overlay-renderer,ytlr-player-ad-overlay,' +
               '[class*="ytlr-ad-"]';
  setInterval(function () {
    var ad = document.querySelector(AD_SEL);
    if (!ad) return;
    var v = document.querySelector('video');
    if (v) {
      if (!v.muted) { v.muted = true; v.__fMuted = true; }
      if (isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.2) {
        v.currentTime = v.duration;
      }
    }
    var b = document.querySelector(SKIP_SEL);
    if (b) {
      var btn = b.querySelector('button') || b;
      btn.click();
      // TV UI responds to Enter rather than click.
      btn.dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', keyCode: 13, bubbles: true}));
    }
  }, 700);

  // Unmute again once the ad is gone (we muted it, not the user).
  setInterval(function () {
    if (document.querySelector(AD_SEL)) return;
    var v = document.querySelector('video');
    if (v && v.__fMuted) { v.muted = false; v.__fMuted = false; }
  }, 1500);
})();
