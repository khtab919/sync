(() => {
  'use strict';
  const button = document.querySelector('[data-download]');
  const label = button?.querySelector('.download-label');
  const status = document.getElementById('download-status');
  const menuButton = document.querySelector('.menu-toggle');
  const mobileMenu = document.getElementById('mobile-menu');
  const year = document.getElementById('year');
  if (year) year.textContent = String(new Date().getFullYear());
  const config = window.RELAXIA_RELEASE || {};
  let validUrl = '';
  try {
    const parsed = new URL(config.apkUrl, location.origin);
    const firstParty = parsed.origin === location.origin && parsed.pathname === '/latest.apk';
    if (config.verified === true && parsed.protocol === 'https:' && !parsed.username && !parsed.password && !parsed.port && !parsed.search && !parsed.hash && firstParty && /^[a-f0-9]{64}$/i.test(config.sha256 || '') && typeof config.version === 'string' && /^\d+\.\d+\.\d+$/.test(config.version)) validUrl = parsed.href;
  } catch (_) {}
  if (button && validUrl) {
    button.href = validUrl;
    let busy = false;
    button.addEventListener('click', async event => {
      event.preventDefault();
      if (busy) return;
      busy = true;
      button.setAttribute('aria-busy','true');
      label.textContent = 'جارٍ تحميل التطبيق…';
      status.textContent = 'الرجاء إبقاء الصفحة مفتوحة حتى يكتمل التحميل.';
      try {
        const response = await fetch('https://raw.githubusercontent.com/khtab919/sync/relaxia-download/Relaxia-11.7.36.apk', {credentials:'omit',referrerPolicy:'no-referrer'});
        if (!response.ok) throw Error('download');
        const bytes = await response.arrayBuffer();
        if (bytes.byteLength !== config.sizeBytes) throw Error('size');
        const hash = Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)), b=>b.toString(16).padStart(2,'0')).join('');
        if (hash !== config.sha256) throw Error('invalid');
        const link = document.createElement('a');
        link.href = URL.createObjectURL(new Blob([bytes],{type:'application/vnd.android.package-archive'}));
        link.download = 'Relaxia-'+config.version+'.apk';
        document.body.append(link);
        link.click();
        link.remove();
        setTimeout(()=>URL.revokeObjectURL(link.href),120000);
        status.textContent = 'تحقّق من التنزيلات في متصفحك.';
      } catch (_) {
        status.textContent = 'تعذّر تنزيل النسخة والتحقق منها. أعد المحاولة.';
      } finally {
        busy = false;
        button.removeAttribute('aria-busy');
        label.textContent = 'تحميل Relaxia APK';
      }
    });
    button.rel = 'noopener noreferrer';
    button.removeAttribute('aria-disabled');
    button.setAttribute('aria-label', 'تنزيل تطبيق Relaxia لأجهزة أندرويد');
    label.textContent = 'تحميل Relaxia APK';
    status.textContent = 'نسخة Android الموقعة: ' + config.version;
  }
  const portal = window.RELAXIA_WEB || {};
  try {
    const target = new URL(portal.url);
    if (portal.verified === true && target.protocol === 'https:' && ['relaxia.space','relaxia-mobile-production.up.railway.app'].includes(target.hostname) && !target.port && !target.username && !target.password && target.pathname === '/web/' && !target.search && !target.hash) {
      const login = document.querySelector('[data-portal="login"]');
      const signup = document.querySelector('[data-portal="signup"]');
      login.href = target.href + '?view=login'; login.removeAttribute('aria-disabled');
      // Pilot build: public account creation stays closed even if a stale config says otherwise.
      signup.removeAttribute('href'); signup.setAttribute('aria-disabled','true');
      document.getElementById('portal-status').textContent = 'الوصول التجريبي للحساب المصرّح فقط؛ إنشاء الحساب غير مفعّل.';
    }
  } catch (_) {}
  const closeMenu = () => {
    if (!menuButton || !mobileMenu) return;
    menuButton.setAttribute('aria-expanded', 'false');
    mobileMenu.hidden = true;
  };
  menuButton?.addEventListener('click', () => {
    const expanded = menuButton.getAttribute('aria-expanded') === 'true';
    menuButton.setAttribute('aria-expanded', String(!expanded));
    if (mobileMenu) mobileMenu.hidden = expanded;
  });
  mobileMenu?.querySelectorAll('a').forEach(link => link.addEventListener('click', closeMenu));
  document.addEventListener('keydown', (event) => { if (event.key === 'Escape') closeMenu(); });
  const navLinks = [...document.querySelectorAll('.desktop-nav .nav-link')];
  const sections = [...document.querySelectorAll('main section[id]')].filter(s => ['home', 'features', 'challenges', 'about'].includes(s.id));
  if ('IntersectionObserver' in window) {
    const observer = new IntersectionObserver(entries => {
      entries.forEach(entry => {
        if (!entry.isIntersecting) return;
        navLinks.forEach(link => link.classList.toggle('active', link.getAttribute('href') === '#' + entry.target.id));
      });
    }, { rootMargin:'-120px 0px -58% 0px', threshold: 0 });
    sections.forEach(section => observer.observe(section));
  }
})();
