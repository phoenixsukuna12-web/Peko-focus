
// PEKO Focus: website -> Android companion
// Android handles scheduled focus/break transitions natively.
window.PekoFocus = (() => {
  const isAndroid = () => /Android/i.test(navigator.userAgent);

  const open = path => {
    if (!isAndroid()) {
      alert('PEKO Focus requires the Android companion app for DND.');
      return;
    }

    location.href =
      `intent://${path}#Intent;scheme=peko;package=app.peko.focus;end`;
  };

  return {
    start: plan => {
      if (!Array.isArray(plan) || !plan.length) return;
      const value = plan.map(p =>
        `${p.focus ? 'F' : 'B'}:${Math.round(p.ms)}`
      ).join(',');

      open(`start?plan=${encodeURIComponent(value)}`);
    },

    phase: (ms, focus) => {
      const duration = Math.round(ms);
      if (duration > 0) {
        open(`phase?ms=${duration}&focus=${focus ? 1 : 0}`);
      }
    },

    pause: () => open('pause'),

    resume: (ms, focus) => {
      const duration = Math.round(ms);
      if (duration > 0) {
        open(`resume?ms=${duration}&focus=${focus ? 1 : 0}`);
      }
    },

    end: () => open('end')
  };
})();
