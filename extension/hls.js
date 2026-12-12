/* Downloads an HLS (.m3u8) stream segment by segment and saves one file. Supports AES-128 and fMP4. */
const q = new URLSearchParams(location.search);
const src = q.get('u');
const name = (q.get('n') || 'video').replace(/[\\/:*?"<>|]/g, '_');
const $s = document.getElementById('s'), $f = document.getElementById('f');
const say = t => { $s.textContent = t; };

function abs(u, base) { return new URL(u, base).href; }
async function text(u) { const r = await fetch(u); if (!r.ok) throw new Error('HTTP ' + r.status + ' for playlist'); return r.text(); }
async function bytes(u) { const r = await fetch(u); if (!r.ok) throw new Error('HTTP ' + r.status); return new Uint8Array(await r.arrayBuffer()); }

function attrs(line) {
  const o = {}; const re = /([A-Z0-9-]+)=("([^"]*)"|[^,]*)/g; let m;
  while ((m = re.exec(line))) o[m[1]] = m[3] !== undefined ? m[3] : m[2];
  return o;
}

async function run() {
  let url = src, pl = await text(url);
  if (pl.includes('#EXT-X-STREAM-INF')) {                     // master playlist -> best variant
    const lines = pl.split('\n').map(l => l.trim());
    let best = null, bw = -1;
    for (let i = 0; i < lines.length; i++) {
      if (lines[i].startsWith('#EXT-X-STREAM-INF')) {
        const a = attrs(lines[i]); const b = parseInt(a.BANDWIDTH || '0', 10);
        const next = lines.slice(i + 1).find(l => l && !l.startsWith('#'));
        if (next && b > bw) { bw = b; best = next; }
      }
    }
    if (!best) throw new Error('No variants in playlist');
    url = abs(best, url); pl = await text(url);
  }
  const lines = pl.split('\n').map(l => l.trim()).filter(Boolean);
  const segs = []; let key = null, map = null, seq = 0, fmp4 = false;
  for (const l of lines) {
    if (l.startsWith('#EXT-X-MEDIA-SEQUENCE:')) seq = parseInt(l.split(':')[1], 10) || 0;
    else if (l.startsWith('#EXT-X-KEY')) {
      const a = attrs(l);
      key = a.METHOD === 'AES-128' ? { uri: abs(a.URI, url), iv: a.IV || null } : null;
    } else if (l.startsWith('#EXT-X-MAP')) { map = abs(attrs(l).URI, url); fmp4 = true; }
    else if (!l.startsWith('#')) { segs.push({ u: abs(l, url), seq: seq + segs.length, key }); }
  }
  if (!segs.length) throw new Error('Playlist has no segments');
  if (segs.some(s => s.key) && !crypto.subtle) throw new Error('Encrypted stream not supported here');

  const keyCache = {};
  async function decrypt(buf, s) {
    if (!s.key) return buf;
    const kb = keyCache[s.key.uri] || (keyCache[s.key.uri] = await bytes(s.key.uri));
    let iv;
    if (s.key.iv) { const h = s.key.iv.replace(/^0x/i, '').padStart(32, '0'); iv = new Uint8Array(h.match(/../g).map(x => parseInt(x, 16))); }
    else { iv = new Uint8Array(16); new DataView(iv.buffer).setUint32(12, s.seq); }
    const ck = await crypto.subtle.importKey('raw', kb, 'AES-CBC', false, ['decrypt']);
    return new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-CBC', iv }, ck, buf));
  }

  const parts = new Array(segs.length); let done = 0, idx = 0;
  const initBuf = map ? await bytes(map) : null;
  async function worker() {
    while (idx < segs.length) {
      const i = idx++;
      let buf, tries = 0;
      for (;;) { try { buf = await bytes(segs[i].u); break; } catch (e) { if (++tries > 3) throw e; await new Promise(r => setTimeout(r, 600)); } }
      parts[i] = await decrypt(buf, segs[i]);
      done++; $f.style.width = (done / segs.length * 100).toFixed(1) + '%';
      say(done + ' / ' + segs.length + ' segments');
    }
  }
  await Promise.all(Array.from({ length: 6 }, worker));
  say('Saving file…');
  const blob = new Blob(initBuf ? [initBuf, ...parts] : parts, { type: fmp4 ? 'video/mp4' : 'video/mp2t' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = 'GrabIt/' + name + (fmp4 ? '.mp4' : '.ts');
  document.body.appendChild(a); a.click();
  say('Done ✓ — saved to your Downloads/GrabIt folder. You can close this tab.');
}
run().catch(e => say('Failed: ' + e.message));
