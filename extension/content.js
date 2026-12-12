/* GrabIt PC extension — content script. (Generated: content_head.js + shared/overlay.js via tools/sync.sh) */
(function () {
  var send = function (p) { try { chrome.runtime.sendMessage({ cmd: 'grab', payload: p }); } catch (e) {} };

  /* ---- Instagram: resolve post/reel media through the logged-in web API (same-origin, uses your cookies) ---- */
  var ALPHA = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
  function codeToId(code) {
    var id = 0n;
    for (var i = 0; i < code.length; i++) id = id * 64n + BigInt(ALPHA.indexOf(code[i]));
    return id.toString();
  }
  function collect(m, out) {
    if (!m) return;
    if (m.carousel_media && m.carousel_media.length) { m.carousel_media.forEach(function (c) { collect(c, out); }); return; }
    if (m.video_versions && m.video_versions.length) out.push({ url: m.video_versions[0].url, ext: 'mp4' });
    else if (m.image_versions2 && m.image_versions2.candidates && m.image_versions2.candidates.length) out.push({ url: m.image_versions2.candidates[0].url, ext: 'jpg' });
  }
  function igResolve(pageUrl) {
    var m = pageUrl.match(/instagram\.com\/(?:[^\/]+\/)?(?:p|reel|reels|tv)\/([A-Za-z0-9_-]+)/);
    if (!m) { window.__grabToast && window.__grabToast('Open the post or reel first'); return; }
    var code = m[1];
    fetch('https://www.instagram.com/api/v1/media/' + codeToId(code) + '/info/', {
      credentials: 'include',
      headers: { 'x-ig-app-id': '936619743392459', 'x-asbd-id': '129477', 'x-requested-with': 'XMLHttpRequest' }
    }).then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.json();
    }).then(function (j) {
      var out = [];
      (j.items || []).forEach(function (it) { collect(it, out); });
      if (!out.length) throw new Error('no media');
      chrome.runtime.sendMessage({ cmd: 'save', prefix: 'instagram_' + code, items: out });
      window.__grabToast && window.__grabToast('Saving ' + out.length + ' file' + (out.length > 1 ? 's' : '') + '…');
    }).catch(function (e) {
      window.__grabToast && window.__grabToast('Instagram: log in first, then try again (' + e.message + ')');
    });
  }

  var rawSend = send;
  window.__GRAB_SEND__ = function (p) {
    if (p.type === 'page' && /(^|\.)instagram\.com$/.test(location.hostname)) igResolve(p.url);
    else rawSend(p);
  };

  chrome.runtime.onMessage.addListener(function (m) {
    if (!m) return;
    if (m.cmd === 'toast' && window.__grabToast) window.__grabToast(m.text);
    if (m.cmd === 'resolvePage') window.__GRAB_SEND__({ type: 'page', url: location.href, page: location.href, kind: 'video' });
  });
})();

/* GrabIt overlay core — puts a floating download button on every video / big image.
   Expects window.__GRAB_SEND__(payload) to be defined by the host (Android bridge or browser extension). */
(function () {
  if (window.__grabOverlay) return;
  window.__grabOverlay = true;
  var send = window.__GRAB_SEND__;
  if (typeof send !== 'function') return;

  var ICON = '<svg viewBox="0 0 24 24" width="100%" height="100%" fill="none" stroke="#fff" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" style="pointer-events:none;display:block"><path d="M12 4v10M7.5 10.5L12 15l4.5-4.5M5.5 19.5h13"/></svg>';
  var layer = document.createElement('div');
  layer.setAttribute('data-grabit', '1');
  layer.style.cssText = 'position:fixed;left:0;top:0;width:0;height:0;z-index:2147483647;pointer-events:none;';
  (document.documentElement || document.body).appendChild(layer);
  var map = new Map();

  function abs(u) { try { return new URL(u, location.href).href; } catch (e) { return u; } }
  function host() { return location.hostname.replace(/^www\./, ''); }
  function isSocial() {
    return /(^|\.)(instagram|facebook|fb|twitter|x|tiktok|youtube|youtu|vimeo|reddit|pinterest|dailymotion|twitch|snapchat|linkedin|threads)\.(com|be|tv|watch)$/.test(host());
  }

  function toast(msg) {
    var t = document.createElement('div');
    t.textContent = msg;
    t.style.cssText = 'position:fixed;left:50%;bottom:90px;transform:translateX(-50%);background:#101216;color:#fff;font:600 14px system-ui,sans-serif;padding:10px 16px;border-radius:22px;z-index:2147483647;box-shadow:0 4px 18px rgba(0,0,0,.5);pointer-events:none;max-width:80vw;text-align:center';
    layer.appendChild(t);
    setTimeout(function () { t.remove(); }, 2200);
  }
  window.__grabToast = toast;

  function bestImg(img) {
    var best = '', bw = 0;
    var ss = img.getAttribute('srcset') || img.srcset || '';
    ss.split(',').forEach(function (p) {
      var m = p.trim().split(/\s+/);
      if (!m[0]) return;
      var w = parseFloat(m[1]) || 1;
      if (w >= bw) { bw = w; best = m[0]; }
    });
    var u = best || img.currentSrc || img.src || img.getAttribute('data-src') || '';
    u = abs(u);
    try {
      var x = new URL(u);
      if (x.hostname === 'pbs.twimg.com') { x.searchParams.set('name', 'orig'); u = x.href; }
    } catch (e) {}
    return u;
  }

  function permalink(el) {
    var scope = el.closest ? el.closest('article, [role="article"]') : null;
    if (scope) {
      var links = scope.querySelectorAll('a[href]');
      for (var i = 0; i < links.length; i++) {
        var h = links[i].href;
        var m = h.match(/^(https?:\/\/[^\/]+\/[^\/]+\/status\/\d+)/) || h.match(/^(https?:\/\/[^\/]+\/(?:[^\/]+\/)?(?:p|reel|reels|tv)\/[A-Za-z0-9_-]+)/);
        if (m) return m[1] + '/';
      }
    }
    return location.href;
  }

  function onClick(el, kind, b) {
    b.style.transform = 'scale(.85)';
    setTimeout(function () { b.style.transform = ''; }, 180);
    var page = location.href;
    if (kind === 'image') {
      var u = bestImg(el);
      if (!u || /^(data|blob):/.test(u)) { toast('Cannot save this image'); return; }
      toast('Downloading photo…');
      send({ type: 'direct', url: u, page: page, kind: 'image' });
      return;
    }
    var src = el.currentSrc || el.src || '';
    if (!src) { var s = el.querySelector && el.querySelector('source'); if (s) src = s.src; }
    var streamy = /\.m3u8|\.mpd|bytestart|byterange/i.test(src);
    if (/^https?:/i.test(src) && !streamy && !isSocial()) {
      toast('Downloading video…');
      send({ type: 'direct', url: src, page: page, kind: 'video' });
    } else {
      toast('Finding video…');
      send({ type: 'page', url: isSocial() ? permalink(el) : page, page: page, kind: 'video', src: src });
    }
  }

  function makeBtn(el, kind) {
    var b = document.createElement('div');
    b.setAttribute('data-grabit', '1');
    var sz = kind === 'video' ? 46 : 36;
    b.style.cssText = 'position:fixed;display:none;width:' + sz + 'px;height:' + sz + 'px;padding:' + (kind === 'video' ? 10 : 8) + 'px;box-sizing:border-box;border-radius:50%;' +
      'background:linear-gradient(135deg,#00e5a0,#0095ff);box-shadow:0 2px 10px rgba(0,0,0,.55);cursor:pointer;pointer-events:auto;' +
      'transition:transform .15s;opacity:' + (kind === 'video' ? '.96' : '.8') + ';touch-action:manipulation;';
    b.innerHTML = ICON;
    ['pointerdown', 'mousedown', 'touchstart', 'mouseup', 'pointerup', 'touchend', 'dblclick', 'contextmenu'].forEach(function (ev) {
      b.addEventListener(ev, function (e) { e.stopPropagation(); }, true);
    });
    b.addEventListener('click', function (e) {
      e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();
      onClick(el, kind, b);
    }, true);
    layer.appendChild(b);
    return { b: b, kind: kind, sz: sz };
  }

  function tick() {
    var vw = window.innerWidth, vh = window.innerHeight;
    var seen = new Set();
    var els = document.querySelectorAll('video, img');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      var kind = el.tagName === 'VIDEO' ? 'video' : 'image';
      var r = el.getBoundingClientRect();
      if (r.bottom < 40 || r.top > vh - 40 || r.right < 40 || r.left > vw - 40) continue;
      if (kind === 'video' && (r.width < 120 || r.height < 80)) continue;
      if (kind === 'image' && (r.width < 200 || r.height < 200)) continue;
      var cs = getComputedStyle(el);
      if (cs.visibility === 'hidden' || cs.display === 'none' || +cs.opacity === 0) continue;
      var rec = map.get(el);
      if (!rec) { rec = makeBtn(el, kind); map.set(el, rec); }
      var top = Math.max(r.top, 0) + 8;
      var left = Math.min(r.right, vw) - rec.sz - 8;
      if (kind === 'video') top = Math.max(top, 56);
      rec.b.style.top = top + 'px';
      rec.b.style.left = left + 'px';
      rec.b.style.display = 'block';
      seen.add(el);
    }
    map.forEach(function (rec, el) {
      if (!seen.has(el)) {
        rec.b.style.display = 'none';
        if (!el.isConnected) { rec.b.remove(); map.delete(el); }
      }
    });
  }
  setInterval(tick, 250);
  tick();
})();
