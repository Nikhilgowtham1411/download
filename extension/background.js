/* GrabIt PC extension — background service worker */
const FOLDER = 'GrabIt';

function clean(s) { return String(s).replace(/[\\/:*?"<>|\r\n\t]/g, '_').slice(0, 90) || 'file'; }
function toast(tabId, text) { if (tabId != null) chrome.tabs.sendMessage(tabId, { cmd: 'toast', text }).catch(() => {}); }

function download(url, name) {
  return chrome.downloads.download({ url, filename: FOLDER + '/' + clean(name), conflictAction: 'uniquify' });
}

function nameFromUrl(url, fallbackExt) {
  try {
    const u = new URL(url);
    let base = decodeURIComponent(u.pathname.split('/').filter(Boolean).pop() || '');
    if (!/\.[a-z0-9]{2,4}$/i.test(base)) {
      const fmt = u.searchParams.get('format');
      base = (base || u.hostname.replace(/^www\./, '') + '_' + Date.now()) + '.' + (fmt || fallbackExt || 'bin');
    }
    return base;
  } catch (e) { return 'file_' + Date.now() + '.' + (fallbackExt || 'bin'); }
}

/* ---------------- sniffed media per tab (network) ---------------- */
async function getList(tabId) {
  const k = 'tab_' + tabId;
  const o = await chrome.storage.session.get(k);
  return o[k] || [];
}
async function setList(tabId, list) {
  await chrome.storage.session.set({ ['tab_' + tabId]: list });
  chrome.action.setBadgeBackgroundColor({ color: '#00b37d' });
  chrome.action.setBadgeText({ tabId, text: list.length ? String(list.length) : '' }).catch(() => {});
}

chrome.webRequest.onHeadersReceived.addListener((d) => {
  if (d.tabId < 0) return;
  const h = {};
  (d.responseHeaders || []).forEach(x => { h[x.name.toLowerCase()] = x.value || ''; });
  const ct = (h['content-type'] || '').toLowerCase();
  const path = d.url.split('?')[0].toLowerCase();
  if (/bytestart|byterange|[?&]range=/i.test(d.url)) return;
  let kind = null;
  if (/mpegurl/.test(ct) || path.endsWith('.m3u8')) kind = 'hls';
  else if (ct.startsWith('video/') || /\.(mp4|webm|mov|mkv|m4v)$/.test(path)) kind = 'video';
  else if ((ct.startsWith('audio/') && !/\.(ts|m4s)$/.test(path)) || /\.(mp3|m4a|aac)$/.test(path)) kind = 'audio';
  if (!kind) return;
  let size = parseInt(h['content-length'] || '0', 10);
  const cr = (h['content-range'] || '').match(/\/(\d+)$/);
  if (cr) size = parseInt(cr[1], 10);
  if (kind !== 'hls' && size && size < 150 * 1024) return;
  (async () => {
    const list = await getList(d.tabId);
    if (list.some(x => x.url === d.url)) return;
    list.push({ url: d.url, kind, size, ct, t: Date.now() });
    await setList(d.tabId, list.slice(-30));
  })();
}, { urls: ['<all_urls>'], types: ['media', 'xmlhttprequest', 'other', 'object'] }, ['responseHeaders']);

chrome.tabs.onUpdated.addListener((tabId, info) => {
  if (info.status === 'loading' && info.url) setList(tabId, []);
});
chrome.tabs.onRemoved.addListener((tabId) => chrome.storage.session.remove('tab_' + tabId));

/* ---------------- X / Twitter ---------------- */
function xToken(id) { return ((Number(id) / 1e15) * Math.PI).toString(36).replace(/(0+|\.)/g, ''); }

async function resolveX(pageUrl) {
  const m = pageUrl.match(/status(?:es)?\/(\d+)/);
  if (!m) throw new Error('Open the tweet first');
  const id = m[1];
  const r = await fetch(`https://cdn.syndication.twimg.com/tweet-result?id=${id}&lang=en&token=${xToken(id)}`);
  if (!r.ok) throw new Error('X returned HTTP ' + r.status);
  const j = await r.json();
  const out = [];
  (j.mediaDetails || []).forEach(md => {
    if (md.type === 'photo') out.push({ url: md.media_url_https + '?name=orig', ext: 'jpg' });
    else if (md.video_info) {
      const mp4 = (md.video_info.variants || []).filter(v => v.content_type === 'video/mp4').sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
      if (mp4.length) out.push({ url: mp4[0].url, ext: 'mp4' });
    }
  });
  if (!out.length) throw new Error('No media found in this tweet');
  return { prefix: 'x_' + id, items: out };
}

/* ---------------- generic page: use sniffed network streams ---------------- */
function pickBest(list) {
  const vids = list.filter(x => x.kind === 'video').sort((a, b) => (b.size || 0) - (a.size || 0));
  if (vids.length) return vids[0];
  const hls = list.filter(x => x.kind === 'hls');
  if (hls.length) return hls.find(x => /master|index|playlist/i.test(x.url)) || hls[0];
  return list.filter(x => x.kind === 'audio')[0] || null;
}

function startItem(it, tabId) {
  if (it.kind === 'hls') {
    chrome.tabs.create({ url: chrome.runtime.getURL('hls.html') + '?u=' + encodeURIComponent(it.url) + '&n=' + encodeURIComponent('video_' + Date.now()) });
    return;
  }
  download(it.url, nameFromUrl(it.url, it.kind === 'audio' ? 'mp3' : 'mp4')).catch(e => toast(tabId, 'Download failed: ' + e.message));
}

async function saveItems(prefix, items, tabId) {
  let n = 0;
  for (const it of items) {
    n++;
    try { await download(it.url, `${prefix}_${n}.${it.ext}`); } catch (e) { toast(tabId, 'Download failed: ' + e.message); }
  }
}

async function handleGrab(p, tabId) {
  try {
    if (p.type === 'direct') {
      const ext = p.kind === 'image' ? 'jpg' : 'mp4';
      try {
        await download(p.url, nameFromUrl(p.url, ext));
      } catch (e) {
        // fallback: fetch with cookies and save as data URL (images only)
        if (p.kind !== 'image') throw e;
        const r = await fetch(p.url, { credentials: 'include' });
        const b = await r.blob();
        const du = await new Promise(res => { const fr = new FileReader(); fr.onload = () => res(fr.result); fr.readAsDataURL(b); });
        await download(du, nameFromUrl(p.url, ext));
      }
      return;
    }
    // type === 'page'
    const host = new URL(p.url).hostname.replace(/^www\./, '');
    if (/(^|\.)(x|twitter)\.com$/.test(host)) {
      const r = await resolveX(p.url);
      toast(tabId, 'Saving ' + r.items.length + ' file' + (r.items.length > 1 ? 's' : '') + '…');
      await saveItems(r.prefix, r.items, tabId);
      return;
    }
    if (/(^|\.)(youtube\.com|youtu\.be)$/.test(host)) {
      toast(tabId, 'YouTube is not supported on PC — use the Android app');
      return;
    }
    const list = tabId != null ? await getList(tabId) : [];
    const best = pickBest(list);
    if (best) { toast(tabId, 'Downloading…'); startItem(best, tabId); }
    else toast(tabId, 'No stream found yet. Press play first, then tap the button again.');
  } catch (e) {
    toast(tabId, e.message || 'Failed');
  }
}

chrome.runtime.onMessage.addListener((m, sender, reply) => {
  const tabId = sender.tab ? sender.tab.id : (m.tabId != null ? m.tabId : null);
  if (m.cmd === 'grab') handleGrab(m.payload, tabId);
  else if (m.cmd === 'save') saveItems(m.prefix, m.items, tabId);
  else if (m.cmd === 'list') { getList(m.tabId).then(reply); return true; }
  else if (m.cmd === 'dlItem') startItem(m.item, m.tabId);
  return false;
});
