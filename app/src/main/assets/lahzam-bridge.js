/* Lahzam Android ilovasi: sahifa boshlanishidan oldin ishga tushadi (faqat app.lahzam.uz) */
(function () {
  if (window.__lzApk) return;
  window.__lzApk = 1;
  window.LAHZAM_APP = { android: true, version: '%VERSION%' };

  function post(o) {
    try { if (window.LahzamAndroid) window.LahzamAndroid.postMessage(JSON.stringify(o)); } catch (e) {}
  }

  // 📲 Ilova ichida: sayt o'zini o'rnatilgan ilova (PWA) deb biladi, "o'rnating" oynasi chiqmaydi
  try { sessionStorage.setItem('lz_and_ok', '1'); } catch (e) {}
  var mm = window.matchMedia;
  if (mm) {
    window.matchMedia = function (q) {
      if (/display-mode\s*:\s*standalone/i.test(String(q))) {
        return {
          matches: true, media: String(q), onchange: null,
          addListener: function () {}, removeListener: function () {},
          addEventListener: function () {}, removeEventListener: function () {},
          dispatchEvent: function () { return false; }
        };
      }
      return mm.call(window, q);
    };
  }

  // 💾 Fayl (blob/data) ni bo'laklab ilovaga yuborish: galereyaga saqlash yoki ulashish
  var STEP = 3 * 256 * 1024;
  function sendBlob(blob, name, mode, group) {
    var id = 'f' + Date.now() + Math.random().toString(36).slice(2, 8);
    post({ t: 'fs', id: id, name: name || '', mime: blob.type || '', mode: mode, g: group || '' });
    var off = 0;
    (function next() {
      if (off >= blob.size) { post({ t: 'fe', id: id }); return; }
      var r = new FileReader();
      r.onload = function () {
        var s = String(r.result);
        post({ t: 'fc', id: id, d: s.slice(s.indexOf(',') + 1) });
        off += STEP; next();
      };
      r.onerror = function () { post({ t: 'fx', id: id }); };
      r.readAsDataURL(blob.slice(off, off + STEP));
    })();
  }
  // Saytning CSP'si blob: ga fetch qilishni taqiqlaydi, shuning uchun blob obyektining o'zini eslab qolamiz
  var BLOBS = new Map();
  var cou = URL.createObjectURL, rou = URL.revokeObjectURL;
  URL.createObjectURL = function (o) {
    var u = cou.apply(URL, arguments);
    try { if (o instanceof Blob) BLOBS.set(u, o); } catch (e) {}
    return u;
  };
  URL.revokeObjectURL = function (u) {
    setTimeout(function () { BLOBS.delete(u); }, 60000);
    return rou.apply(URL, arguments);
  };
  function dataBlob(u) {
    var i = u.indexOf(','), meta = u.slice(5, i), b64 = /;base64/i.test(meta);
    var s = b64 ? atob(u.slice(i + 1)) : decodeURIComponent(u.slice(i + 1));
    var a = new Uint8Array(s.length);
    for (var k = 0; k < s.length; k++) a[k] = s.charCodeAt(k) & 255;
    return new Blob([a], { type: meta.split(';')[0] || '' });
  }
  function saveUrl(u, name) {
    var b = null;
    try { b = BLOBS.get(u) || (/^data:/i.test(u) ? dataBlob(u) : null); } catch (e) {}
    if (b) { sendBlob(b, name, 'save'); return; }
    fetch(u).then(function (r) { return r.blob(); })
      .then(function (bl) { sendBlob(bl, name, 'save'); })
      .catch(function () { post({ t: 'toast', m: 'Saqlab bo‘lmadi' }); });
  }
  window.__lzSaveUrl = saveUrl;

  function handleA(a) {
    var h = a && a.href ? String(a.href) : '';
    if (a && a.hasAttribute && a.hasAttribute('download') && /^(blob|data):/i.test(h)) {
      saveUrl(h, a.getAttribute('download') || '');
      return true;
    }
    return false;
  }
  var oc = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (handleA(this)) return;
    return oc.apply(this, arguments);
  };
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
    if (a && handleA(a)) { e.preventDefault(); e.stopPropagation(); }
  }, true);

  // 📤 Ulashish: Android'ning o'z "Ulashish" oynasi
  try {
    Object.defineProperty(navigator, 'share', {
      configurable: true,
      value: function (d) {
        d = d || {};
        var files = d.files ? Array.prototype.slice.call(d.files) : [];
        var txt = [d.text, d.url].filter(Boolean).join('\n');
        if (!files.length) { post({ t: 'share', title: d.title || '', text: txt }); return Promise.resolve(); }
        var g = 'g' + Date.now();
        post({ t: 'sg', g: g, n: files.length, title: d.title || '', text: txt });
        files.forEach(function (f) { sendBlob(f, f.name, 'share', g); });
        return Promise.resolve();
      }
    });
    Object.defineProperty(navigator, 'canShare', { configurable: true, value: function (d) { return !!d; } });
  } catch (e) {}

  // 🎨 Yuqori panel va pastki chiziq rangi sahifaga mos
  var last = '';
  function bg(el) {
    if (!el) return '';
    var c = getComputedStyle(el).backgroundColor;
    return c && !/rgba\(\s*0\s*,\s*0\s*,\s*0\s*,\s*0\s*\)|transparent/.test(c) ? c : '';
  }
  function theme() {
    var m = document.querySelector('meta[name="theme-color"]');
    var top = (m && m.getAttribute('content')) || '';
    var bottom = bg(document.body) || bg(document.documentElement) || '';
    var k = top + '|' + bottom;
    if (k !== last) { last = k; post({ t: 'theme', top: top, bottom: bottom }); }
  }
  var tt = 0;
  function themeSoon() { clearTimeout(tt); tt = setTimeout(theme, 120); }
  document.addEventListener('DOMContentLoaded', function () {
    theme();
    try {
      var mo = new MutationObserver(themeSoon);
      mo.observe(document.head, { subtree: true, childList: true, attributes: true, attributeFilter: ['content'] });
      mo.observe(document.documentElement, { attributes: true, attributeFilter: ['class', 'style', 'data-theme'] });
      mo.observe(document.body, { attributes: true, attributeFilter: ['class', 'style', 'data-theme'] });
    } catch (e) {}
    setInterval(theme, 2000);
  });
})();
