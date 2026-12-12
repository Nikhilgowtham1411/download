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

