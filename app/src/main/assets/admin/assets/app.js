const API_BASE = '/api/v1';
const state = {
  session: null,
  routes: [],
  allRoutes: [],
  current: '/admin',
  selectedProject: '',
  notifications: [],
  bootstrap: null,
  poll: null
};

document.addEventListener('DOMContentLoaded', init);

async function init() {
  bindGlobalEvents();
  applyStoredTheme();
  try {
    try {
      await applyBootstrap(await request('/admin/bootstrap'));
    } catch (bootstrapError) {
      state.session = await request('/admin/session');
      await loadRoutes();
    }
    showApp();
    let path = window.location.pathname;
    if (path === '/admin/login' || path === '/admin/login/' || path === '/admin' || path === '/admin/') path = '/admin';
    if (path !== '/admin') state.bootstrap = null;
    navigate(path, false);
    state.poll = window.setInterval(refreshCurrent, 30000);
  } catch (error) {
    showLogin(error.message);
  }
}

function byId(id) { return document.getElementById(id); }

function cookie(name) {
  const parts = document.cookie ? document.cookie.split(';') : [];
  for (const part of parts) {
    const index = part.indexOf('=');
    if (index < 0) continue;
    if (part.substring(0, index).trim() === name) return decodeURIComponent(part.substring(index + 1).trim());
  }
  return '';
}

async function request(path, options) {
  const opts = options || {};
  const method = (opts.method || 'GET').toUpperCase();
  const headers = Object.assign({ 'Accept': 'application/json' }, opts.headers || {});
  let body;
  if (opts.body !== undefined && opts.body !== null) {
    if (opts.raw) {
      body = opts.body;
    } else {
      headers['Content-Type'] = 'application/json';
      body = JSON.stringify(opts.body);
    }
  }
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) headers['X-CSRF-Token'] = cookie('ps_admin_csrf');
  const url = path.startsWith('http') || path.startsWith(API_BASE) ? path : API_BASE + path;
  const response = await fetch(url, {
    method: method,
    headers: headers,
    body: body,
    credentials: 'same-origin'
  });
  let data = null;
  try { data = await response.json(); } catch (error) { data = null; }
  if (!response.ok) {
    const message = data && (data.error || data.message) ? (data.error || data.message) : ('HTTP ' + response.status);
    if (response.status === 401 && !path.includes('/auth/login') && !opts.ignoreUnauthorized) showLogin(message);
    const error = new Error(message);
    error.status = response.status;
    error.data = data;
    throw error;
  }
  return data;
}

function bindGlobalEvents() {
  byId('login-form').addEventListener('submit', async function (event) {
    event.preventDefault();
    const errorBox = byId('login-error');
    errorBox.hidden = true;
    const button = this.querySelector('button');
    button.disabled = true;
    try {
      await request('/admin/auth/login', {
        method: 'POST',
        body: {
          username: byId('login-username').value,
          password: byId('login-password').value
        },
        ignoreUnauthorized: true
      });
      byId('login-password').value = '';
      try {
        await applyBootstrap(await request('/admin/bootstrap'));
      } catch (bootstrapError) {
        state.session = await request('/admin/session');
        await loadRoutes();
      }
      showApp();
      navigate('/admin', true);
      if (state.poll) window.clearInterval(state.poll);
      state.poll = window.setInterval(refreshCurrent, 30000);
    } catch (error) {
      errorBox.textContent = error.message;
      errorBox.hidden = false;
    } finally {
      button.disabled = false;
    }
  });

  byId('menu-button').addEventListener('click', openSidebar);
  byId('close-sidebar').addEventListener('click', closeSidebar);
  byId('sidebar-overlay').addEventListener('click', closeSidebar);
  byId('theme-button').addEventListener('click', toggleTheme);
  byId('notification-button').addEventListener('click', function (event) {
    event.stopPropagation();
    togglePanel('notification-panel', 'profile-panel');
  });
  byId('profile-button').addEventListener('click', function (event) {
    event.stopPropagation();
    togglePanel('profile-panel', 'notification-panel');
  });
  document.addEventListener('click', function (event) {
    if (!event.target.closest('.notification-wrap')) byId('notification-panel').hidden = true;
    if (!event.target.closest('.profile-wrap')) byId('profile-panel').hidden = true;
  });
  byId('nav-search').addEventListener('input', filterNav);
  window.addEventListener('popstate', function () { navigate(window.location.pathname, false); });

  document.addEventListener('click', handleActionClicks);
  document.addEventListener('submit', handleFormSubmits);
  document.addEventListener('change', handleChangeEvents);
}

function applyStoredTheme() {
  if (window.localStorage.getItem('phoneserver-admin-theme') === 'dark') document.body.classList.add('dark');
}

function toggleTheme() {
  document.body.classList.toggle('dark');
  window.localStorage.setItem('phoneserver-admin-theme', document.body.classList.contains('dark') ? 'dark' : 'light');
}

function openSidebar() {
  document.body.classList.add('nav-open');
  byId('sidebar-overlay').hidden = false;
}

function closeSidebar() {
  document.body.classList.remove('nav-open');
  byId('sidebar-overlay').hidden = true;
}

function togglePanel(showId, hideId) {
  const show = byId(showId);
  const hide = byId(hideId);
  hide.hidden = true;
  show.hidden = !show.hidden;
}

function showLogin(message) {
  byId('app-view').hidden = true;
  byId('login-view').hidden = false;
  if (message) {
    byId('login-error').textContent = message;
    byId('login-error').hidden = false;
  }
}

function showApp() {
  byId('app-view').hidden = false;
  byId('login-view').hidden = true;
  const user = state.session.user || {};
  byId('profile-name').textContent = user.displayName || user.username || 'Admin';
  byId('profile-initials').textContent = (user.username || 'A').substring(0, 1).toUpperCase();
  byId('profile-panel').innerHTML =
    '<h4>' + esc(user.displayName || user.username || 'Admin') + '</h4>' +
    '<div class="popover-row">' + esc(user.roleLabel || user.role || '') + '</div>' +
    '<div class="popover-row"><button class="ghost wide" data-action="logout">Sign out</button></div>';
  byId('api-version').textContent = 'PhoneServer Admin Console';
}

async function loadRoutes() {
  const data = await request('/admin/routes');
  state.routes = data.routes || [];
  state.allRoutes = data.all || state.routes;
  renderNav();
}

function applyBootstrap(data) {
  state.session = data.session || state.session;
  state.routes = data.routes || [];
  state.allRoutes = data.all || state.routes;
  state.bootstrap = data;
  renderNav();
}

function renderNav() {
  const nav = byId('nav');
  nav.innerHTML = '';
  const groups = new Map();
  for (const route of state.routes) {
    if (!groups.has(route.section)) groups.set(route.section, []);
    groups.get(route.section).push(route);
  }
  for (const section of groups.keys()) {
    const heading = document.createElement('div');
    heading.className = 'nav-group';
    heading.textContent = section;
    heading.dataset.group = section;
    nav.appendChild(heading);
    for (const route of groups.get(section)) {
      const link = document.createElement('a');
      link.className = 'nav-link';
      link.href = route.path;
      link.dataset.path = route.path;
      link.dataset.title = route.title;
      link.innerHTML = '<span class="nav-dot"></span><span>' + esc(route.title) + '</span>';
      link.addEventListener('click', function (event) {
        event.preventDefault();
        closeSidebar();
        navigate(route.path, true);
      });
      nav.appendChild(link);
    }
  }
  markActiveNav();
}

function filterNav() {
  const needle = byId('nav-search').value.trim().toLowerCase();
  document.querySelectorAll('.nav-link').forEach(function (link) {
    link.hidden = needle.length > 0 && !(link.dataset.title || '').toLowerCase().includes(needle);
  });
  document.querySelectorAll('.nav-group').forEach(function (group) {
    const links = [];
    let node = group.nextElementSibling;
    while (node && !node.classList.contains('nav-group')) {
      if (node.classList.contains('nav-link')) links.push(node);
      node = node.nextElementSibling;
    }
    group.hidden = needle.length > 0 && links.every(function (link) { return link.hidden; });
  });
}

function markActiveNav() {
  document.querySelectorAll('.nav-link').forEach(function (link) {
    link.classList.toggle('active', link.dataset.path === state.current);
  });
}

function navigate(path, push) {
  let target = state.routes.find(function (route) { return route.path === path; });
  if (!target) {
    target = state.routes[0];
    if (!target) return;
  }
  state.current = target.path;
  if (push) window.history.pushState({}, '', target.path);
  byId('page-title').textContent = target.title;
  byId('breadcrumb').textContent = target.section + ' / ' + target.title;
  markActiveNav();
  document.title = target.title + ' - PhoneServer Admin';
  renderPage(target.path);
  byId('main').focus({ preventScroll: true });
}

async function refreshCurrent() {
  if (document.hidden || !state.session) return;
  if (['/admin', '/admin/server', '/admin/security', '/admin/activity'].includes(state.current)) renderPage(state.current);
}

function esc(value) {
  return String(value === null || value === undefined ? '' : value)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

function fmtBytes(value) {
  const bytes = Number(value || 0);
  if (!isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  const index = Math.min(units.length - 1, Math.floor(Math.log(bytes) / Math.log(1024)));
  return (bytes / Math.pow(1024, index)).toFixed(index === 0 ? 0 : 1) + ' ' + units[index];
}

function fmtDate(value) {
  if (!value) return 'never';
  const date = new Date(Number(value));
  if (isNaN(date.getTime())) return 'unknown';
  return date.toLocaleString();
}

function duration(value) {
  const ms = Math.max(0, Number(value || 0));
  if (ms < 1000) return ms + ' ms';
  if (ms < 60000) return (ms / 1000).toFixed(1) + ' s';
  if (ms < 3600000) return (ms / 60000).toFixed(1) + ' min';
  return (ms / 3600000).toFixed(1) + ' hr';
}

function pill(value, kind) {
  const cls = kind === 'bad' || kind === 'warn' ? kind : '';
  return '<span class="pill ' + cls + '">' + esc(value) + '</span>';
}

function boolPill(value) {
  return value ? pill('enabled') : pill('disabled', 'warn');
}

function pageHead(title, description, actions) {
  return '<div class="page-head"><div><h1>' + esc(title) + '</h1><p>' + esc(description) + '</p></div>' +
    '<div class="page-actions">' + (actions || '') + '</div></div>';
}

function card(title, body, sub) {
  return '<section class="card"><div class="card-head"><div><h2>' + esc(title) + '</h2>' +
    (sub ? '<div class="card-sub">' + esc(sub) + '</div>' : '') + '</div></div>' + body + '</section>';
}

function errorCard(error) {
  return card('Unable to load', '<div class="error-box">' + esc(error.message || error) + '</div>');
}

function table(headers, rows) {
  if (!rows.length) return '<div class="empty">No records available.</div>';
  let html = '<div class="table-wrap"><table><thead><tr>';
  for (const header of headers) html += '<th>' + esc(header) + '</th>';
  html += '</tr></thead><tbody>';
  for (const row of rows) {
    html += '<tr>';
    for (const cell of row) html += '<td>' + cell + '</td>';
    html += '</tr>';
  }
  return html + '</tbody></table></div>';
}

function jsonCard(title, data, key) {
  const value = key && data ? data[key] : data;
  return card(title, '<pre class="code">' + esc(JSON.stringify(value === undefined ? data : value, null, 2)) + '</pre>');
}

function setNotifications(warnings, alerts) {
  const items = [];
  for (const warning of warnings || []) items.push(String(warning));
  if (alerts) items.push(alerts + ' security event(s) in the last hour');
  state.notifications = items;
  const badge = byId('notification-count');
  badge.textContent = String(items.length);
  badge.hidden = items.length === 0;
  byId('notification-panel').innerHTML = '<h4>Notifications</h4>' +
    (items.length ? items.map(function (item) { return '<div class="popover-row">' + esc(item) + '</div>'; }).join('')
      : '<div class="popover-row">No active warnings.</div>');
}

function setMain(html) {
  byId('main').innerHTML = html;
}

function actionButton(action, label, style, data) {
  let attrs = '';
  for (const key of Object.keys(data || {})) attrs += ' data-' + key + '="' + esc(data[key]) + '"';
  return '<button class="' + (style || 'ghost') + '" data-action="' + esc(action) + '"' + attrs + '>' + esc(label) + '</button>';
}

function renderPage(path) {
  closeSidebar();
  const renderers = {
    '/admin': renderDashboard,
    '/admin/server': renderServer,
    '/admin/files': renderFiles,
    '/admin/sharing': renderSharing,
    '/admin/api': renderApi,
    '/admin/developer': renderDeveloper,
    '/admin/webhooks': renderWebhooks,
    '/admin/extensions': renderExtensions,
    '/admin/ads': renderAds,
    '/admin/mail': renderMail,
    '/admin/security': renderSecurity,
    '/admin/backups': renderBackups,
    '/admin/ai': renderAi,
    '/admin/automation': renderAutomation,
    '/admin/users': renderUsers,
    '/admin/settings': renderSettings,
    '/admin/activity': renderActivity,
    '/admin/website': renderWebsite
  };
  const renderer = renderers[path] || renderDashboard;
  renderer();
}

async function renderDashboard() {
  setMain(pageHead('Dashboard', 'Live health and usage from this PhoneServer device.',
    actionButton('refresh-page', 'Refresh', 'secondary')) + '<div class="loading">Loading live data...</div>');
  let data;
  try {
    data = state.bootstrap || await request('/admin/dashboard');
  } catch (error) {
    setMain(pageHead('Dashboard', 'Live health and usage from this PhoneServer device.') + errorCard(error));
    return;
  }
  state.bootstrap = null;
  if (!data || !data.overview) {
    const message = data && (data.dashboardError || data.overviewError)
      ? (data.dashboardError || data.overviewError) : 'dashboard data unavailable';
    setMain(pageHead('Dashboard', 'Live health and usage from this PhoneServer device.')
      + errorCard(new Error(message)));
    return;
  }
  const overview = data.overview;
  const monitor = data.monitor;
  const reliability = data.reliability;
  const health = overview.reliability || reliability || {};
  setNotifications(health.warnings, overview.securityEventsLastHour);
  const status = health.status || (overview.serverRunning ? 'healthy' : 'offline');
  const metrics = [
    ['Server', status, overview.serverRunning ? 'Running' : 'Stopped'],
    ['Health score', (health.healthScore === undefined ? 'n/a' : health.healthScore), 'Reliability index'],
    ['Requests', monitor && monitor.server ? monitor.server.requestCount : (health.requestCount || 0), 'Total handled'],
    ['Uptime', duration(overview.uptimeMillis), 'Current process']
  ];
  let html = pageHead('Dashboard', 'Live health and usage from this PhoneServer device.',
    actionButton('navigate', 'Open Website', 'primary', { path: '/admin/website' })
    + actionButton('navigate', 'Open Server', 'secondary', { path: '/admin/server' })
    + actionButton('refresh-page', 'Refresh', 'secondary'));
  html += '<div class="grid cols-4">';
  for (const metric of metrics) {
    html += '<section class="card"><div class="metric-label">' + esc(metric[2]) + '</div>' +
      '<div class="metric">' + esc(metric[1]) + '</div><div class="card-sub">' + esc(metric[0]) + '</div></section>';
  }
  html += '</div><div class="grid cols-2 stack-top">';
  html += card('Reliability', '<div class="status-list">' +
    row('Average latency', duration(health.averageLatencyMillis)) +
    row('Storage used', (health.storageUsedPercent || 0) + '%') +
    row('Memory used', (health.ramUsedPercent || 0) + '%') +
    row('Security events / hour', overview.securityEventsLastHour || 0) +
    '</div>', status);
  html += card('Content', '<div class="status-list">' +
    row('Projects', overview.content ? overview.content.projects : 0) +
    row('Databases', overview.content ? overview.content.databases : 0) +
    row('Files', overview.content ? overview.content.files : 0) +
    row('File bytes', fmtBytes(overview.content ? overview.content.fileBytes : 0)) +
    row('Backups', overview.backups || 0) +
    '</div>', 'Authoritative on-device storage');
  html += '</div>';
  html += card('Website shortcuts', '<div class="status-list">'
    + row('Manage site', actionButton('navigate', 'Open Website', 'secondary', { path: '/admin/website' }))
    + row('Public site', '<a href="/" target="_blank" rel="noopener">Open /</a>')
    + '</div>', 'Edit the site served from on-device storage.');
  html += '<div class="grid cols-2 stack-top">';
  html += card('Warnings', (health.warnings && health.warnings.length
    ? '<div class="status-list">' + health.warnings.map(function (warning) { return '<div class="status-row">' + esc(warning) + '</div>'; }).join('') + '</div>'
    : '<div class="empty">No active warnings reported.</div>'));
  html += card('Recent security events', table(['Time', 'Type', 'IP'], (overview.recentSecurityEvents || []).slice(0, 8).map(function (event) {
    return [fmtDate(event.time), esc(event.type), esc(event.ip)];
  })));
  html += '</div>';
  setMain(html);
}

function row(label, value) {
  return '<div class="status-row"><span class="muted">' + esc(label) + '</span><strong>' + value + '</strong></div>';
}

async function renderServer() {
  setMain(pageHead('Server', 'Monitor and control the Android HTTP server.', actionButton('refresh-page', 'Refresh', 'secondary')) + '<div class="loading">Loading server data...</div>');
  const results = await Promise.allSettled([request('/system/monitor'), request('/system/reliability'), request('/admin/settings')]);
  let html = pageHead('Server', 'Monitor and control the Android HTTP server.',
    actionButton('server-control', 'Start', 'primary', { actionName: 'start' }) +
    actionButton('server-control', 'Restart', 'secondary', { actionName: 'restart' }) +
    actionButton('server-control', 'Stop', 'danger', { actionName: 'stop' }));
  for (const result of results) {
    if (result.status === 'rejected') { html += errorCard(result.reason); continue; }
  }
  if (results[0].status === 'fulfilled') html += jsonCard('Live monitor', results[0].value);
  if (results[1].status === 'fulfilled') html += jsonCard('Reliability', results[1].value);
  if (results[2].status === 'fulfilled') html += jsonCard('Server configuration', results[2].value);
  setMain(html);
}

async function renderFiles() {
  setMain(pageHead('File Manager', 'Browse project files stored by the Android app.') + '<div class="loading">Loading projects...</div>');
  try {
    const data = await request('/projects');
    const projects = data.projects || [];
    state.selectedProject = state.selectedProject || (projects[0] ? projects[0].id : '');
    const options = projects.map(function (project) {
      return '<option value="' + esc(project.id) + '"' + (project.id === state.selectedProject ? ' selected' : '') + '>' + esc(project.name) + '</option>';
    }).join('');
    let html = pageHead('File Manager', 'Browse project files stored by the Android app.');
    html += card('Project', '<label>Select project<select id="project-select">' + options + '</select></label>' +
      (projects.length ? '<div class="form-actions">' +
        actionButton('folder-create', 'Create folder', 'secondary') +
        '<input id="folder-name" placeholder="Folder path" aria-label="Folder path">' +
        '</div>' : '<div class="empty">Create a project in the Android app first.</div>'));
    html += '<div class="grid cols-2">';
    html += '<section class="card"><div class="card-head"><h2>Files</h2></div><div id="files-panel" class="loading">Select a project.</div></section>';
    html += '<section class="card"><div class="card-head"><h2>Upload</h2></div>' +
      '<form data-form="file-upload" class="form-grid">' +
      '<label class="full">File<input type="file" name="file" required></label>' +
      '<label>Folder<input name="folder" placeholder="optional"></label>' +
      '<label>Description<input name="description" placeholder="optional"></label>' +
      '<div class="form-actions full"><button class="primary" type="submit">Upload</button></div></form></section>';
    html += '</div>';
    html += '<section class="card"><div class="card-head"><h2>Folders</h2></div><div id="folders-panel" class="loading">Loading folders...</div></section>';
    setMain(html);
    if (projects.length) await loadProjectFiles();
  } catch (error) {
    setMain(pageHead('File Manager', 'Browse project files stored by the Android app.') + errorCard(error));
  }
}

async function loadProjectFiles() {
  if (!state.selectedProject) return;
  const base = '/projects/' + encodeURIComponent(state.selectedProject);
  const filesPanel = byId('files-panel');
  const foldersPanel = byId('folders-panel');
  if (!filesPanel || !foldersPanel) return;
  try {
    const files = await request(base + '/files');
    filesPanel.innerHTML = table(['Name', 'Folder', 'Size', 'Modified', 'Actions'], (files.files || []).map(function (file) {
      return [
        esc(file.name),
        esc(file.folder || '/'),
        fmtBytes(file.sizeBytes),
        fmtDate(file.createdAt || file.updatedAt),
        actionButton('delete-project-file', 'Delete', 'danger', { id: file.id, project: state.selectedProject })
      ];
    }));
  } catch (error) {
    filesPanel.innerHTML = '<div class="error-box">' + esc(error.message) + '</div>';
  }
  try {
    const folders = await request(base + '/folders');
    foldersPanel.innerHTML = table(['Path', 'Created', 'Actions'], (folders.folders || []).map(function (folder) {
      return [esc(folder.path), fmtDate(folder.createdAt),
        actionButton('delete-project-folder', 'Delete', 'danger', { path: folder.path, project: state.selectedProject })];
    }));
  } catch (error) {
    foldersPanel.innerHTML = '<div class="error-box">' + esc(error.message) + '</div>';
  }
}

async function renderSharing() {
  setMain(pageHead('Sharing', 'Manage share links and review access history.') + '<div class="loading">Loading share data...</div>');
  try {
    const data = await request('/admin/sharing');
    let html = pageHead('Sharing', 'Manage share links and review access history.');
    html += '<section class="card"><div class="card-head"><h2>Create share link</h2></div>' +
      '<form data-form="share-create" class="form-grid">' +
      '<label>Name<input name="name" required></label>' +
      '<label>Root path<input name="rootPath" placeholder="relative path" required></label>' +
      '<label>Type<select name="type"><option value="folder">Folder</option><option value="file">File</option></select></label>' +
      '<label>Permission<select name="permission"><option value="download">Download</option><option value="view">View</option></select></label>' +
      '<label>Expires at (ms epoch)<input name="expiresAt" type="number" min="0" value="0"></label>' +
      '<label>Max downloads<input name="maxDownloads" type="number" min="0" value="0"></label>' +
      '<label class="full">Password<input name="password" type="password" placeholder="optional"></label>' +
      '<div class="form-actions full"><button class="primary" type="submit">Create link</button></div></form></section>';
    html += '<section class="card"><div class="card-head"><h2>Share links</h2></div>' +
      table(['Name', 'Path', 'Status', 'Downloads', 'Actions'], (data.links || []).map(function (link) {
        return [esc(link.name), esc(link.rootPath), pill(link.status, link.status === 'active' ? '' : 'warn'),
          esc(link.downloadCount + (link.maxDownloads > 0 ? '/' + link.maxDownloads : '')),
          actionButton('rotate-share', 'Rotate', 'secondary', { id: link.id }) + ' ' +
          actionButton('delete-share', 'Delete', 'danger', { id: link.id })];
      })) + '</section>';
    html += '<section class="card"><div class="card-head"><h2>Access history</h2></div>' +
      table(['Time', 'Link', 'IP', 'Allowed'], (data.access || []).slice(0, 50).map(function (event) {
        return [fmtDate(event.time), esc(event.linkId || event.shareId || ''), esc(event.ip), boolPill(event.allowed)];
      })) + '</section>';
    setMain(html);
  } catch (error) {
    setMain(pageHead('Sharing', 'Manage share links and review access history.') + errorCard(error));
  }
}

async function renderApi() {
  setMain(pageHead('API Explorer', 'Versioned endpoint index and token management.') + '<div class="loading">Loading API data...</div>');
  try {
    const index = await request('');
    const tokens = await request('/tokens');
    let html = pageHead('API Explorer', 'Versioned endpoint index and token management.');
    html += '<section class="card"><div class="card-head"><h2>Create token</h2></div>' +
      '<form data-form="token-create" class="form-grid">' +
      '<label>Name<input name="name" required></label>' +
      '<label>Role<select name="role"><option value="viewer">Viewer</option><option value="editor">Editor</option><option value="admin">Admin</option></select></label>' +
      '<label>Project ID<input name="projectId" placeholder="optional"></label>' +
      '<label>Expires at (ms epoch)<input name="expiresAt" type="number" min="0" value="0"></label>' +
      '<div class="form-actions full"><button class="primary" type="submit">Create token</button></div></form></section>';
    html += '<section class="card"><div class="card-head"><h2>API tokens</h2></div>' +
      table(['Name', 'Prefix', 'Role', 'Status', 'Actions'], (tokens.tokens || []).map(function (token) {
        const status = token.revoked ? 'revoked' : (token.suspended ? 'suspended' : 'active');
        return [esc(token.name), esc(token.keyPrefix || token.prefix || ''), esc(token.role || ''),
          pill(status, status === 'active' ? '' : 'warn'),
          actionButton('toggle-token', token.suspended ? 'Unsuspend' : 'Suspend', 'secondary', { id: token.id, suspended: token.suspended ? 'false' : 'true' }) +
          ' ' + actionButton('delete-token', 'Revoke', 'danger', { id: token.id })];
      })) + '</section>';
    html += jsonCard('Endpoints', index);
    setMain(html);
  } catch (error) {
    setMain(pageHead('API Explorer', 'Versioned endpoint index and token management.') + errorCard(error));
  }
}

async function renderDeveloper() {
  setMain(pageHead('Developer', 'API usage and extension diagnostics.') + '<div class="loading">Loading developer data...</div>');
  const results = await Promise.allSettled([request('/developer/overview'), request('/developer/usage'), request('/developer/extensions')]);
  let html = pageHead('Developer', 'API usage and extension diagnostics.');
  results.forEach(function (result) {
    if (result.status === 'fulfilled') html += jsonCard('Developer data', result.value);
    else html += errorCard(result.reason);
  });
  setMain(html);
}

async function renderWebhooks() {
  setMain(pageHead('Webhooks', 'Configure event delivery and inspect recent attempts.') + '<div class="loading">Loading webhooks...</div>');
  try {
    const data = await request('/system/webhooks');
    let html = pageHead('Webhooks', 'Configure event delivery and inspect recent attempts.');
    html += '<section class="card"><div class="card-head"><h2>Create webhook</h2></div>' +
      '<form data-form="webhook-create" class="form-grid">' +
      '<label>Name<input name="name" required></label>' +
      '<label>URL<input name="url" required></label>' +
      '<label>Events<input name="events" placeholder="comma separated events" required></label>' +
      '<label>Timeout seconds<input name="timeoutSeconds" type="number" min="1" value="10"></label>' +
      '<div class="form-actions full"><button class="primary" type="submit">Create webhook</button></div></form></section>';
    html += '<section class="card"><div class="card-head"><h2>Configured webhooks</h2></div>' +
      table(['Name', 'URL', 'Status', 'Actions'], (data.webhooks || []).map(function (hook) {
        return [esc(hook.name), esc(hook.url), esc(hook.lastStatus || 'never'),
          actionButton('test-webhook', 'Test', 'secondary', { id: hook.id }) + ' ' +
          actionButton('delete-webhook', 'Delete', 'danger', { id: hook.id })];
      })) + '</section>';
    setMain(html);
  } catch (error) {
    setMain(pageHead('Webhooks', 'Configure event delivery and inspect recent attempts.') + errorCard(error));
  }
}

async function renderExtensions() {
  setMain(pageHead('Extensions', 'Installed developer extensions and activity.') + '<div class="loading">Loading extensions...</div>');
  try {
    const data = await request('/developer/extensions');
    let html = pageHead('Extensions', 'Installed developer extensions and activity.');
    html += '<section class="card"><div class="card-head"><h2>Installed extensions</h2></div>' +
      table(['Name', 'Version', 'State', 'Permissions'], (data.extensions || []).map(function (extension) {
        return [esc(extension.name || extension.id), esc(extension.version || ''),
          pill(extension.enabled === false ? 'disabled' : 'enabled', extension.enabled === false ? 'warn' : ''),
          esc((extension.permissions || []).join(', '))];
      })) + '</section>';
    html += jsonCard('Activity', data.activity || []);
    setMain(html);
  } catch (error) {
    setMain(pageHead('Extensions', 'Installed developer extensions and activity.') + errorCard(error));
  }
}

async function renderAds() {
  setMain(pageHead('Ad Network', 'Ad network status exposed to the admin console.') + '<div class="loading">Loading ad network status...</div>');
  try {
    const data = await request('/admin/ads');
    let html = pageHead('Ad Network', 'Ad network status exposed to the admin console.');
    html += card('Integration status', '<div class="status-list">' +
      row('Available through this API', boolPill(data.available)) +
      row('Service endpoint', esc(data.endpoint)) +
      row('Note', esc(data.note)) + '</div>');
    setMain(html);
  } catch (error) {
    setMain(pageHead('Ad Network', 'Ad network status exposed to the admin console.') + errorCard(error));
  }
}

async function renderMail() {
  setMain(pageHead('Mail', 'Configured SMTP and IMAP accounts.') + '<div class="loading">Loading mail accounts...</div>');
  try {
    const data = await request('/admin/mail');
    let html = pageHead('Mail', 'Configured SMTP and IMAP accounts.');
    html += '<section class="card"><div class="card-head"><h2>Accounts</h2></div>' +
      table(['Name', 'Email', 'SMTP', 'IMAP', 'Password'], (data.accounts || []).map(function (account) {
        return [esc(account.name), esc(account.email), esc(account.smtpHost + ':' + account.smtpPort),
          esc(account.imapHost + ':' + account.imapPort), boolPill(account.passwordSet)];
      })) + '</section>';
    html += jsonCard('Raw account data', data);
    setMain(html);
  } catch (error) {
    setMain(pageHead('Mail', 'Configured SMTP and IMAP accounts.') + errorCard(error));
  }
}

async function renderSecurity() {
  setMain(pageHead('Security Center', 'Authentication events, blocked IPs and protection settings.') + '<div class="loading">Loading security data...</div>');
  try {
    const data = await request('/admin/security');
    let html = pageHead('Security Center', 'Authentication events, blocked IPs and protection settings.');
    html += '<section class="card"><div class="card-head"><h2>Blocked IPs</h2></div>' +
      table(['IP', 'Reason', 'Expires', 'Actions'], (data.blocks || []).map(function (block) {
        return [esc(block.ip), esc(block.reason || ''), block.expiresAt ? fmtDate(block.expiresAt) : 'permanent',
          actionButton('unblock-ip', 'Unblock', 'secondary', { ip: block.ip })];
      })) + '</section>';
    html += '<section class="card"><div class="card-head"><h2>Security events</h2></div>' +
      table(['Time', 'Type', 'Severity', 'IP', 'Detail'], (data.events || []).slice(0, 100).map(function (event) {
        return [fmtDate(event.time), esc(event.type), pill(event.severity, event.severity === 'high' ? 'bad' : ''),
          esc(event.ip), esc(event.detail)];
      })) + '</section>';
    html += jsonCard('Settings', data.settings || {});
    setMain(html);
  } catch (error) {
    setMain(pageHead('Security Center', 'Authentication events, blocked IPs and protection settings.') + errorCard(error));
  }
}

async function renderBackups() {
  setMain(pageHead('Backups', 'Backup inventory and maintenance verification.') + '<div class="loading">Loading backups...</div>');
  try {
    const data = await request('/admin/backups');
    let html = pageHead('Backups', 'Backup inventory and maintenance verification.');
    html += '<section class="card"><div class="card-head"><h2>Backup inventory</h2></div>' +
      table(['Project', 'File', 'Size', 'Valid', 'Created'], (data.backups || []).map(function (backup) {
        return [esc(backup.projectId), esc(backup.fileName), fmtBytes(backup.sizeBytes),
          boolPill(backup.valid), fmtDate(backup.createdAt)];
      })) + '</section>';
    html += jsonCard('Maintenance', data.maintenance || {});
    setMain(html);
  } catch (error) {
    setMain(pageHead('Backups', 'Backup inventory and maintenance verification.') + errorCard(error));
  }
}

async function renderAi() {
  setMain(pageHead('AI Assistant', 'Provider configuration, insights, history and available actions.') + '<div class="loading">Loading AI data...</div>');
  const results = await Promise.allSettled([
    request('/ai/settings'), request('/ai/insights'), request('/ai/history'), request('/ai/catalog')
  ]);
  const titles = ['Settings', 'Insights', 'History', 'Action catalog'];
  let html = pageHead('AI Assistant', 'Provider configuration, insights, history and available actions.');
  results.forEach(function (result, index) {
    if (result.status === 'fulfilled') html += jsonCard(titles[index], result.value);
    else html += card(titles[index], '<div class="error-box">' + esc(result.reason.message) + '</div>');
  });
  setMain(html);
}

async function renderAutomation() {
  setMain(pageHead('Automation', 'Scheduled tasks and automation settings.') + '<div class="loading">Loading automation data...</div>');
  const results = await Promise.allSettled([
    request('/system/automation'), request('/system/tasks'), request('/system/notifications')
  ]);
  let html = pageHead('Automation', 'Scheduled tasks and automation settings.');
  results.forEach(function (result) {
    if (result.status === 'rejected') html += errorCard(result.reason);
  });
  if (results[1].status === 'fulfilled') {
    html += '<section class="card"><div class="card-head"><h2>Scheduled tasks</h2></div>' +
      table(['Task', 'Enabled', 'Next run', 'Last result'], (results[1].value.tasks || []).map(function (task) {
        return [esc(task.name || task.id), boolPill(task.enabled), fmtDate(task.nextRunAt),
          esc(task.lastStatus || task.lastError || 'never')];
      })) + '</section>';
  }
  if (results[0].status === 'fulfilled') html += jsonCard('Automation settings', results[0].value);
  if (results[2].status === 'fulfilled') html += jsonCard('Notifications', results[2].value);
  setMain(html);
}

async function renderUsers() {
  setMain(pageHead('Users & Roles', 'Administrative accounts, roles and active sessions.') + '<div class="loading">Loading users...</div>');
  try {
    const users = await request('/admin/users');
    const roles = await request('/admin/roles');
    const sessions = await request('/admin/sessions');
    let html = pageHead('Users & Roles', 'Administrative accounts, roles and active sessions.');
    html += '<section class="card"><div class="card-head"><h2>Create user</h2></div>' +
      '<form data-form="user-create" class="form-grid">' +
      '<label>Username<input name="username" required></label>' +
      '<label>Display name<input name="displayName"></label>' +
      '<label>Role<select name="role">' + (roles.roles || []).map(function (role) {
        return '<option value="' + esc(role.role) + '">' + esc(role.label) + '</option>';
      }).join('') + '</select></label>' +
      '<label>Password<input name="password" type="password" minlength="10" required></label>' +
      '<div class="form-actions full"><button class="primary" type="submit">Create user</button></div></form></section>';
    html += '<section class="card"><div class="card-head"><h2>Users</h2></div>' +
      table(['Username', 'Role', 'Status', 'Last login', 'Actions'], (users.users || []).map(function (user) {
        return [esc(user.username), esc(user.roleLabel), pill(user.status, user.status === 'active' ? '' : 'warn'),
          fmtDate(user.lastLoginAt),
          actionButton('revoke-user-sessions', 'Revoke sessions', 'secondary', { id: user.id }) + ' ' +
          actionButton('delete-user', 'Delete', 'danger', { id: user.id })];
      })) + '</section>';
    html += '<section class="card"><div class="card-head"><h2>Roles</h2></div>' +
      table(['Role', 'Permissions'], (roles.roles || []).map(function (role) {
        return [esc(role.label), esc((role.permissions || []).join(', '))];
      })) + '</section>';
    html += '<section class="card"><div class="card-head"><h2>Sessions</h2></div>' +
      table(['Subject', 'IP', 'Expires', 'Active', 'Actions'], (sessions.sessions || []).map(function (session) {
        return [esc(session.subjectId), esc(session.ip), fmtDate(session.expiresAt), boolPill(session.active),
          actionButton('revoke-session', 'Revoke', 'danger', { id: session.id })];
      })) + '</section>';
    setMain(html);
  } catch (error) {
    setMain(pageHead('Users & Roles', 'Administrative accounts, roles and active sessions.') + errorCard(error));
  }
}

async function renderSettings() {
  setMain(pageHead('Settings', 'Server, remote access and security configuration.') + '<div class="loading">Loading settings...</div>');
  try {
    const data = await request('/admin/settings');
    const remote = data.remoteSettings || {};
    const security = data.securitySettings || {};
    let html = pageHead('Settings', 'Server, remote access and security configuration.');
    html += '<section class="card"><div class="card-head"><h2>Configuration</h2></div>' +
      '<form data-form="settings-save" class="form-grid">' +
      '<label>Username<input name="username" value="' + esc(data.username) + '"></label>' +
      '<label>Allowed CORS origins<input name="allowedOrigins" value="' + esc(data.allowedOrigins || '') + '"></label>' +
      '<label>API rate limit / minute<input name="apiRateLimitPerMinute" type="number" min="1" value="' + esc(data.apiRateLimitPerMinute) + '"></label>' +
      '<label>Access password<input name="accessPassword" type="password" placeholder="leave blank to keep current"></label>' +
      '<label><input type="checkbox" name="startOnBoot" ' + (data.startOnBoot ? 'checked' : '') + '> Start on boot</label>' +
      '<label><input type="checkbox" name="allowRemoteAccess" ' + (data.allowRemoteAccess ? 'checked' : '') + '> Allow remote access</label>' +
      '<label><input type="checkbox" name="showHiddenFiles" ' + (data.showHiddenFiles ? 'checked' : '') + '> Show hidden files</label>' +
      '<label>Session TTL (minutes)<input name="sessionTtlMinutes" type="number" value="' + esc(remote.sessionTtlMinutes) + '"></label>' +
      '<label>Failed login limit<input name="maxFailedLoginAttempts" type="number" value="' + esc(remote.maxFailedLoginAttempts) + '"></label>' +
      '<label><input type="checkbox" name="autoBlockEnabled" ' + (security.autoBlockEnabled ? 'checked' : '') + '> Automatic IP blocking</label>' +
      '<label><input type="checkbox" name="accessLogEnabled" ' + (security.accessLogEnabled ? 'checked' : '') + '> Access logging</label>' +
      '<div class="form-actions full"><button class="primary" type="submit">Save settings</button></div></form></section>';
    html += jsonCard('Remote and security settings', data);
    setMain(html);
  } catch (error) {
    setMain(pageHead('Settings', 'Server, remote access and security configuration.') + errorCard(error));
  }
}

async function renderActivity() {
  setMain(pageHead('Activity Log', 'Administrative audit events backed by the on-device log.') + '<div class="loading">Loading activity...</div>');
  try {
    const data = await request('/admin/audit?limit=500');
    let html = pageHead('Activity Log', 'Administrative audit events backed by the on-device log.');
    html += '<section class="card"><div class="card-head"><h2>Events</h2></div>' +
      table(['Time', 'Event', 'Actor', 'Target', 'IP', 'Allowed'], (data.entries || []).map(function (entry) {
        return [fmtDate(entry.timestamp), esc(entry.event), esc(entry.actor), esc(entry.subject),
          esc(entry.ip), boolPill(entry.allowed)];
      })) + '</section>';
    setMain(html);
  } catch (error) {
    setMain(pageHead('Activity Log', 'Administrative audit events backed by the on-device log.') + errorCard(error));
  }
}

async function renderWebsite() {
  setMain(pageHead('Website', 'Manage the files served at / from on-device storage.',
    actionButton('website-import', 'Import full site', 'primary') + actionButton('refresh-page', 'Refresh', 'secondary'))
    + '<div class="loading">Loading website files...</div>');
  try {
    const data = await request('/admin/website');
    const files = data.files || [];
    let html = pageHead('Website', 'Manage the files served at / from on-device storage.',
      actionButton('website-import', 'Import full site', 'primary')
      + '<a class="secondary button-link" href="/" target="_blank" rel="noopener">Open site</a>'
      + actionButton('refresh-page', 'Refresh', 'secondary'));
    html += card('Published site', '<div class="status-list">'
      + row('Storage', 'On-device website folder')
      + row('Files', String(files.length))
      + row('Public URL', '<a href="/" target="_blank" rel="noopener">/</a>')
      + '</div>', 'The Android app and this console share this storage.');
    html += card('Files', table(['File', 'Size', 'Modified', 'Actions'], files.map(function (file) {
      return [
        '<code>' + esc(file.name) + '</code>',
        fmtBytes(file.size),
        fmtDate(file.modified),
        actionButton('website-edit', 'Edit', 'secondary', { name: file.name })
        + ' ' + actionButton('website-delete', 'Delete', 'danger', { name: file.name })
      ];
    })), 'Text files up to 4 MB can be edited here.');
    html += card('Editor', '<div id="website-editor"><form data-form="website-save" class="form-grid">'
      + '<label class="full" for="website-name">File name<input id="website-name" name="name" placeholder="index.html" required></label>'
      + '<label class="full" for="website-content">Content<textarea id="website-content" name="content" rows="16" spellcheck="false" placeholder="Select a file above, or type a new file name to create it."></textarea></label>'
      + '<div class="form-actions full"><button class="primary" type="submit">Save file</button>'
      + actionButton('refresh-page', 'Cancel', 'secondary') + '</div></form></div>',
      'Saved changes are served immediately at /<file>.', '');
    html = html.replace('<h2>Editor</h2>', '<h2 id="website-editor-title">Editor</h2>');
    setMain(html);
  } catch (error) {
    setMain(pageHead('Website', 'Manage the files served at / from on-device storage.') + errorCard(error));
  }
}

async function handleActionClicks(event) {
  const element = event.target.closest('[data-action]');
  if (!element) return;
  const action = element.dataset.action;
  try {
    if (action === 'website-import') {
      if (!window.confirm('Replace the website files with the bundled redesigned site?')) return;
      setMain(pageHead('Website', 'Importing the full site...') + '<div class="loading">Importing website files...</div>');
      const result = await request('/admin/website/import', { method: 'POST' });
      toast('Imported ' + (result.imported || 0) + ' website files.');
      renderPage(state.current);
      return;
    }
    if (action === 'website-edit') {
      const name = element.dataset.name;
      const data = await request('/admin/website/file?name=' + encodeURIComponent(name));
      const nameInput = byId('website-name');
      const contentInput = byId('website-content');
      if (!nameInput || !contentInput) throw new Error('Website editor is not available.');
      nameInput.value = data.name || name;
      contentInput.value = data.content || '';
      nameInput.readOnly = true;
      const title = byId('website-editor-title');
      if (title) title.textContent = 'Editing ' + (data.name || name);
      toast('Loaded ' + (data.name || name) + '.');
      return;
    }
    if (action === 'website-delete') {
      const name = element.dataset.name;
      if (!window.confirm('Delete ' + name + '?')) return;
      await request('/admin/website/file?name=' + encodeURIComponent(name), { method: 'DELETE' });
      toast('Website file deleted.');
      renderPage(state.current);
      return;
    }
    if (action === 'refresh-page') { renderPage(state.current); return; }
    if (action === 'navigate') { navigate(element.dataset.path, true); return; }
    if (action === 'logout') {
      await request('/admin/auth/logout', { method: 'POST' });
      state.session = null;
      showLogin('Signed out.');
      return;
    }
    if (action === 'server-control') {
      const name = element.dataset.actionName;
      if (!window.confirm(name === 'stop' ? 'Stop the PhoneServer HTTP server?' : (name === 'restart' ? 'Restart the server?' : 'Start the server?'))) return;
      await request('/system/' + name, { method: 'POST' });
      toast('Server ' + name + ' requested.');
      renderPage(state.current);
      return;
    }
    if (action === 'folder-create') {
      const input = byId('folder-name');
      const name = input ? input.value.trim() : '';
      if (!name) throw new Error('Folder path is required.');
      await request('/projects/' + encodeURIComponent(state.selectedProject) + '/folders', {
        method: 'POST',
        body: { path: name }
      });
      toast('Folder created.');
      await loadProjectFiles();
      return;
    }
    if (action === 'unblock-ip') {
      await request('/admin/security/' + encodeURIComponent(element.dataset.ip) + '/unblock', { method: 'POST' });
      toast('IP unblocked.');
      renderPage(state.current);
      return;
    }
    if (action === 'delete-user') {
      if (!window.confirm('Delete this user?')) return;
      await request('/admin/users/' + encodeURIComponent(element.dataset.id), { method: 'DELETE' });
      toast('User deleted.');
      renderPage(state.current);
      return;
    }
    if (action === 'revoke-user-sessions') {
      await request('/admin/users/' + encodeURIComponent(element.dataset.id) + '/sessions', { method: 'DELETE' });
      toast('User sessions revoked.');
      renderPage(state.current);
      return;
    }
    if (action === 'revoke-session') {
      await request('/admin/sessions/' + encodeURIComponent(element.dataset.id) + '/revoke', { method: 'POST' });
      toast('Session revoked.');
      renderPage(state.current);
      return;
    }
    if (action === 'delete-share') {
      if (!window.confirm('Delete this share link?')) return;
      await request('/admin/sharing/' + encodeURIComponent(element.dataset.id), { method: 'DELETE' });
      toast('Share link deleted.');
      renderPage(state.current);
      return;
    }
    if (action === 'rotate-share') {
      const result = await request('/admin/sharing/' + encodeURIComponent(element.dataset.id) + '/rotate', { method: 'POST' });
      toast('New URL: ' + result.url);
      renderPage(state.current);
      return;
    }
    if (action === 'delete-token') {
      if (!window.confirm('Revoke this API token?')) return;
      await request('/tokens/' + encodeURIComponent(element.dataset.id), { method: 'DELETE' });
      toast('Token revoked.');
      renderPage(state.current);
      return;
    }
    if (action === 'toggle-token') {
      await request('/tokens/' + encodeURIComponent(element.dataset.id), {
        method: 'PATCH',
        body: { suspended: element.dataset.suspended === 'true' }
      });
      toast('Token updated.');
      renderPage(state.current);
      return;
    }
    if (action === 'delete-webhook') {
      if (!window.confirm('Delete this webhook?')) return;
      await request('/system/webhooks/' + encodeURIComponent(element.dataset.id), { method: 'DELETE' });
      toast('Webhook deleted.');
      renderPage(state.current);
      return;
    }
    if (action === 'test-webhook') {
      const result = await request('/system/webhooks/' + encodeURIComponent(element.dataset.id) + '/test', { method: 'POST' });
      toast(result.success ? 'Test delivered.' : ('Test failed: ' + (result.error || 'unknown error')), !result.success);
      renderPage(state.current);
      return;
    }
    if (action === 'delete-project-file') {
      if (!window.confirm('Delete this file?')) return;
      await request('/projects/' + encodeURIComponent(element.dataset.project) + '/files/' + encodeURIComponent(element.dataset.id), { method: 'DELETE' });
      toast('File deleted.');
      await loadProjectFiles();
      return;
    }
    if (action === 'delete-project-folder') {
      if (!window.confirm('Delete this folder?')) return;
      await request('/projects/' + encodeURIComponent(element.dataset.project) + '/folders?path=' + encodeURIComponent(element.dataset.path), { method: 'DELETE' });
      toast('Folder deleted.');
      await loadProjectFiles();
    }
  } catch (error) {
    toast(error.message, true);
  }
}

async function handleFormSubmits(event) {
  const form = event.target.closest('[data-form]');
  if (!form) return;
  event.preventDefault();
  const formName = form.dataset.form;
  const data = new FormData(form);
  const button = form.querySelector('button[type="submit"]');
  if (button) button.disabled = true;
  try {
    if (formName === 'user-create') {
      await request('/admin/users', { method: 'POST', body: objectFromForm(data) });
      toast('User created.');
    } else if (formName === 'settings-save') {
      const body = objectFromForm(data);
      const remote = {};
      const security = {};
      for (const key of Object.keys(body)) {
        if (key === 'sessionTtlMinutes' || key === 'maxFailedLoginAttempts') remote[key] = body[key];
        if (key === 'autoBlockEnabled' || key === 'accessLogEnabled') security[key] = body[key];
      }
      body.remoteSettings = remote;
      body.securitySettings = security;
      await request('/admin/settings', { method: 'PATCH', body: body });
      toast('Settings saved.');
    } else if (formName === 'share-create') {
      const result = await request('/admin/sharing', { method: 'POST', body: objectFromForm(data) });
      toast('Share created: ' + result.url);
    } else if (formName === 'token-create') {
      const result = await request('/tokens', { method: 'POST', body: objectFromForm(data) });
      toast('Token created: ' + result.token);
    } else if (formName === 'webhook-create') {
      const body = objectFromForm(data);
      body.events = String(body.events || '').split(',').map(function (value) { return value.trim(); }).filter(Boolean);
      await request('/system/webhooks', { method: 'POST', body: body });
      toast('Webhook created.');
    } else if (formName === 'folder-create') {
      const name = byId('folder-name').value.trim();
      if (!name) throw new Error('Folder path is required.');
      await request('/projects/' + encodeURIComponent(state.selectedProject) + '/folders', { method: 'POST', body: { path: name } });
      toast('Folder created.');
    } else if (formName === 'website-save') {
      const name = byId('website-name').value.trim();
      if (!name) throw new Error('Choose a file name first.');
      await request('/admin/website', { method: 'POST', body: {
        name: name,
        content: byId('website-content').value
      } });
      toast('Website file saved.');
    } else if (formName === 'file-upload') {
      const file = data.get('file');
      if (!file || !file.name) throw new Error('Choose a file first.');
      let url = '/projects/' + encodeURIComponent(state.selectedProject) + '/files';
      const query = [];
      if (data.get('folder')) query.push('folder=' + encodeURIComponent(data.get('folder')));
      if (data.get('description')) query.push('description=' + encodeURIComponent(data.get('description')));
      if (query.length) url += '?' + query.join('&');
      const upload = new FormData();
      upload.append('file', file);
      await request(url, { method: 'POST', body: upload, raw: true });
      toast('File uploaded.');
      await loadProjectFiles();
    }
    renderPage(state.current);
  } catch (error) {
    toast(error.message, true);
  } finally {
    if (button) button.disabled = false;
  }
}

async function handleChangeEvents(event) {
  if (event.target.id === 'project-select') {
    state.selectedProject = event.target.value;
    await loadProjectFiles();
  }
}

function objectFromForm(formData) {
  const result = {};
  for (const pair of formData.entries()) {
    if (pair[0] === 'file') continue;
    result[pair[0]] = pair[1];
  }
  document.querySelectorAll('input[type="checkbox"]').forEach(function (input) {
    if (!input.name) return;
    if (input.closest('form') && input.closest('form').dataset.form === 'settings-save') {
      result[input.name] = input.checked;
    }
  });
  return result;
}

function toast(message, isError) {
  const element = byId('toast');
  element.textContent = message;
  element.classList.toggle('error', Boolean(isError));
  element.hidden = false;
  window.setTimeout(function () { element.hidden = true; }, 5000);
}
