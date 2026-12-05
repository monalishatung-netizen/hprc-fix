(function () {
  try {
    var b = window.BspAndroidBridge;
    if (!b || typeof b.getThemeJson !== 'function') return;
    var t = JSON.parse(b.getThemeJson());
    var r = document.documentElement;
    r.setAttribute('data-theme', t.dark ? 'dark' : 'light');
    r.style.setProperty('--brand', t.brand);
    r.style.setProperty('--deep', t.deep);
    r.style.setProperty('--page', 'linear-gradient(165deg,' + t.bgTop + ',' + t.bgMid + ' 55%,' + t.bgBottom + ')');
  } catch (e) {}
})();
