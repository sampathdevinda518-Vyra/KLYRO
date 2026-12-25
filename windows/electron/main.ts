import fs from "fs";
import path from "path";
import {
  app,
  BrowserWindow,
  ipcMain,
  Menu,
  nativeImage,
  Notification,
  session,
  shell,
  Tray
} from "electron";
import { autoUpdater } from "electron-updater";
import { uploadImageToCatbox } from "./catbox";
import { startFirebaseBrowserSignIn, startGoogleLoopbackOAuth } from "./oauth";
import {
  clearAppLockPin,
  loadPublicSettings,
  setAppLockPin,
  updateSettings,
  verifyAppLockPin
} from "./security";

let mainWindow: BrowserWindow | null = null;
let tray: Tray | null = null;
let isQuitting = false;
let shutdownAcked = false;
const activeNotifications = new Map<string, Notification>();

interface UpdateStatusPayload {
  status:
    | "idle"
    | "checking"
    | "available"
    | "up-to-date"
    | "downloading"
    | "downloaded"
    | "dev-mode"
    | "browser"
    | "error";
  currentVersion: string;
  latestVersion?: string;
  percent?: number;
  message?: string;
}

let latestUpdateState: UpdateStatusPayload = {
  status: "idle",
  currentVersion: app.getVersion()
};

function emitUpdateStatus(next: UpdateStatusPayload): void {
  latestUpdateState = next;
  mainWindow?.webContents.send("klyro:update-status", next);
}

function readConfiguredGithubRepo(): { owner: string; repo: string } | null {
  try {
    const configPath = path.join(__dirname, "..", "update-config.json");
    if (!fs.existsSync(configPath)) return null;
    const parsed = JSON.parse(fs.readFileSync(configPath, "utf8")) as { githubRepo?: string };
    const value = String(parsed.githubRepo ?? "").trim();
    if (!value || value.startsWith("your-github-org/")) return null;
    const match = /^([A-Za-z0-9_.-]+)\/([A-Za-z0-9_.-]+)$/.exec(value);
    if (!match) return null;
    return { owner: match[1], repo: match[2] };
  } catch {
    return null;
  }
}

function configureAutoUpdater(): void {
  const configured = readConfiguredGithubRepo();
  if (configured) {
    autoUpdater.setFeedURL({
      provider: "github",
      owner: configured.owner,
      repo: configured.repo
    });
  }
  autoUpdater.autoDownload = true;
  autoUpdater.autoInstallOnAppQuit = true;

  autoUpdater.on("checking-for-update", () => {
    emitUpdateStatus({
      status: "checking",
      currentVersion: app.getVersion(),
      message: "Checking for updates…"
    });
  });

  autoUpdater.on("update-available", (info) => {
    emitUpdateStatus({
      status: "available",
      currentVersion: app.getVersion(),
      latestVersion: info.version,
      percent: 0,
      message: `Downloading KLYRO v${info.version}…`
    });
  });

  autoUpdater.on("update-not-available", () => {
    emitUpdateStatus({
      status: "up-to-date",
      currentVersion: app.getVersion(),
      message: `You are on the latest version (v${app.getVersion()}).`
    });
  });

  autoUpdater.on("download-progress", (progress) => {
    const pct = Math.max(0, Math.min(100, Math.round(progress.percent || 0)));
    emitUpdateStatus({
      status: "downloading",
      currentVersion: app.getVersion(),
      latestVersion: latestUpdateState.latestVersion,
      percent: pct,
      message: `Downloading update… ${pct}%`
    });
  });

  autoUpdater.on("update-downloaded", (info) => {
    emitUpdateStatus({
      status: "downloaded",
      currentVersion: app.getVersion(),
      latestVersion: info.version,
      percent: 100,
      message: `v${info.version} ready! Click Restart & Install to update.`
    });
  });

  autoUpdater.on("error", (err) => {
    emitUpdateStatus({
      status: "error",
      currentVersion: app.getVersion(),
      message: err?.message || "Could not check for updates right now."
    });
  });
}

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on("second-instance", () => {
    showMainWindow();
  });
}

function resolveIconPath(): string {
  return path.join(__dirname, "..", "build", "icon.png");
}

function showMainWindow(): void {
  if (!mainWindow) {
    createWindow();
    return;
  }
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.show();
  mainWindow.focus();
}

function createTray(): void {
  if (tray) return;
  const icon = nativeImage.createFromPath(resolveIconPath());
  tray = new Tray(icon.isEmpty() ? nativeImage.createEmpty() : icon.resize({ width: 16, height: 16 }));
  tray.setToolTip("KLYRO Desktop");

  const menu = Menu.buildFromTemplate([
    {
      label: "Open KLYRO",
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
      label: "Quit KLYRO",
      click: () => {
        isQuitting = true;
        app.quit();
      }
    }
  ]);

  tray.setContextMenu(menu);
  tray.on("click", () => showMainWindow());
  tray.on("double-click", () => showMainWindow());
}

function createWindow(): void {
  const icon = nativeImage.createFromPath(resolveIconPath());
  mainWindow = new BrowserWindow({
    width: 1180,
    height: 760,
    minWidth: 880,
    minHeight: 580,
    backgroundColor: "#09090B",
    title: "KLYRO",
    icon: icon.isEmpty() ? undefined : icon,
    autoHideMenuBar: true,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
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
        shell.openExternal(url);
      }
    } catch {
      // Ignore malformed URLs
    }
    return { action: "deny" };
  });

  mainWindow.on("close", (event) => {
    const settings = loadPublicSettings();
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
  } else {
    mainWindow.loadFile(path.join(__dirname, "..", "dist", "index.html"));
  }
}

function registerIpc(): void {
  ipcMain.handle("settings:get", () => loadPublicSettings());

  ipcMain.handle("settings:update", (_, patch) => {
    const next = updateSettings(patch ?? {});
    if (typeof patch?.startWithWindows === "boolean" && app.isPackaged) {
      app.setLoginItemSettings({
        openAtLogin: next.startWithWindows,
        path: process.execPath
      });
    }
    return next;
  });

  ipcMain.handle("lock:set-pin", (_, pin: string) => setAppLockPin(String(pin ?? "")));
  ipcMain.handle("lock:verify-pin", (_, pin: string) => verifyAppLockPin(String(pin ?? "")));
  ipcMain.handle("lock:remove-pin", (_, pin: string) => clearAppLockPin(String(pin ?? "")));

  ipcMain.handle(
    "media:upload-catbox",
    async (_, bytes: Uint8Array, filename: string, mime: string) => {
      return uploadImageToCatbox(bytes, filename, mime);
    }
  );

  ipcMain.handle(
    "notify:show",
    (_, payload: { conversationId: string; title: string; body: string }) => {
      const settings = loadPublicSettings();
      if (!settings.notificationsEnabled) return;
      if (!Notification.isSupported()) return;
      const safeTitle = String(payload?.title ?? "KLYRO").slice(0, 80);
      const safeBody = String(payload?.body ?? "New message").slice(0, 200);
      const convId = String(payload?.conversationId ?? "");

      if (convId && activeNotifications.has(convId)) {
        try {
          activeNotifications.get(convId)?.close();
        } catch {
          // ignore
        }
        activeNotifications.delete(convId);
      }

      const notif = new Notification({
        title: safeTitle,
        body: safeBody,
        silent: false
      });
      if (convId) {
        activeNotifications.set(convId, notif);
        notif.on("close", () => {
          if (activeNotifications.get(convId) === notif) {
            activeNotifications.delete(convId);
          }
        });
      }
      notif.on("click", () => {
        showMainWindow();
        if (convId) {
          activeNotifications.delete(convId);
          mainWindow?.webContents.send("wyze:open-conversation", convId);
        }
      });
      notif.show();
    }
  );

  ipcMain.handle("notify:dismiss", (_, conversationId: string) => {
    const convId = String(conversationId ?? "");
    if (!convId) return;
    const notif = activeNotifications.get(convId);
    if (notif) {
      try {
        notif.close();
      } catch {
        // ignore
      }
      activeNotifications.delete(convId);
    }
  });

  ipcMain.handle("auth:google-loopback", async (_, clientId: string) => {
    return startGoogleLoopbackOAuth(String(clientId ?? ""));
  });

  ipcMain.handle("auth:firebase-browser", async () => {
    return startFirebaseBrowserSignIn(path.join(__dirname, "..", "dist"));
  });

  ipcMain.handle("app:get-version", () => app.getVersion());

  ipcMain.handle("app:check-updates", async (): Promise<UpdateStatusPayload> => {
    if (!app.isPackaged) {
      const devState: UpdateStatusPayload = {
        status: "dev-mode",
        currentVersion: app.getVersion(),
        message: "Automatic updates run in the installed KLYRO Windows app (.exe)."
      };
      emitUpdateStatus(devState);
      return devState;
    }
    try {
      emitUpdateStatus({
        status: "checking",
        currentVersion: app.getVersion(),
        message: "Checking for updates…"
      });
      await autoUpdater.checkForUpdates();
      return latestUpdateState;
    } catch (err) {
      const errState: UpdateStatusPayload = {
        status: "error",
        currentVersion: app.getVersion(),
        message:
          err instanceof Error
            ? err.message
            : "Update server unavailable. Make sure your GitHub Releases repo is published."
      };
      emitUpdateStatus(errState);
      return errState;
    }
  });

  ipcMain.handle("app:install-update", () => {
    if (!app.isPackaged || latestUpdateState.status !== "downloaded") return false;
    isQuitting = true;
    shutdownAcked = true;
    autoUpdater.quitAndInstall(true, true);
    return true;
  });

  ipcMain.on("wyze:shutdown-ready", () => {
    if (!shutdownAcked) {
      shutdownAcked = true;
      app.quit();
    }
  });

  ipcMain.on("window:minimize", () => mainWindow?.minimize());
  ipcMain.on("window:toggle-maximize", () => {
    if (!mainWindow) return;
    if (mainWindow.isMaximized()) mainWindow.unmaximize();
    else mainWindow.maximize();
  });
  ipcMain.on("window:close-or-hide", () => mainWindow?.close());
}

app.on("before-quit", (event) => {
  isQuitting = true;
  if (!shutdownAcked && mainWindow && !mainWindow.isDestroyed()) {
    event.preventDefault();
    mainWindow.webContents.send("wyze:before-shutdown");
    setTimeout(() => {
      if (!shutdownAcked) {
        shutdownAcked = true;
        app.quit();
      }
    }, 1500);
  }
});

app.whenReady().then(() => {
  app.setAppUserModelId("com.aistudio.wyze.desktop");

  // Allow microphone access for audio-only voice calls; strictly deny video/camera.
  session.defaultSession.setPermissionRequestHandler((_webContents, permission, callback, details) => {
    if (permission === "media") {
      const mediaTypes = (details as { mediaTypes?: string[] })?.mediaTypes ?? [];
      const wantsVideo = mediaTypes.includes("video");
      callback(!wantsVideo);
      return;
    }
    callback(permission === "notifications");
  });

  registerIpc();
  createWindow();
  createTray();

  if (app.isPackaged) {
    configureAutoUpdater();
    autoUpdater.checkForUpdates().catch(() => {
      // Safe no-op when offline or repo not yet published
    });
  }

  app.on("activate", () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
    else showMainWindow();
  });
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin" && isQuitting) {
    app.quit();
  }
});
