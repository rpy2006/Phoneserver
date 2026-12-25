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
  };

  const $ = (id) => document.getElementById(id);
  const els = {
    loginView: $('loginView'),
    overviewView: $('overviewView'),
    unavailableView: $('unavailableView'),
    unavailableTitle: $('unavailableTitle'),
    unavailableBody: $('unavailableBody'),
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
    refreshBtn: $('refreshBtn'),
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

  async function api(path, opts) {
    opts = opts || {};
    const method = (opts.method || 'GET').toUpperCase();
    const headers = { 'Accept': 'application/json' };
    const isUnsafe = ['POST', 'PUT', 'PATCH', 'DELETE'].includes(method);
    if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
    if (isUnsafe && state.csrfToken) headers['X-Admin-CSRF'] = state.csrfToken;
    const res = await fetch(path, {
      method,
      headers,
      credentials: 'same-origin',
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
    });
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
    els.unavailableView.classList.add('hidden');
    els.loginError.textContent = message || '';
    els.actionStatus.textContent = '';
  }

  function showOverview() {
    showView('overview');
  }

  function showView(view) {
    const labels = {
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
      activity: 'Activity'
    };
    const label = labels[view] || 'Overview';
    els.pageTitle.textContent = label;
    document.querySelectorAll('.nav-item').forEach(btn => {
      btn.classList.toggle('active', btn.getAttribute('data-view') === view);
    });
    els.loginView.classList.add('hidden');
    if (!state.session) {
      els.overviewView.classList.add('hidden');
      els.unavailableView.classList.add('hidden');
      els.loginView.classList.remove('hidden');
      return;
    }
    if (view === 'overview') {
      els.overviewView.classList.remove('hidden');
      els.unavailableView.classList.add('hidden');
    } else {
      els.overviewView.classList.add('hidden');
      els.unavailableView.classList.remove('hidden');
      els.unavailableTitle.textContent = label + ' is not available yet';
      els.unavailableBody.textContent = 'This section is visible in the admin navigation but is not implemented yet. It will be enabled only when it is backed by real PhoneServer data and controls.';
    }
    closeMenus();
  }

  function setSession(sessionInfo) {
    state.session = sessionInfo;
    state.csrfToken = sessionInfo && sessionInfo.csrfToken ? sessionInfo.csrfToken : state.csrfToken;
    const name = (sessionInfo && sessionInfo.user && (sessionInfo.user.displayName || sessionInfo.user.username)) || 'Administrator';
    els.accountName.textContent = name.split(/\s+/)[0];
    els.avatar.textContent = (name.trim()[0] || 'A').toUpperCase();
    els.menuName.textContent = name;
    els.menuRole.textContent = 'Local admin session';
  }

  async function loadSession() {
    try {
      const data = await api('/api/v1/admin/auth/session');
      if (data && data.authenticated) {
        setSession(data);
        showView('overview');
        await loadOverview();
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
      showView('overview');
      await loadOverview();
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
    state.session = null;
    state.csrfToken = null;
    state.overview = null;
    showLogin('Signed out.');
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
      setTimeout(loadOverview, 1200);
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

    $('cardServer').textContent = running ? 'Online' : 'Offline';
    $('cardServerMeta').textContent = 'HTTP ' + (server.port || '-') + (server.httpsRunning ? ' / HTTPS ' + (server.httpsPort || '-') : ' / HTTPS off');

    $('cardUptime').textContent = fmtDuration(server.uptimeMillis || 0);
    const restart = server.restart || {};
    $('cardUptimeMeta').textContent = restart.lastStatus ? ('Last restart: ' + restart.lastStatus) : 'No restart recorded';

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
        showLogin('Session expired. Please sign in again.');
        return;
      }
      els.overviewError.textContent = e.message || 'Could not load overview.';
      els.overviewError.classList.remove('hidden');
    } finally {
      state.loading = false;
      els.refreshBtn.disabled = false;
    }
  }

  function buildCommands() {
    const commands = [
      { id: 'refresh', label: 'Refresh overview', category: 'Overview', run: loadOverview },
      { id: 'theme', label: 'Toggle theme', category: 'Appearance', run: () => setTheme(document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark') },
      { id: 'logout', label: 'Log out', category: 'Session', run: logout },
      { id: 'start', label: 'Start server', category: 'Infrastructure', run: () => runServerAction('start') },
      { id: 'stop', label: 'Stop server', category: 'Infrastructure', destructive: true, run: () => runServerAction('stop') },
      { id: 'restart', label: 'Restart server', category: 'Infrastructure', destructive: true, run: () => runServerAction('restart') },
    ];
    state.commands = commands;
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

    els.refreshBtn.addEventListener('click', loadOverview);
    els.actionRefresh.addEventListener('click', loadOverview);
    els.actionStart.addEventListener('click', () => runServerAction('start'));
    els.actionStop.addEventListener('click', () => runServerAction('stop'));
    els.actionRestart.addEventListener('click', () => runServerAction('restart'));
    els.logoutBtn.addEventListener('click', () => { closeMenus(); logout(); });

    els.themeBtn.addEventListener('click', () => {
      setTheme(document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark');
    });

    els.accountBtn.addEventListener('click', (e) => {
      e.stopPropagation();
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
    });

    document.querySelectorAll('.nav-item[data-view]').forEach(btn => {
      btn.addEventListener('click', () => {
        const view = btn.getAttribute('data-view') || 'overview';
        showView(view);
      });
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
    els.sidebar.classList.remove('open');
    els.menuBtn.setAttribute('aria-expanded', 'false');
  }

  async function init() {
    initTheme();
    buildCommands();
    bindEvents();
    await loadSession();
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
