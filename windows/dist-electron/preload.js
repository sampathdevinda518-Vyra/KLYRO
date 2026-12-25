"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
const electron_1 = require("electron");
const bridge = {
    isDesktop: true,
    platform: process.platform,
    getSettings: () => electron_1.ipcRenderer.invoke("settings:get"),
    updateSettings: (patch) => electron_1.ipcRenderer.invoke("settings:update", patch),
    setPin: (pin) => electron_1.ipcRenderer.invoke("lock:set-pin", pin),
    verifyPin: (pin) => electron_1.ipcRenderer.invoke("lock:verify-pin", pin),
    removePin: (currentPin) => electron_1.ipcRenderer.invoke("lock:remove-pin", currentPin),
    uploadToCatbox: (bytes, filename, mime) => electron_1.ipcRenderer.invoke("media:upload-catbox", bytes, filename, mime),
    showNotification: (payload) => electron_1.ipcRenderer.invoke("notify:show", payload),
    googleLoopbackSignIn: (clientId) => electron_1.ipcRenderer.invoke("auth:google-loopback", clientId),
    firebaseBrowserSignIn: () => electron_1.ipcRenderer.invoke("auth:firebase-browser"),
    checkForUpdates: () => electron_1.ipcRenderer.invoke("app:check-updates"),
    onOpenConversation: (cb) => {
        const handler = (_, convId) => cb(convId);
        electron_1.ipcRenderer.on("wyze:open-conversation", handler);
        return () => electron_1.ipcRenderer.removeListener("wyze:open-conversation", handler);
    },
    onBeforeShutdown: (cb) => {
        const handler = () => cb();
        electron_1.ipcRenderer.on("wyze:before-shutdown", handler);
        return () => electron_1.ipcRenderer.removeListener("wyze:before-shutdown", handler);
    },
    onFocusSearch: (cb) => {
        const handler = () => cb();
        electron_1.ipcRenderer.on("wyze:focus-search", handler);
        return () => electron_1.ipcRenderer.removeListener("wyze:focus-search", handler);
    },
    notifyShutdownReady: () => electron_1.ipcRenderer.send("wyze:shutdown-ready"),
    minimizeWindow: () => electron_1.ipcRenderer.send("window:minimize"),
    toggleMaximizeWindow: () => electron_1.ipcRenderer.send("window:toggle-maximize"),
    hideOrCloseWindow: () => electron_1.ipcRenderer.send("window:close-or-hide")
};
electron_1.contextBridge.exposeInMainWorld("wyzeDesktop", bridge);
