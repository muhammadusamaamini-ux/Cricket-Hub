// Cricket Hub for Windows — main process: the window, opening official links, match reminders and app updates.
const { app, BrowserWindow, ipcMain, dialog, Notification, Menu, Tray, shell, nativeImage, net } = require('electron');
const path = require('path');
const fs = require('fs');

app.setAppUserModelId('com.usama.crickethub.pc');
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) app.quit();

let win = null;
let tray = null;
let quitting = false;
const dataFile = (name) => path.join(app.getPath('userData'), name);
const readJson = (name, fallback) => { try { return JSON.parse(fs.readFileSync(dataFile(name), 'utf8')); } catch (e) { return fallback; } };
const writeJson = (name, value) => { try { fs.writeFileSync(dataFile(name), JSON.stringify(value)); } catch (e) { /* ignore */ } };
const buildOf = (v) => String(v || '').split('.').pop();
const iconPath = () => path.join(app.isPackaged ? process.resourcesPath : path.join(__dirname, '..', 'resources'), 'icon.png');

function showWin() {
  if (!win) createWindow();
  if (win.isMinimized()) win.restore();
  win.show(); win.focus();
}

function createWindow() {
  const saved = readJson('window.json', {});
  win = new BrowserWindow({
    width: saved.width || 520,
    height: saved.height || 860,
    x: saved.x, y: saved.y,
    minWidth: 360,
    minHeight: 560,
    title: 'Cricket Hub',
    autoHideMenuBar: true,
    backgroundColor: '#0b1512',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
      partition: 'persist:crickethub',
      devTools: !app.isPackaged,
    },
  });
  Menu.setApplicationMenu(null);
  win.loadFile(path.join(__dirname, 'web', 'index.html'));
  // Links open in your normal browser, never inside the app.
  win.webContents.setWindowOpenHandler(({ url }) => { openLink(url); return { action: 'deny' }; });
  win.webContents.on('will-navigate', (e, url) => { e.preventDefault(); openLink(url); });
  // Closing the window keeps Cricket Hub in the tray, so match reminders still come.
  win.on('close', (e) => {
    if (!win.isMaximized() && !win.isMinimized()) writeJson('window.json', win.getBounds());
    if (!quitting) {
      e.preventDefault();
      win.hide();
      const seen = readJson('tray.json', {});
      if (!seen.told && Notification.isSupported()) {
        writeJson('tray.json', { told: true });
        new Notification({ title: 'Cricket Hub is still running', body: 'It stays next to the clock so your match reminders still come. Right-click it to quit.' }).show();
      }
    }
  });
  win.on('closed', () => { win = null; });
}

function makeTray() {
  try {
    tray = new Tray(nativeImage.createFromPath(iconPath()).resize({ width: 16, height: 16 }));
    tray.setToolTip('Cricket Hub');
    tray.setContextMenu(Menu.buildFromTemplate([
      { label: 'Open Cricket Hub', click: showWin },
      { type: 'separator' },
      { label: 'Quit', click: () => { quitting = true; app.quit(); } },
    ]));
    tray.on('click', showWin);
  } catch (e) { tray = null; }
}

app.on('second-instance', showWin);
app.whenReady().then(() => {
  if (!gotLock) return;
  createWindow();
  makeTray();
  scheduleAlerts(readJson('alerts.json', []));
  setupUpdates();
});
app.on('before-quit', () => { quitting = true; });
app.on('window-all-closed', () => { if (!tray) app.quit(); });

ipcMain.handle('app:version', () => app.getVersion());

// ---------- official links ----------
function openLink(url) {
  if (typeof url === 'string' && /^https:\/\//.test(url)) shell.openExternal(url);
}
ipcMain.handle('link:open', (e, url) => openLink(url));

// ---------- cricket data (your CricketData.org key) and the daily lists from your GitHub ----------
ipcMain.handle('http:get', async (e, url) => {
  const u = String(url || '');
  if (!/^https:\/\/(api\.cricapi\.com\/|raw\.githubusercontent\.com\/muhammadusamaamini-ux\/)/.test(u)) return { status: 0, text: '' };
  try {
    const r = await net.fetch(u, { headers: { 'User-Agent': 'CricketHub-PC' } });
    return { status: r.status, text: await r.text() };
  } catch (err) { return { status: 0, text: '' }; }
});

// ---------- match reminders ----------
let timers = [];
function scheduleAlerts(list) {
  timers.forEach(clearTimeout); timers = [];
  const now = Date.now();
  (Array.isArray(list) ? list : []).forEach((a) => {
    const wait = Number(a.at) - now;
    if (!(wait > 0) || wait > 24.8 * 864e5) return; // setTimeout limit; re-set when the app reopens
    timers.push(setTimeout(() => {
      if (!Notification.isSupported()) return;
      const n = new Notification({ title: String(a.title || 'Match starting soon'), body: String(a.text || '') });
      n.on('click', () => { showWin(); if (win) win.webContents.executeJavaScript(`window.openMatch&&openMatch(${JSON.stringify(String(a.id))})`).catch(() => {}); });
      n.show();
    }, wait));
  });
}
ipcMain.handle('alerts:set', (e, json) => {
  let list = [];
  try { list = JSON.parse(String(json)); } catch (err) { list = []; }
  writeJson('alerts.json', list);
  scheduleAlerts(list);
});

// ---------- updates (from the newest GitHub release) ----------
let updater = null;
let manual = false;
let downloading = false;
let lastInfo = null;

function notesText(info) {
  let n = info && info.releaseNotes;
  if (Array.isArray(n)) n = n.map((x) => x.note || '').join('\n');
  return String(n || '').replace(/<[^>]+>/g, '\n').split(/\r?\n/).map((s) => s.trim())
    .filter((l) => l && !/^(Co-Authored-By|Claude-Session)/i.test(l))
    .map((l) => (l.startsWith('- ') ? '• ' + l.slice(2) : l)).join('\n');
}

function box(opts) { return win && win.isVisible() ? dialog.showMessageBox(win, opts) : dialog.showMessageBox(opts); }

function offer(info) {
  if (!info) return;
  const notes = notesText(info);
  box({
    type: 'info', buttons: ['Download and install', 'Later'], defaultId: 0, cancelId: 1,
    title: 'Update available',
    message: `Build ${buildOf(info.version)} is ready (you have build ${buildOf(app.getVersion())}).`,
    detail: (notes ? "What's new:\n" + notes + '\n\n' : '') + 'Your followed matches are kept.',
  }).then((r) => {
    if (r.response !== 0) return;
    downloading = true;
    if (win) win.setProgressBar(2);
    updater.downloadUpdate().catch(() => {});
  });
}

function notifyOnce(info) {
  const seen = readJson('updates.json', {});
  if (seen.notified === info.version) return;
  writeJson('updates.json', { notified: info.version });
  if (!Notification.isSupported()) return;
  const notes = notesText(info);
  const n = new Notification({
    title: 'Cricket Hub update available',
    body: notes ? "What's new: " + notes.replace(/\n/g, ' ') : `Build ${buildOf(info.version)} is ready. Click to install it.`,
  });
  n.on('click', () => { showWin(); offer(lastInfo); });
  n.show();
}

function setupUpdates() {
  if (!app.isPackaged) return;
  try { updater = require('electron-updater').autoUpdater; } catch (e) { return; }
  updater.autoDownload = false;
  updater.autoInstallOnAppQuit = true;
  updater.on('update-available', (info) => {
    lastInfo = info;
    if (manual) { manual = false; offer(info); } else notifyOnce(info);
  });
  updater.on('update-not-available', () => {
    if (!manual) return;
    manual = false;
    box({ type: 'info', title: "You're up to date", message: `You have the newest version (build ${buildOf(app.getVersion())}).` });
  });
  updater.on('download-progress', (p) => { if (win) win.setProgressBar(Math.max(0.01, p.percent / 100)); });
  updater.on('update-downloaded', () => {
    downloading = false;
    if (win) win.setProgressBar(-1);
    box({
      type: 'info', buttons: ['Restart now', 'Later'], defaultId: 0, cancelId: 1,
      title: 'Update ready', message: 'The update is downloaded. Restart Cricket Hub to finish installing it.',
    }).then((r) => { if (r.response === 0) { quitting = true; updater.quitAndInstall(false, true); } });
  });
  updater.on('error', () => {
    if (win) win.setProgressBar(-1);
    if (manual || downloading) {
      box({ type: 'warning', title: 'Update failed', message: "Couldn't reach GitHub or finish the download. Check your internet connection and try again." });
    }
    manual = false; downloading = false;
  });
  const quiet = () => { if (!manual && !downloading) updater.checkForUpdates().catch(() => {}); };
  setTimeout(quiet, 5000);
  setInterval(quiet, 6 * 60 * 60 * 1000);
}

ipcMain.handle('upd:check', async () => {
  if (!updater) {
    box({ type: 'info', title: 'Check for updates', message: 'Updates work in the installed app.' });
    return false;
  }
  if (downloading) return true;
  manual = true;
  try { await updater.checkForUpdates(); } catch (e) { /* the error event shows the message */ }
  return true;
});
