(async () => {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  document.getElementById('page').onclick = () => {
    chrome.tabs.sendMessage(tab.id, { cmd: 'resolvePage' }).catch(() => {});
    window.close();
  };
  const list = (await chrome.runtime.sendMessage({ cmd: 'list', tabId: tab.id })) || [];
  const box = document.getElementById('list');
  if (!list.length) { box.innerHTML = '<div class="empty">No separate streams detected yet. Play the video, then reopen.</div>'; return; }
  list.slice().reverse().forEach(it => {
    const d = document.createElement('div'); d.className = 'row';
    let host = ''; try { host = new URL(it.url).hostname; } catch (e) {}
    const mb = it.size ? (it.size / 1048576).toFixed(1) + ' MB' : '';
    d.innerHTML = '<div class="t"><div class="n"></div><div class="m"></div></div><button>Download</button>';
    d.querySelector('.n').textContent = it.url.split('?')[0].split('/').pop() || host;
    d.querySelector('.m').textContent = [it.kind === 'hls' ? 'HLS stream' : it.kind, mb, host].filter(Boolean).join(' · ');
    d.querySelector('button').onclick = () => { chrome.runtime.sendMessage({ cmd: 'dlItem', item: it, tabId: tab.id }); window.close(); };
    box.appendChild(d);
  });
})();
