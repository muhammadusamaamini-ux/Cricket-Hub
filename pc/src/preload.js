// Gives the Cricket Hub page a few small helpers from Windows.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('cricketPC', {
  version: () => ipcRenderer.invoke('app:version'),
  checkUpdates: () => ipcRenderer.invoke('upd:check'),
  open: (url) => ipcRenderer.invoke('link:open', url),
  get: (url) => ipcRenderer.invoke('http:get', url),
  setAlerts: (json) => ipcRenderer.invoke('alerts:set', json),
});
