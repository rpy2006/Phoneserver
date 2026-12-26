(() => {
  'use strict';

  const state = {
    csrfToken: null,
    session: null,
    overview: null,
    loading: false,
    commands: [],
    paletteOpen: false,
    paletteIndex: 0,
    confirmResolver: null,
    pendingLoginMfa: null,
    currentView: 'overview',
    sidebarCollapsed: false,
    sectionSeq: 0,
    renderedSection: null,
    capabilities: null,
    sectionActions: {},
  };

  const $ = (id) => document.getElementById(id);
  const els = {
    loginView: $('loginView'),
    overviewView: $('overviewView'),
    sectionView: $('sectionView'),
    sectionCards: $('sectionCards'),
    sectionBlocks: $('sectionBlocks'),
    sectionError: $('sectionError'),
    sectionActionError: $('sectionActionError'),
    sectionUpdated: $('sectionUpdated'),
    sectionSource: $('sectionSource'),
    loginForm: $('loginForm'),
    passwordInput: $('passwordInput'),
    mfaFields: $('mfaFields'),
    mfaCodeInput: $('mfaCodeInput'),
    mfaHint: $('mfaHint'),
    loginError: $('loginError'),
    loginSubmitBtn: $('loginSubmitBtn'),
    overviewError: $('overviewError'),
    serverPill: $('serverPill'),
    serverPillText: $('serverPillText'),
    updatedPill: $('updatedPill'),
    networkPill: $('networkPill'),
    sideServerStatus: $('sideServerStatus'),
    pageTitle: $('pageTitle'),
    pageGroup: $('pageGroup'),
    breadcrumbCurrent: $('breadcrumbCurrent'),
    collapseSidebarBtn: $('collapseSidebarBtn'),
    accountPermissionsBtn: $('accountPermissionsBtn'),
    app: $('app'),
    refreshBtn: $('refreshBtn'),
    notifBtn: $('notifBtn'),
    notifPanel: $('notifPanel'),
    notifBadge: $('notifBadge'),
    notifList: $('notifList'),
    notifSubtitle: $('notifSubtitle'),
    themeBtn: $('themeBtn'),
    themeIcon: $('themeIcon'),
    accountBtn: $('accountBtn'),
    accountMenu: $('accountMenu'),
    logoutBtn: $('logoutBtn'),
    accountName: $('accountName'),
    avatar: $('avatar'),
    menuName: $('menuName'),
    menuRole: $('menuRole'),
    actionRefresh: $('actionRefresh'),
    actionStart: $('actionStart'),
    actionStop: $('actionStop'),
    actionRestart: $('actionRestart'),
    actionStatus: $('actionStatus'),
    alertsList: $('alertsList'),
    activityList: $('activityList'),
    healthList: $('healthList'),
    securityList: $('securityList'),
    paletteOverlay: $('paletteOverlay'),
    paletteInput: $('paletteInput'),
    paletteList: $('paletteList'),
    openPaletteBtn: $('openPaletteBtn'),
    confirmOverlay: $('confirmOverlay'),
    confirmTitle: $('confirmTitle'),
    confirmBody: $('confirmBody'),
    confirmCancel: $('confirmCancel'),
    confirmOk: $('confirmOk'),
    menuBtn: $('menuBtn'),
    sidebar: $('sidebar'),
    sidebarBackdrop: $('sidebarBackdrop'),
  };

  function setTheme(theme) {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('ps-admin-theme', theme);
    els.themeIcon.innerHTML = theme === 'dark'
      ? '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2.5M12 19v2.5M4.2 4.2l1.8 1.8M18 18l1.8 1.8M2.5 12H5M19 12h2.5M4.2 19.8 6 18M18 6l1.8-1.8"/>'
      : '<path d="M12 3a7 7 0 1 0 9 9 9 9 0 0 1-9-9Z"/>';
  }

  function initTheme() {
    const saved = localStorage.getItem('ps-admin-theme');
    if (saved === 'dark' || saved === 'light') { setTheme(saved); return; }
    setTheme(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
  }

  function applySidebarCollapsed(collapsed) {
    state.sidebarCollapsed = !!collapsed;
    els.app.classList.toggle('sidebar-collapsed', state.sidebarCollapsed);
    els.collapseSidebarBtn.setAttribute('aria-expanded', state.sidebarCollapsed ? 'false' : 'true');
    els.collapseSidebarBtn.setAttribute('aria-label', state.sidebarCollapsed ? 'Expand sidebar' : 'Collapse sidebar');
    els.collapseSidebarBtn.title = state.sidebarCollapsed ? 'Expand sidebar' : 'Collapse sidebar';
  }

  function initSidebar() {
    applySidebarCollapsed(localStorage.getItem('ps-admin-sidebar-collapsed') === '1');
    els.collapseSidebarBtn.addEventListener('click', () => {
      const next = !state.sidebarCollapsed;
      applySidebarCollapsed(next);
      localStorage.setItem('ps-admin-sidebar-collapsed', next ? '1' : '0');
    });
  }

  function fmtBytes(bytes) {
    if (bytes === null || bytes === undefined || isNaN(bytes) || bytes < 0) return '-';
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let v = Number(bytes), i = 0;
    while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
    const digits = v >= 100 || i === 0 ? 0 : v >= 10 ? 1 : 2;
    return v.toFixed(digits) + ' ' + units[i];
  }

  function fmtNum(n) {
    if (n === null || n === undefined || isNaN(n)) return '-';
    return Number(n).toLocaleString();
  }

  function fmtPct(n) {
    if (n === null || n === undefined || isNaN(n)) return '-';
    return Number(n).toFixed(0) + '%';
  }

  function fmtDuration(ms) {
    if (ms === null || ms === undefined || isNaN(ms) || ms < 0) return '-';
    const s = Math.floor(ms / 1000);
    const d = Math.floor(s / 86400);
    const h = Math.floor((s % 86400) / 3600);
    const m = Math.floor((s % 3600) / 60);
    if (d > 0) return d + 'd ' + h + 'h ' + m + 'm';
    if (h > 0) return h + 'h ' + m + 'm';
    if (m > 0) return m + 'm ' + (s % 60) + 's';
    return s + 's';
  }

  function fmtTime(ms) {
    if (!ms) return '-';
    try { return new Date(ms).toLocaleString(); } catch (_) { return String(ms); }
  }

  function fmtRelative(ms) {
    if (!ms) return '-';
    const diff = Date.now() - ms;
    if (diff < 0) return fmtTime(ms);
    const s = Math.floor(diff / 1000);
    if (s < 60) return s + 's ago';
    const m = Math.floor(s / 60);
    if (m < 60) return m + 'm ago';
    const h = Math.floor(m / 60);
    if (h < 24) return h + 'h ago';
    const d = Math.floor(h / 24);
    return d + 'd ago';
  }

  function esc(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function cssEsc(s) {
    if (window.CSS && typeof CSS.escape === 'function') return CSS.escape(String(s));
    return String(s).replace(/[^a-zA-Z0-9_-]/g, c => '\\' + c);
  }

  async function api(path, opts) {
    opts = opts || {};
    const method = (opts.method || 'GET').toUpperCase();
    const headers = { 'Accept': 'application/json' };
    const isUnsafe = ['POST', 'PUT', 'PATCH', 'DELETE'].includes(method);
    if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
    if (isUnsafe && state.csrfToken) headers['X-Admin-CSRF'] = state.csrfToken;
    let res;
    try {
      res = await fetch(path, {
        method,
        headers,
        credentials: 'same-origin',
        body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
      });
    } catch (_) {
      const err = new Error('Cannot reach PhoneServer. Check your connection and try again.');
      err.status = 0;
      err.offline = true;
      throw err;
    }
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (_) { data = { raw: text }; }
    if (!res.ok) {
      const err = new Error((data && (data.error || data.message)) || ('Request failed (' + res.status + ')'));
      err.status = res.status;
      err.data = data;
      throw err;
    }
    return data;
  }

  function showLogin(message) {
    els.loginView.classList.remove('hidden');
    els.overviewView.classList.add('hidden');
    els.sectionView.classList.add('hidden');
    els.loginError.textContent = message || '';
    els.actionStatus.textContent = '';
    renderNotifications([]);
  }

  function expireSession(message) {
    state.session = null;
    state.csrfToken = null;
    state.capabilities = null;
    state.commands = [];
    state.overview = null;
    showLogin(message);
  }

  function renderNotifications(alerts) {
    const items = Array.isArray(alerts) ? alerts : [];
    const count = items.filter(a => a.severity === 'warning' || a.severity === 'critical').length;
    els.notifBadge.textContent = String(count);
    els.notifBadge.classList.toggle('hidden', count === 0);
    els.notifSubtitle.textContent = count
      ? count + ' active alert' + (count === 1 ? '' : 's')
      : 'No active alerts';
    els.notifList.innerHTML = items.length
      ? items.map(a => '<div class="notif-item ' + esc(a.severity || 'info') + '">' +
          '<div class="notif-title">' + esc(a.title || 'Alert') + '</div>' +
          '<div class="notif-msg">' + esc(a.message || '') + '</div></div>').join('')
      : '<div class="notif-empty">No active notifications.</div>';
  }

  const VIEW_LABELS = {
    overview: 'Overview',
    infrastructure: 'Infrastructure',
    storage: 'Storage',
    network: 'Network',
    security: 'Security',
    developer: 'Developer',
    automation: 'Automation',
    ai: 'AI Center',
    backups: 'Backups',
    applications: 'Applications',
    analytics: 'Analytics',
    activity: 'Activity',
    general: 'General Settings',
    permissions: 'Account and Permissions'
  };

  function viewFromHash() {
    const raw = (window.location.hash || '').replace(/^#\/?/, '').split('?')[0];
    return VIEW_LABELS[raw] ? raw : 'overview';
  }

  function showView(view, opts) {
    opts = opts || {};
    if (!VIEW_LABELS[view]) view = 'overview';
    if (state.currentView !== view) state.renderedSection = null;
    state.currentView = view;
    const navBtn = document.querySelector('.nav-item[data-view="' + cssEsc(view) + '"]');
    els.pageTitle.textContent = VIEW_LABELS[view];
    els.breadcrumbCurrent.textContent = VIEW_LABELS[view];
    els.pageGroup.textContent = (navBtn && navBtn.getAttribute('data-group')) || 'MAIN';
    document.title = VIEW_LABELS[view] + ' · PhoneServer Admin';
    const targetHash = '#/' + view;
    if (opts.updateHash !== false && window.location.hash !== targetHash) {
      if (opts.replaceHash) history.replaceState(null, '', targetHash);
      else window.location.hash = targetHash;
    }
    document.querySelectorAll('.nav-item[data-view], .mobile-nav-item[data-view]').forEach(btn => {
      const active = btn.getAttribute('data-view') === view;
      btn.classList.toggle('active', active);
      if (active && btn.classList.contains('mobile-nav-item')) {
        try { btn.scrollIntoView({ block: 'nearest', inline: 'center' }); } catch (_) {}
      }
    });
    els.loginView.classList.add('hidden');
    if (!state.session) {
      els.overviewView.classList.add('hidden');
      els.sectionView.classList.add('hidden');
      els.loginView.classList.remove('hidden');
      return;
    }
    if (view === 'overview') {
      els.overviewView.classList.remove('hidden');
      els.sectionView.classList.add('hidden');
      loadOverview();
    } else {
      els.overviewView.classList.add('hidden');
      els.sectionView.classList.remove('hidden');
      loadSection(view);
    }
    closeMenus();
  }

  function errorMessage(e, fallback) {
    if (e && (e.offline || (navigator.onLine === false && (e.status === 0 || !e.status)))) {
      return 'You are offline. Reconnect to load live server data.';
    }
    return (e && e.message) || fallback;
  }

  async function loadSection(view) {
    const seq = ++state.sectionSeq;
    els.sectionError.classList.add('hidden');
    if (state.renderedSection !== view) {
      els.sectionActionError.classList.add('hidden');
      els.sectionCards.innerHTML = '<div class="muted small">Loading real server data...</div>';
      els.sectionBlocks.innerHTML = '';
    } else {
      els.sectionUpdated.textContent = 'Updating...';
    }
    try {
      const data = await api('/api/v1/admin/sections/' + encodeURIComponent(view));
      if (state.currentView !== view || seq !== state.sectionSeq) return;
      renderSection(data, view);
    } catch (e) {
      if (state.currentView !== view || seq !== state.sectionSeq) return;
      if (e.status === 401) {
        expireSession('Session expired. Please sign in again.');
        return;
      }
      if (state.renderedSection !== view && !els.sectionCards.children.length) {
        els.sectionCards.innerHTML = '<div class="muted small">No server data available yet.</div>';
      }
      els.sectionError.textContent = errorMessage(e, 'Could not load section.');
      els.sectionError.classList.remove('hidden');
    }
  }

  function cardHtml(c) {
    return '<article class="card">' +
      '<div class="card-label">' + esc(c.label || '') + '</div>' +
      '<div class="card-value">' + esc(c.value == null ? '-' : c.value) + '</div>' +
      '<div class="card-meta">' + esc(c.meta || '') + '</div>' +
    '</article>';
  }

  function blockHtml(b) {
    let inner = '';
    if (b.type === 'kv' || !b.type) {
      inner = '<div class="kv-list">' + (b.rows || []).map(r =>
        '<div class="kv"><div class="kv-label">' + esc(r[0]) + '</div><div class="kv-value">' + esc(r[1] == null ? '-' : r[1]) + '</div></div>'
      ).join('') + '</div>';
    } else if (b.type === 'table') {
      const cols = b.columns || [];
      inner = '<div class="table-wrap"><table class="data-table"><thead><tr>' +
        cols.map(c => '<th>' + esc(c) + '</th>').join('') + '</tr></thead><tbody>' +
        ((b.rows || []).length
          ? (b.rows || []).map(row => '<tr>' + cols.map(c =>
              '<td>' + esc(row[c] == null ? '-' : row[c]) + '</td>').join('') + '</tr>').join('')
          : '<tr><td class="empty-cell" colspan="' + Math.max(1, cols.length) + '">' +
            esc(b.empty || 'No records available.') + '</td></tr>') +
        '</tbody></table></div>';
    } else if (b.type === 'activity') {
      inner = (b.items || []).length
        ? '<div class="activity-list">' + b.items.map(it =>
          '<div class="activity-item"><div class="activity-time" title="' + esc(it.timeText || '') + '">' + esc(it.time || '-') + '</div>' +
          '<div class="activity-type">' + esc(it.type || it.source || 'event') + '</div>' +
          '<div class="activity-msg">' + esc(it.message || '') + '</div></div>').join('') + '</div>'
        : '<div class="empty-state">' + esc(b.empty || 'No recent entries.') + '</div>';
    } else if (b.type === 'alerts') {
      inner = (b.items || []).length
        ? '<div class="stack">' + b.items.map(a =>
          '<div class="alert ' + esc(a.severity || 'info') + '"><div class="alert-title">' + esc(a.title || 'Alert') + '</div>' +
          '<div class="alert-msg">' + esc(a.message || '') + '</div></div>').join('') + '</div>'
        : '<div class="empty-state">' + esc(b.empty || 'No conditions detected.') + '</div>';
    } else if (b.type === 'text') {
      inner = '<pre class="report-text">' + esc(b.text || '') + '</pre>';
    } else if (b.type === 'actions') {
      inner = (b.actions || []).map((a, idx) => {
        const id = esc(a.id || idx);
        const fields = (a.inputs || []).map(inp =>
          '<label class="field"><span>' + esc(inp.label || inp.name) + '</span>' +
          '<input type="' + esc(inp.type || 'text') + '" data-action-input="' + id + '" data-name="' + esc(inp.name) + '"' +
          (inp.required ? ' required' : '') + ' autocomplete="off" placeholder="' + esc(inp.placeholder || '') + '"></label>'
        ).join('');
        return '<div class="action-row">' + fields +
          '<button class="action-btn ' + (a.destructive ? 'danger' : '') + '" data-section-action="' + id + '">' + esc(a.label || a.id) + '</button></div>';
      }).join('') + '<div id="sectionActionStatus" class="muted small action-status" role="status" aria-live="polite"></div>';
    }
    return '<article class="panel"><div class="panel-head"><div>' +
      '<h2>' + esc(b.title || '') + '</h2>' +
      (b.subtitle ? '<p class="muted">' + esc(b.subtitle) + '</p>' : '') +
      '</div></div>' + inner + '</article>';
  }

  function renderSection(data, view) {
    const typed = {};
    els.sectionBlocks.querySelectorAll('[data-action-input]').forEach(el => {
      typed[el.getAttribute('data-action-input') + '|' + el.getAttribute('data-name')] = el.value;
    });
    els.sectionUpdated.textContent = 'Updated: ' + fmtTime(data.generatedAt || Date.now());
    els.sectionSource.textContent = data.subtitle || ('Source: ' + (VIEW_LABELS[view] || view));
    const cards = Array.isArray(data.cards) ? data.cards : [];
    els.sectionCards.innerHTML = cards.map(cardHtml).join('');
    const blocks = Array.isArray(data.blocks) ? data.blocks : [];
    els.sectionBlocks.innerHTML = blocks.map(blockHtml).join('');
    els.sectionBlocks.querySelectorAll('[data-action-input]').forEach(el => {
      if (el.getAttribute('type') === 'password') return;
      const key = el.getAttribute('data-action-input') + '|' + el.getAttribute('data-name');
      if (typed[key] !== undefined) el.value = typed[key];
    });
    state.renderedSection = view;
    state.sectionActions = {};
    blocks.forEach(b => (b.actions || []).forEach(a => { if (a.id) state.sectionActions[a.id] = a; }));
    els.sectionBlocks.querySelectorAll('[data-section-action]').forEach(btn => {
      btn.addEventListener('click', () => runSectionAction(btn.getAttribute('data-section-action')));
    });
  }

  function collectActionInputs(id, action) {
    const body = action.body && typeof action.body === 'object' ? Object.assign({}, action.body)
      : (typeof action.body === 'string' ? JSON.parse(action.body) : {});
    const inputs = action.inputs || [];
    if (!inputs.length) return body;
    inputs.forEach(inp => {
      const el = els.sectionBlocks.querySelector('[data-action-input="' + cssEsc(id) + '"][data-name="' + cssEsc(inp.name) + '"]');
      const raw = el ? el.value.trim() : '';
      if (inp.required && !raw) throw new Error(inp.label + ' is required.');
      if (!raw) return;
      if (inp.type === 'number') {
        const n = Number(raw);
        if (!Number.isFinite(n)) throw new Error(inp.label + ' must be a number.');
        body[inp.name] = Math.trunc(n);
      } else {
        body[inp.name] = raw;
      }
    });
    return body;
  }

  async function runSectionAction(id) {
    const action = state.sectionActions && state.sectionActions[id];
    if (!action) return;
    let body;
    try {
      body = collectActionInputs(id, action);
    } catch (e) {
      els.sectionActionError.textContent = e.message;
      els.sectionActionError.classList.remove('hidden');
      return;
    }
    if (action.destructive || action.confirm) {
      const ok = await confirmAction(action.confirmTitle || (action.label + '?'), action.confirmBody || 'This changes PhoneServer state. Continue?');
      if (!ok) return;
    }
    const statusEl = $('sectionActionStatus');
    if (statusEl) statusEl.textContent = (action.label || 'Action') + '...';
    els.sectionActionError.classList.add('hidden');
    try {
      const opts = { method: action.method || 'POST', body };
      const res = await api(action.path, opts);
      if (statusEl) statusEl.textContent = action.successMessage || ((action.label || 'Action') + ' completed.');
      if (action.refresh !== false) await loadSection(state.currentView);
      await loadCapabilities();
      return res;
    } catch (e) {
      if (e.status === 401) { expireSession('Session expired. Please sign in again.'); return; }
      if (statusEl) statusEl.textContent = '';
      els.sectionActionError.textContent = e.message || 'Action failed.';
      els.sectionActionError.classList.remove('hidden');
    }
  }

  async function refreshActiveView() {
    if (!state.session) return;
    await Promise.all([
      state.currentView === 'overview' ? loadOverview() : loadSection(state.currentView),
      loadCapabilities(),
    ]);
  }

  function setSession(sessionInfo) {
    state.session = sessionInfo;
    state.csrfToken = sessionInfo && sessionInfo.csrfToken ? sessionInfo.csrfToken : state.csrfToken;
    const name = (sessionInfo && sessionInfo.user && (sessionInfo.user.displayName || sessionInfo.user.username)) || 'Administrator';
    els.accountName.textContent = name.split(/\s+/)[0];
    els.avatar.textContent = (name.trim()[0] || 'A').toUpperCase();
    els.menuName.textContent = name;
    els.menuRole.textContent = 'Local admin session';
    if (sessionInfo && sessionInfo.authenticated) loadCapabilities();
  }

  async function loadSession() {
    try {
      const data = await api('/api/v1/admin/auth/session');
      if (data && data.authenticated) {
        setSession(data);
        showView(viewFromHash(), { replaceHash: true });
        return true;
      }
    } catch (_) {}
    state.session = null;
    state.csrfToken = null;
    showLogin();
    return false;
  }

  async function login(password, mfaCode) {
    els.loginError.textContent = '';
    els.loginSubmitBtn.disabled = true;
    els.loginSubmitBtn.textContent = 'Signing in...';
    try {
      const body = { password };
      if (state.pendingLoginMfa && state.pendingLoginMfa.challengeId) {
        body.mfaChallengeId = state.pendingLoginMfa.challengeId;
        body.mfaCode = mfaCode || '';
      }
      const data = await api('/api/v1/admin/auth/login', { method: 'POST', body });
      state.pendingLoginMfa = null;
      els.mfaFields.classList.add('hidden');
      els.mfaCodeInput.value = '';
      setSession(data);
      showView(viewFromHash(), { replaceHash: true });
      els.passwordInput.value = '';
    } catch (e) {
      if (e.data && e.data.mfaRequired) {
        state.pendingLoginMfa = { challengeId: e.data.challengeId, expiresAt: e.data.expiresAt };
        els.mfaFields.classList.remove('hidden');
        els.mfaHint.textContent = 'A second factor is required. Enter your TOTP or recovery code.';
        els.loginError.textContent = 'Enter your MFA code to continue.';
        els.mfaCodeInput.focus();
      } else {
        els.loginError.textContent = e.message || 'Login failed.';
      }
    } finally {
      els.loginSubmitBtn.disabled = false;
      els.loginSubmitBtn.textContent = 'Sign in';
    }
  }

  async function logout() {
    try { await api('/api/v1/admin/auth/logout', { method: 'POST', body: {} }); } catch (_) {}
    expireSession('Signed out.');
  }

  function setActionStatus(msg, isError) {
    els.actionStatus.textContent = msg || '';
    els.actionStatus.style.color = isError ? 'var(--danger)' : '';
  }

  async function runServerAction(action) {
    const labels = { start: 'Start server', stop: 'Stop server', restart: 'Restart server' };
    const destructive = action === 'stop' || action === 'restart';
    if (destructive) {
      const ok = await confirmAction(labels[action] + '?', action === 'restart'
        ? 'This restarts the PhoneServer service. Active connections may be interrupted briefly.'
        : 'This stops the PhoneServer service. The admin page may become unavailable until it is started again.');
      if (!ok) return;
    }
    setActionStatus(labels[action] + '...');
    try {
      if (action === 'restart') {
        await api('/api/v1/system/restart', { method: 'POST', body: { confirm: true } });
      } else {
        await api('/api/v1/system/' + action, { method: 'POST', body: {} });
      }
      setActionStatus(labels[action] + ' request accepted.');
      setTimeout(() => { refreshActiveView(); }, 1200);
    } catch (e) {
      setActionStatus(e.message || 'Action failed.', true);
    }
  }

  function renderKv(listEl, rows) {
    listEl.innerHTML = rows.map(r => (
      '<div class="kv"><div class="kv-label">' + esc(r[0]) + '</div><div class="kv-value">' + esc(r[1]) + '</div></div>'
    )).join('');
  }

  function renderOverview(data) {
    state.overview = data;
    const server = data.server || {};
    const reqs = data.requests || {};
    const res = data.resources || {};
    const net = (data.network && data.network.listeners) ? data.network : {};
    const listeners = net.listeners || {};
    const http = listeners.http || {};
    const https = listeners.https || {};
    const sec = data.security || {};
    const storage = data.storage || {};
    const automation = data.automation || {};

    const running = !!server.running;
    els.serverPill.className = 'status-pill ' + (running ? 'ok' : 'bad');
    els.serverPillText.textContent = running ? 'Server running' : 'Server stopped';
    els.sideServerStatus.textContent = running ? 'Running on port ' + (server.port || '-') : 'Stopped';
    els.updatedPill.textContent = 'Updated: ' + fmtTime(data.generatedAt);
    els.networkPill.textContent = 'Network: ' + (res.networkType || 'unknown') + (res.connected ? ' (connected)' : '');
    renderNotifications(data.alerts);

    $('cardServer').textContent = running ? 'Online' : 'Offline';
    $('cardServerMeta').textContent = 'HTTP ' + (server.port || '-') + (server.httpsRunning ? ' / HTTPS ' + (server.httpsPort || '-') : ' / HTTPS off');

    $('cardUptime').textContent = fmtDuration(server.uptimeMillis || 0);
    const restart = server.restart || {};
    $('cardUptimeMeta').textContent = restart.lastRestartCompletedMillis ? ('Last restart: ' + fmtTime(restart.lastRestartCompletedMillis) + (restart.lastRestartSuccess ? ' (success)' : ' (failed)')) : 'No restart recorded';

    $('cardRequests').textContent = fmtNum(reqs.requestCount);
    $('cardRequestsMeta').textContent = fmtNum(reqs.activeClients) + ' active clients / avg ' + fmtNum(reqs.averageLatencyMillis) + ' ms';

    $('cardErrors').textContent = fmtNum(reqs.errorCount) + ' / ' + fmtNum(reqs.blockedCount);
    $('cardErrorsMeta').textContent = fmtNum(reqs.clientErrorCount) + ' client, ' + fmtNum(reqs.serverErrorCount) + ' server errors';

    const cpu = res.cpuPercent >= 0 ? fmtPct(res.cpuPercent) : '-';
    const ram = res.ramPercent >= 0 ? fmtPct(res.ramPercent) : '-';
    $('cardResources').textContent = cpu + ' / ' + ram;
    $('cardResourcesMeta').textContent = fmtBytes(res.ramUsedBytes) + ' of ' + fmtBytes(res.ramTotalBytes);

    $('cardStorage').textContent = res.storagePercent >= 0 ? fmtPct(res.storagePercent) : '-';
    $('cardStorageMeta').textContent = fmtBytes(res.storageUsedBytes) + ' of ' + fmtBytes(res.storageTotalBytes);

    renderKv(els.healthList, [
      ['Local address', (net.localAddress || '-') + ''],
      ['Public URL', (net.publicAddress || '-') + ''],
      ['HTTP listener', http.running ? ('Running (' + (http.localUrl || '-') + ')') : 'Stopped'],
      ['HTTPS listener', https.running ? ('Running (' + (https.localUrl || '-') + ')') : (https.enabledInConfig ? 'Enabled but not running' : 'Disabled')],
      ['Upload traffic', fmtBytes(reqs.bytesUp)],
      ['Download traffic', fmtBytes(reqs.bytesDown)],
      ['Network RX/TX rate', fmtBytes(res.rxBps) + '/s / ' + fmtBytes(res.txBps) + '/s'],
      ['Battery', (res.batteryPercent >= 0 ? fmtPct(res.batteryPercent) : '-') + (res.charging ? ' (charging)' : '')],
      ['Thermal', res.thermalStatus || '-'],
      ['Projects / files', fmtNum(storage.projectCount) + ' / ' + fmtNum(storage.fileCount)],
    ]);

    renderKv(els.securityList, [
      ['Admin password', sec.passwordConfigured ? 'Configured' : 'Not configured'],
      ['MFA', sec.mfaEnabled ? 'Enabled' : 'Not enabled'],
      ['Remote access', sec.allowRemoteAccess ? 'Enabled' : 'Disabled'],
      ['Access log', sec.accessLogEnabled ? 'Enabled' : 'Unknown'],
      ['Auto-block', sec.autoBlockEnabled ? 'Enabled' : 'Unknown'],
      ['Blocked IP rules', fmtNum(sec.blockedIpCount)],
      ['API tokens', fmtNum(sec.tokenCount)],
      ['Security events (24h)', fmtNum(sec.securityEvents24h)],
      ['Tasks', fmtNum(automation.enabledTasks) + ' enabled / ' + fmtNum(automation.failedTasks) + ' failed'],
      ['Webhooks', fmtNum(automation.enabledWebhooks) + ' enabled / ' + fmtNum(automation.webhookCount) + ' total'],
    ]);

    const alerts = Array.isArray(data.alerts) ? data.alerts : [];
    if (!alerts.length) {
      els.alertsList.innerHTML = '<div class="alert info"><div class="alert-title">No active alerts</div><div class="alert-msg">No critical conditions were detected from current server data.</div></div>';
    } else {
      els.alertsList.innerHTML = alerts.map(a => (
        '<div class="alert ' + esc(a.severity || 'info') + '"><div class="alert-title">' + esc(a.title || 'Alert') + '</div><div class="alert-msg">' + esc(a.message || '') + '</div></div>'
      )).join('');
    }

    const activity = Array.isArray(data.recentActivity) ? data.recentActivity : [];
    if (!activity.length) {
      els.activityList.innerHTML = '<div class="muted small">No recent activity available.</div>';
    } else {
      els.activityList.innerHTML = activity.slice(0, 12).map(item => (
        '<div class="activity-item">' +
          '<div class="activity-time" title="' + esc(fmtTime(item.time)) + '">' + esc(fmtRelative(item.time)) + '</div>' +
          '<div class="activity-type">' + esc(item.type || item.source || 'event') + '</div>' +
          '<div class="activity-msg">' + esc(item.message || '') + '</div>' +
        '</div>'
      )).join('');
    }
  }

  async function loadOverview() {
    if (state.loading) return;
    state.loading = true;
    els.overviewError.classList.add('hidden');
    els.refreshBtn.disabled = true;
    try {
      const data = await api('/api/v1/admin/overview');
      renderOverview(data);
    } catch (e) {
      if (e.status === 401) {
        expireSession('Session expired. Please sign in again.');
        return;
      }
      els.overviewError.textContent = errorMessage(e, 'Could not load overview.');
      els.overviewError.classList.remove('hidden');
    } finally {
      state.loading = false;
      els.refreshBtn.disabled = false;
    }
  }

  const ACTION_PATHS = {
    'server-start': '/api/v1/system/start',
    'server-stop': '/api/v1/system/stop',
    'server-restart': '/api/v1/system/restart',
    'maintenance-verify-backups': '/api/v1/system/maintenance/verify-backups',
    'maintenance-clean': '/api/v1/system/maintenance/clean',
    'network-diagnostics': '/api/v1/network/diagnostics',
    'security-scan': '/api/v1/admin/security/scan',
    'security-revoke-sessions': '/api/v1/admin/security/revoke-sessions',
  };

  function localCommands() {
    return [
      { id: 'open-overview', label: 'Open Overview', category: 'Navigation', section: 'overview' },
      { id: 'refresh', label: 'Refresh current view', category: 'Navigation' },
      { id: 'toggle-theme', label: 'Toggle theme', category: 'Appearance' },
      { id: 'logout', label: 'Log out', category: 'Session' },
      { id: 'open-infrastructure', label: 'Open Infrastructure', category: 'Navigation', section: 'infrastructure' },
      { id: 'open-storage', label: 'Open Storage', category: 'Navigation', section: 'storage' },
      { id: 'open-network', label: 'Open Network', category: 'Navigation', section: 'network' },
      { id: 'open-security', label: 'Open Security', category: 'Navigation', section: 'security' },
      { id: 'open-developer', label: 'Open Developer', category: 'Navigation', section: 'developer' },
      { id: 'open-automation', label: 'Open Automation', category: 'Navigation', section: 'automation' },
      { id: 'open-ai', label: 'Open AI Center', category: 'Navigation', section: 'ai' },
      { id: 'open-backups', label: 'Open Backups', category: 'Navigation', section: 'backups' },
      { id: 'open-applications', label: 'Open Applications', category: 'Navigation', section: 'applications' },
      { id: 'open-analytics', label: 'Open Analytics', category: 'Navigation', section: 'analytics' },
      { id: 'open-activity', label: 'Open Activity', category: 'Navigation', section: 'activity' },
      { id: 'open-general', label: 'Open General Settings', category: 'Navigation', section: 'general' },
      { id: 'open-permissions', label: 'Open Account and Permissions', category: 'Navigation', section: 'permissions' },
      { id: 'server-start', label: 'Start server', category: 'Infrastructure', destructive: true },
      { id: 'server-stop', label: 'Stop server', category: 'Infrastructure', destructive: true },
      { id: 'server-restart', label: 'Restart server', category: 'Infrastructure', destructive: true },
      { id: 'maintenance-verify-backups', label: 'Verify backups', category: 'Storage' },
      { id: 'maintenance-clean', label: 'Clean temporary files', category: 'Storage', destructive: true },
      { id: 'network-diagnostics', label: 'Run network diagnostics', category: 'Network' },
      { id: 'security-scan', label: 'Run security scan', category: 'Security' },
      { id: 'security-revoke-sessions', label: 'Revoke other admin sessions', category: 'Security', destructive: true },
    ].map(c => Object.assign({ implemented: true, available: true, local: true }, c));
  }

  function buildCommands() {
    const commands = [];
    const caps = state.capabilities;
    const source = caps && Array.isArray(caps.commands) && caps.commands.length
      ? caps.commands : localCommands();
    const local = {
      'toggle-theme': () => setTheme(document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark'),
      'logout': logout,
    };
    source.forEach(c => {
      if (c.implemented === false || c.available === false) return;
      let run = null;
      if (c.id === 'refresh') run = refreshActiveView;
      else if (c.id === 'toggle-theme') run = local['toggle-theme'];
      else if (c.id === 'logout') run = local.logout;
      else if (c.id && c.id.startsWith('open-')) {
        const view = c.section || c.id.slice(5);
        run = () => showView(view);
      } else if (c.id === 'server-start' || c.id === 'server-stop' || c.id === 'server-restart') {
        run = () => runServerAction(c.id.slice(7));
      } else if (ACTION_PATHS[c.id]) {
        const path = ACTION_PATHS[c.id];
        run = () => runPaletteCommand(c, path);
      }
      if (!run) return;
      commands.push({
        id: c.id,
        label: c.label,
        category: c.category || 'Actions',
        destructive: !!c.destructive,
        run,
      });
    });
    // Keep palette usable even if capabilities endpoint is temporarily unavailable.
    if (!commands.length) {
      localCommands().forEach(c => {
        let run = null;
        if (c.id === 'refresh') run = refreshActiveView;
        else if (c.id === 'toggle-theme') run = local['toggle-theme'];
        else if (c.id === 'logout') run = local.logout;
        else if (c.id && c.id.startsWith('open-')) run = () => showView(c.section || c.id.slice(5));
        else if (c.id === 'server-start' || c.id === 'server-stop' || c.id === 'server-restart') run = () => runServerAction(c.id.slice(7));
        else if (ACTION_PATHS[c.id]) run = () => runPaletteCommand(c, ACTION_PATHS[c.id]);
        if (run) commands.push({ id: c.id, label: c.label, category: c.category || 'Actions', destructive: !!c.destructive, run });
      });
    }
    state.commands = commands;
  }

  async function runPaletteCommand(c, path) {
    const body = c.id === 'server-restart' || c.id === 'maintenance-clean' ? { confirm: true }
      : c.id === 'network-diagnostics' ? { type: 'all' } : {};
    if (c.destructive) {
      const ok = await confirmAction(c.label + '?', 'This runs an implemented PhoneServer operation. Continue?');
      if (!ok) return;
    }
    try {
      await api(path, { method: 'POST', body });
      await refreshActiveView();
    } catch (e) {
      if (e.status === 401) { expireSession('Session expired. Please sign in again.'); return; }
      if (state.currentView !== 'overview' && els.sectionActionError) {
        els.sectionActionError.textContent = e.message || 'Action failed.';
        els.sectionActionError.classList.remove('hidden');
      } else {
        setActionStatus(e.message || 'Action failed.', true);
      }
    }
  }

  async function loadCapabilities() {
    try {
      state.capabilities = await api('/api/v1/admin/capabilities');
      buildCommands();
    } catch (_) {
      state.capabilities = null;
    }
  }

  function openPalette() {
    buildCommands();
    els.paletteOverlay.classList.remove('hidden');
    els.paletteOverlay.setAttribute('aria-hidden', 'false');
    els.paletteInput.value = '';
    state.paletteOpen = true;
    state.paletteIndex = 0;
    renderPalette();
    setTimeout(() => els.paletteInput.focus(), 0);
  }

  function closePalette() {
    els.paletteOverlay.classList.add('hidden');
    els.paletteOverlay.setAttribute('aria-hidden', 'true');
    state.paletteOpen = false;
  }

  function filteredCommands() {
    const q = els.paletteInput.value.trim().toLowerCase();
    if (!q) return state.commands;
    return state.commands.filter(c => (c.label + ' ' + c.category).toLowerCase().includes(q));
  }

  function renderPalette() {
    const items = filteredCommands();
    if (state.paletteIndex >= items.length) state.paletteIndex = Math.max(0, items.length - 1);
    if (!items.length) {
      els.paletteList.innerHTML = '<div class="palette-empty">No matching commands.</div>';
      return;
    }
    let html = '';
    let lastCat = null;
    items.forEach((cmd, idx) => {
      if (cmd.category !== lastCat) {
        html += '<div class="palette-group">' + esc(cmd.category) + '</div>';
        lastCat = cmd.category;
      }
      html += '<button class="palette-item ' + (idx === state.paletteIndex ? 'selected' : '') + '" data-idx="' + idx + '">' +
        '<span class="label">' + esc(cmd.label) + '</span>' +
        '<span class="meta">' + (cmd.destructive ? 'Requires confirmation' : 'Ready') + '</span>' +
      '</button>';
    });
    els.paletteList.innerHTML = html;
    els.paletteList.querySelectorAll('.palette-item').forEach(btn => {
      btn.addEventListener('click', () => {
        const idx = Number(btn.getAttribute('data-idx'));
        runPaletteIndex(idx);
      });
    });
  }

  async function runPaletteIndex(idx) {
    const items = filteredCommands();
    const cmd = items[idx];
    if (!cmd) return;
    closePalette();
    await cmd.run();
  }

  function confirmAction(title, body) {
    els.confirmTitle.textContent = title;
    els.confirmBody.textContent = body;
    els.confirmOverlay.classList.remove('hidden');
    els.confirmOverlay.setAttribute('aria-hidden', 'false');
    return new Promise(resolve => { state.confirmResolver = resolve; });
  }

  function closeConfirm(result) {
    els.confirmOverlay.classList.add('hidden');
    els.confirmOverlay.setAttribute('aria-hidden', 'true');
    if (state.confirmResolver) state.confirmResolver(result);
    state.confirmResolver = null;
  }

  function bindEvents() {
    els.loginForm.addEventListener('submit', (e) => {
      e.preventDefault();
      login(els.passwordInput.value, els.mfaCodeInput.value);
    });

    els.refreshBtn.addEventListener('click', refreshActiveView);
    els.actionRefresh.addEventListener('click', loadOverview);
    els.actionStart.addEventListener('click', () => runServerAction('start'));
    els.actionStop.addEventListener('click', () => runServerAction('stop'));
    els.actionRestart.addEventListener('click', () => runServerAction('restart'));
    els.logoutBtn.addEventListener('click', () => { closeMenus(); logout(); });
    els.accountPermissionsBtn.addEventListener('click', () => { closeMenus(); showView('permissions'); });

    els.themeBtn.addEventListener('click', () => {
      setTheme(document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark');
    });

    els.notifBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      els.accountMenu.classList.remove('open');
      els.accountBtn.setAttribute('aria-expanded', 'false');
      const open = els.notifPanel.classList.toggle('open');
      els.notifBtn.setAttribute('aria-expanded', open ? 'true' : 'false');
    });
    els.notifList.addEventListener('click', (e) => {
      if (!e.target.closest('.notif-item')) return;
      closeMenus();
      showView('overview');
    });

    els.accountBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      els.notifPanel.classList.remove('open');
      els.notifBtn.setAttribute('aria-expanded', 'false');
      const open = els.accountMenu.classList.toggle('open');
      els.accountBtn.setAttribute('aria-expanded', open ? 'true' : 'false');
    });
    document.addEventListener('click', closeMenus);

    els.openPaletteBtn.addEventListener('click', openPalette);
    els.paletteOverlay.addEventListener('click', (e) => { if (e.target === els.paletteOverlay) closePalette(); });
    els.paletteInput.addEventListener('input', () => { state.paletteIndex = 0; renderPalette(); });
    els.paletteInput.addEventListener('keydown', (e) => {
      const items = filteredCommands();
      if (e.key === 'ArrowDown') { e.preventDefault(); state.paletteIndex = Math.min(items.length - 1, state.paletteIndex + 1); renderPalette(); }
      else if (e.key === 'ArrowUp') { e.preventDefault(); state.paletteIndex = Math.max(0, state.paletteIndex - 1); renderPalette(); }
      else if (e.key === 'Enter') { e.preventDefault(); runPaletteIndex(state.paletteIndex); }
      else if (e.key === 'Escape') { e.preventDefault(); closePalette(); }
    });

    els.confirmCancel.addEventListener('click', () => closeConfirm(false));
    els.confirmOk.addEventListener('click', () => closeConfirm(true));
    els.confirmOverlay.addEventListener('click', (e) => { if (e.target === els.confirmOverlay) closeConfirm(false); });

    els.menuBtn.addEventListener('click', () => {
      const open = els.sidebar.classList.toggle('open');
      els.menuBtn.setAttribute('aria-expanded', open ? 'true' : 'false');
      els.sidebarBackdrop.classList.toggle('hidden', !open);
    });
    els.sidebarBackdrop.addEventListener('click', closeMenus);

    document.querySelectorAll('.nav-item[data-view], .mobile-nav-item[data-view]').forEach(btn => {
      btn.addEventListener('click', () => {
        const view = btn.getAttribute('data-view') || 'overview';
        showView(view);
      });
    });

    window.addEventListener('hashchange', () => {
      const view = viewFromHash();
      if (view !== state.currentView) showView(view, { updateHash: false });
    });

    document.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        if (state.paletteOpen) closePalette(); else openPalette();
      }
      if (e.key === 'Escape') {
        if (state.confirmResolver) closeConfirm(false);
        else if (state.paletteOpen) closePalette();
        else closeMenus();
      }
    });
  }

  function closeMenus() {
    els.accountMenu.classList.remove('open');
    els.accountBtn.setAttribute('aria-expanded', 'false');
    els.notifPanel.classList.remove('open');
    els.notifBtn.setAttribute('aria-expanded', 'false');
    els.sidebar.classList.remove('open');
    els.menuBtn.setAttribute('aria-expanded', 'false');
    if (els.sidebarBackdrop) els.sidebarBackdrop.classList.add('hidden');
  }

  function updateConnectivityPill() {
    if (navigator.onLine === false) {
      els.networkPill.textContent = 'Offline';
      return;
    }
    const res = state.overview && state.overview.resources;
    if (res) {
      els.networkPill.textContent = 'Network: ' + (res.networkType || 'unknown') +
        (res.connected ? ' (connected)' : '');
    } else {
      els.networkPill.textContent = 'Network: online';
    }
  }

  function bindConnectivity() {
    const update = () => {
      document.documentElement.classList.toggle('offline', navigator.onLine === false);
      updateConnectivityPill();
    };
    window.addEventListener('online', () => { update(); refreshActiveView(); });
    window.addEventListener('offline', update);
    update();
    setInterval(() => {
      if (!state.session || document.hidden || navigator.onLine === false) return;
      if (state.paletteOpen || state.confirmResolver) return;
      refreshActiveView();
    }, 30000);
  }

  async function init() {
    initTheme();
    initSidebar();
    buildCommands();
    bindEvents();
    bindConnectivity();
    await loadSession();
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
