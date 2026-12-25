"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const path_1 = __importDefault(require("path"));
const electron_1 = require("electron");
const electron_updater_1 = require("electron-updater");
const catbox_1 = require("./catbox");
const oauth_1 = require("./oauth");
const security_1 = require("./security");
let mainWindow = null;
let tray = null;
let isQuitting = false;
let shutdownAcked = false;
const gotLock = electron_1.app.requestSingleInstanceLock();
if (!gotLock) {
    electron_1.app.quit();
}
else {
    electron_1.app.on("second-instance", () => {
        showMainWindow();
    });
}
function resolveIconPath() {
    return path_1.default.join(__dirname, "..", "build", "icon.png");
}
function showMainWindow() {
    if (!mainWindow) {
        createWindow();
        return;
    }
    if (mainWindow.isMinimized())
        mainWindow.restore();
    mainWindow.show();
    mainWindow.focus();
}
function createTray() {
    if (tray)
        return;
    const icon = electron_1.nativeImage.createFromPath(resolveIconPath());
    tray = new electron_1.Tray(icon.isEmpty() ? electron_1.nativeImage.createEmpty() : icon.resize({ width: 16, height: 16 }));
    tray.setToolTip("WYZE Desktop");
    const menu = electron_1.Menu.buildFromTemplate([
        {
            label: "Open WYZE",
            click: () => showMainWindow()
        },
        {
            label: "Search @username (Ctrl+K)",
            click: () => {
                showMainWindow();
                mainWindow?.webContents.send("wyze:focus-search");
            }
        },
        { type: "separator" },
        {
            label: "Quit WYZE",
            click: () => {
                isQuitting = true;
                electron_1.app.quit();
            }
        }
    ]);
    tray.setContextMenu(menu);
    tray.on("click", () => showMainWindow());
    tray.on("double-click", () => showMainWindow());
}
function createWindow() {
    const icon = electron_1.nativeImage.createFromPath(resolveIconPath());
    mainWindow = new electron_1.BrowserWindow({
        width: 1180,
        height: 760,
        minWidth: 880,
        minHeight: 580,
        backgroundColor: "#09090B",
        title: "WYZE",
        icon: icon.isEmpty() ? undefined : icon,
        autoHideMenuBar: true,
        show: false,
        webPreferences: {
            preload: path_1.default.join(__dirname, "preload.js"),
            contextIsolation: true,
            nodeIntegration: false,
            sandbox: true,
            spellcheck: true
        }
    });
    mainWindow.once("ready-to-show", () => {
        mainWindow?.show();
    });
    // Allow only https:// external links in the OS browser
    mainWindow.webContents.setWindowOpenHandler(({ url }) => {
        try {
            const parsed = new URL(url);
            if (parsed.protocol === "https:") {
                electron_1.shell.openExternal(url);
            }
        }
        catch {
            // Ignore malformed URLs
        }
        return { action: "deny" };
    });
    mainWindow.on("close", (event) => {
        const settings = (0, security_1.loadPublicSettings)();
        if (!isQuitting && settings.minimizeToTray) {
            event.preventDefault();
            mainWindow?.hide();
        }
    });
    mainWindow.on("closed", () => {
        mainWindow = null;
    });
    const devServerUrl = process.env.VITE_DEV_SERVER_URL;
    if (devServerUrl) {
        mainWindow.loadURL(devServerUrl);
    }
    else {
        mainWindow.loadFile(path_1.default.join(__dirname, "..", "dist", "index.html"));
    }
}
function registerIpc() {
    electron_1.ipcMain.handle("settings:get", () => (0, security_1.loadPublicSettings)());
    electron_1.ipcMain.handle("settings:update", (_, patch) => {
        const next = (0, security_1.updateSettings)(patch ?? {});
        if (typeof patch?.startWithWindows === "boolean" && electron_1.app.isPackaged) {
            electron_1.app.setLoginItemSettings({
                openAtLogin: next.startWithWindows,
                path: process.execPath
            });
        }
        return next;
    });
    electron_1.ipcMain.handle("lock:set-pin", (_, pin) => (0, security_1.setAppLockPin)(String(pin ?? "")));
    electron_1.ipcMain.handle("lock:verify-pin", (_, pin) => (0, security_1.verifyAppLockPin)(String(pin ?? "")));
    electron_1.ipcMain.handle("lock:remove-pin", (_, pin) => (0, security_1.clearAppLockPin)(String(pin ?? "")));
    electron_1.ipcMain.handle("media:upload-catbox", async (_, bytes, filename, mime) => {
        return (0, catbox_1.uploadImageToCatbox)(bytes, filename, mime);
    });
    electron_1.ipcMain.handle("notify:show", (_, payload) => {
        const settings = (0, security_1.loadPublicSettings)();
        if (!settings.notificationsEnabled)
            return;
        if (!electron_1.Notification.isSupported())
            return;
        const safeTitle = String(payload?.title ?? "WYZE").slice(0, 80);
        const safeBody = String(payload?.body ?? "New message").slice(0, 200);
        const convId = String(payload?.conversationId ?? "");
        const notif = new electron_1.Notification({
            title: safeTitle,
            body: safeBody,
            silent: false
        });
        notif.on("click", () => {
            showMainWindow();
            if (convId) {
                mainWindow?.webContents.send("wyze:open-conversation", convId);
            }
        });
        notif.show();
    });
    electron_1.ipcMain.handle("auth:google-loopback", async (_, clientId) => {
        return (0, oauth_1.startGoogleLoopbackOAuth)(String(clientId ?? ""));
    });
    electron_1.ipcMain.handle("auth:firebase-browser", async () => {
        return (0, oauth_1.startFirebaseBrowserSignIn)(path_1.default.join(__dirname, "..", "dist"));
    });
    electron_1.ipcMain.handle("app:check-updates", async () => {
        if (!electron_1.app.isPackaged)
            return { status: "dev-mode" };
        try {
            const result = await electron_updater_1.autoUpdater.checkForUpdates();
            return { status: result ? "checked" : "up-to-date" };
        }
        catch {
            return { status: "unavailable" };
        }
    });
    electron_1.ipcMain.on("wyze:shutdown-ready", () => {
        if (!shutdownAcked) {
            shutdownAcked = true;
            electron_1.app.quit();
        }
    });
    electron_1.ipcMain.on("window:minimize", () => mainWindow?.minimize());
    electron_1.ipcMain.on("window:toggle-maximize", () => {
        if (!mainWindow)
            return;
        if (mainWindow.isMaximized())
            mainWindow.unmaximize();
        else
            mainWindow.maximize();
    });
    electron_1.ipcMain.on("window:close-or-hide", () => mainWindow?.close());
}
electron_1.app.on("before-quit", (event) => {
    isQuitting = true;
    if (!shutdownAcked && mainWindow && !mainWindow.isDestroyed()) {
        event.preventDefault();
        mainWindow.webContents.send("wyze:before-shutdown");
        setTimeout(() => {
            if (!shutdownAcked) {
                shutdownAcked = true;
                electron_1.app.quit();
            }
        }, 1500);
    }
});
electron_1.app.whenReady().then(() => {
    electron_1.app.setAppUserModelId("com.aistudio.wyze.desktop");
    // Allow microphone access for audio-only voice calls; strictly deny video/camera.
    electron_1.session.defaultSession.setPermissionRequestHandler((_webContents, permission, callback, details) => {
        if (permission === "media") {
            const mediaTypes = details?.mediaTypes ?? [];
            const wantsVideo = mediaTypes.includes("video");
            callback(!wantsVideo);
            return;
        }
        callback(permission === "notifications");
    });
    registerIpc();
    createWindow();
    createTray();
    if (electron_1.app.isPackaged) {
        electron_updater_1.autoUpdater.autoDownload = true;
        electron_updater_1.autoUpdater.checkForUpdatesAndNotify().catch(() => {
            // Safe no-op when offline or repo not yet published
        });
    }
    electron_1.app.on("activate", () => {
        if (electron_1.BrowserWindow.getAllWindows().length === 0)
            createWindow();
        else
            showMainWindow();
    });
});
electron_1.app.on("window-all-closed", () => {
    if (process.platform !== "darwin" && isQuitting) {
        electron_1.app.quit();
    }
});
