(() => {
  'use strict';
  const menuButton = document.querySelector('.menu-toggle');
  const mobileMenu = document.getElementById('mobile-menu');
  const year = document.getElementById('year');
  if (year) year.textContent = String(new Date().getFullYear());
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
