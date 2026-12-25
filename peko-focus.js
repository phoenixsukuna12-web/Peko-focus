// One-way bridge: PEKO web -> Android. Call only from button taps. No-op elsewhere.
window.PekoFocus = (() => {
  const open = path => {
    if (!/Android/i.test(navigator.userAgent)) return;
    location.href = `intent://${path}#Intent;scheme=peko;package=app.peko.focus;end`;
  };
  return {
    run: seconds => { const s = Math.round(seconds); if (s > 0) open(`run?secs=${s}`); }, // start or resume
    pause: () => open('pause'),
    end: () => open('end')
  };
})();
