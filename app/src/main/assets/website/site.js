/* PhoneServer public site - small progressive enhancements, no dependencies. */
(function () {
  'use strict';
  var root = document.documentElement;
  var stored = null;
  try { stored = localStorage.getItem('phoneserver-site-theme'); } catch (e) {}
  if (stored === 'light' || stored === 'dark') root.setAttribute('data-theme', stored);

  function toggleTheme() {
    var next = root.getAttribute('data-theme') === 'light' ? 'dark' : 'light';
    root.setAttribute('data-theme', next);
    try { localStorage.setItem('phoneserver-site-theme', next); } catch (e) {}
  }

  function toggleNav() {
    var nav = document.querySelector('.mobile-nav');
    if (nav) nav.classList.toggle('open');
  }

  function markActive() {
    var here = location.pathname.split('/').pop() || 'index.html';
    document.querySelectorAll('.nav-link').forEach(function (link) {
      var target = (link.getAttribute('href') || '').split('/').pop();
      if (target === here) link.classList.add('active');
    });
  }

  function setYear() {
    document.querySelectorAll('[data-year]').forEach(function (node) {
      node.textContent = String(new Date().getFullYear());
    });
  }

  function copyText(button) {
    var text = button.getAttribute('data-copy') || '';
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(function () { flash(button, 'Copied'); });
    } else {
      var tmp = document.createElement('textarea');
      tmp.value = text; document.body.appendChild(tmp); tmp.select();
      try { document.execCommand('copy'); flash(button, 'Copied'); } catch (e) {}
      document.body.removeChild(tmp);
    }
  }

  function flash(button, label) {
    var old = button.textContent;
    button.textContent = label;
    setTimeout(function () { button.textContent = old; }, 1400);
  }

  function reveal() {
    var items = document.querySelectorAll('.reveal');
    if (!('IntersectionObserver' in window)) {
      items.forEach(function (item) { item.classList.add('visible'); });
      return;
    }
    var observer = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) { entry.target.classList.add('visible'); observer.unobserve(entry.target); }
      });
    }, { threshold: 0.08 });
    items.forEach(function (item) { observer.observe(item); });
  }

  document.addEventListener('click', function (event) {
    var theme = event.target.closest('[data-theme-toggle]');
    if (theme) { toggleTheme(); return; }
    var menu = event.target.closest('[data-nav-toggle]');
    if (menu) { toggleNav(); return; }
    var copy = event.target.closest('[data-copy]');
    if (copy) { event.preventDefault(); copyText(copy); }
  });

  document.addEventListener('DOMContentLoaded', function () {
    markActive();
    setYear();
    reveal();
  });
})();
