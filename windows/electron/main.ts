import fs from "fs";
import path from "path";
import {
  app,
  BrowserWindow,
  ipcMain,
  Menu,
  nativeImage,
  Notification,
  screen,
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
let callPopupWindow: BrowserWindow | null = null;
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

function compareSemver(a: string, b: string): number {
  const pa = a.split(".").map((n) => parseInt(n.replace(/\D/g, ""), 10) || 0);
  const pb = b.split(".").map((n) => parseInt(n.replace(/\D/g, ""), 10) || 0);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const va = pa[i] ?? 0;
    const vb = pb[i] ?? 0;
    if (va !== vb) return va - vb;
  }
  return 0;
}

function cleanWindowsReleaseVersion(tag: string): string {
  return tag
    .trim()
    .replace(/^windows-v/i, "")
    .replace(/^windows-/i, "")
    .replace(/^v/i, "")
    .trim();
}

async function resolveLatestWindowsFeedUrl(): Promise<string | null> {
  const configured = readConfiguredGithubRepo();
  if (!configured) return null;
  try {
    const apiUrl = `https://api.github.com/repos/${configured.owner}/${configured.repo}/releases?per_page=30`;
    const res = await fetch(apiUrl, {
      headers: {
        Accept: "application/vnd.github+json",
        "User-Agent": `KLYRO-Desktop/${app.getVersion()}`
      }
    });
    if (!res.ok) return null;
    const releases = (await res.json()) as Array<{
      draft?: boolean;
      prerelease?: boolean;
      tag_name?: string;
      assets?: Array<{ name?: string }>;
    }>;

    let bestTag: string | null = null;
    let bestVersion = "";
    for (const rel of releases) {
      if (rel.draft || rel.prerelease) continue;
      const tag = String(rel.tag_name ?? "").trim();
      if (!tag || /^android-/i.test(tag)) continue;
      const hasLatestYml = (rel.assets ?? []).some(
        (asset) => String(asset?.name ?? "").toLowerCase() === "latest.yml"
      );
      if (!hasLatestYml) continue;
      const ver = cleanWindowsReleaseVersion(tag);
      if (!ver) continue;
      if (!bestTag || compareSemver(ver, bestVersion) > 0) {
        bestTag = tag;
        bestVersion = ver;
      }
    }
    if (!bestTag) return null;
    return `https://github.com/${configured.owner}/${configured.repo}/releases/download/${bestTag}/`;
  } catch {
    return null;
  }
}

let autoUpdaterListenersBound = false;

async function prepareWindowsAutoUpdaterFeed(): Promise<boolean> {
  const feedUrl = await resolveLatestWindowsFeedUrl();
  if (feedUrl) {
    autoUpdater.setFeedURL({
      provider: "generic",
      url: feedUrl
    });
    return true;
  }
  return false;
}

function configureAutoUpdater(): void {
  if (autoUpdaterListenersBound) return;
  autoUpdaterListenersBound = true;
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
  const candidates = process.platform === "win32"
    ? [
        path.join(process.resourcesPath || "", "resources", "icon.ico"),
        path.join(__dirname, "..", "resources", "icon.ico"),
        path.join(process.resourcesPath || "", "resources", "icon.png"),
        path.join(__dirname, "..", "resources", "icon.png"),
        path.join(__dirname, "..", "dist", "assets", "klyro_icon.png")
      ]
    : [
        path.join(process.resourcesPath || "", "resources", "icon.png"),
        path.join(__dirname, "..", "resources", "icon.png"),
        path.join(__dirname, "..", "dist", "assets", "klyro_icon.png")
      ];
  for (const candidate of candidates) {
    if (candidate && fs.existsSync(candidate)) return candidate;
  }
  return path.join(__dirname, "..", "resources", "icon.png");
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
    mainWindow?.webContents.send("wyze:window-visibility", true);
  });

  mainWindow.on("minimize", () => {
    mainWindow?.webContents.send("wyze:window-visibility", false);
  });
  mainWindow.on("hide", () => {
    mainWindow?.webContents.send("wyze:window-visibility", false);
  });
  mainWindow.on("restore", () => {
    mainWindow?.webContents.send("wyze:window-visibility", true);
  });
  mainWindow.on("show", () => {
    mainWindow?.webContents.send("wyze:window-visibility", true);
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
    closeCallPopupWindow();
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
      const foundFeed = await prepareWindowsAutoUpdaterFeed();
      if (!foundFeed) {
        const upToDate: UpdateStatusPayload = {
          status: "up-to-date",
          currentVersion: app.getVersion(),
          message: `You are on the latest Windows version (v${app.getVersion()}).`
        };
        emitUpdateStatus(upToDate);
        return upToDate;
      }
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

  ipcMain.on(
    "call:show-popup",
    (
      _,
      payload: {
        callId: string;
        callerName: string;
        callerUsername: string;
        subtitle?: string;
        initials?: string;
        photoUrl?: string;
      }
    ) => {
      showCallPopupWindow(payload);
    }
  );
  ipcMain.on("call:close-popup", () => closeCallPopupWindow());
  ipcMain.on("window:set-content-protection", (_, enabled: boolean) => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.setContentProtection(Boolean(enabled));
    }
  });
}

function closeCallPopupWindow(): void {
  if (callPopupWindow && !callPopupWindow.isDestroyed()) {
    callPopupWindow.destroy();
  }
  callPopupWindow = null;
}

function escapeHtml(raw: string): string {
  return String(raw ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function showCallPopupWindow(payload: {
  callId: string;
  callerName: string;
  callerUsername: string;
  subtitle?: string;
  initials?: string;
  photoUrl?: string;
}): void {
  closeCallPopupWindow();
  const display = screen.getPrimaryDisplay();
  const workArea = display.workArea;
  const width = 348;
  const height = 148;
  const x = Math.round(workArea.x + workArea.width - width - 16);
  const y = Math.round(workArea.y + workArea.height - height - 16);

  callPopupWindow = new BrowserWindow({
    width,
    height,
    x,
    y,
    frame: false,
    transparent: true,
    alwaysOnTop: true,
    resizable: false,
    movable: true,
    skipTaskbar: true,
    focusable: true,
    show: false,
    webPreferences: {
      nodeIntegration: false,
      contextIsolation: true,
      sandbox: true
    }
  });
  callPopupWindow.setAlwaysOnTop(true, "screen-saver");

  const safeName = escapeHtml(payload.callerName || payload.callerUsername || "KLYRO Call").slice(0, 48);
  const safeSub = escapeHtml(payload.subtitle || "Incoming voice call").slice(0, 64);
  const safeInit = escapeHtml((payload.initials || safeName.slice(0, 2) || "KY").toUpperCase()).slice(0, 2);
  const rawPhoto = typeof payload.photoUrl === "string" ? payload.photoUrl.trim() : "";
  const validPhoto =
    rawPhoto.startsWith("https://") || rawPhoto.startsWith("data:image/")
      ? escapeHtml(rawPhoto)
      : "";
  const avatarHtml = validPhoto
    ? `<img class="avatar-img" src="${validPhoto}" alt="" onerror="this.style.display='none';this.nextElementSibling.style.display='flex'" /><div class="avatar" style="display:none">${safeInit}</div>`
    : `<div class="avatar">${safeInit}</div>`;

  const html = `<!doctype html>
<html><head><meta charset="utf-8"><style>
  *{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;}
  body{background:transparent;padding:6px;overflow:hidden;user-select:none;}
  .card{-webkit-app-region:drag;cursor:move;background:linear-gradient(135deg,#240d10 0%,#0f0f12 100%);border:1px solid rgba(242,15,22,0.52);border-radius:20px;padding:14px 16px;color:#fff;box-shadow:0 12px 32px rgba(0,0,0,0.7);display:flex;flex-direction:column;gap:12px;height:136px;justify-content:space-between;}
  .top{display:flex;align-items:center;gap:12px;}
  .avatar{width:46px;height:46px;border-radius:50%;background:linear-gradient(135deg,#f20f16,#9e0b10);display:flex;align-items:center;justify-content:center;font-weight:700;font-size:16px;flex-shrink:0;box-shadow:0 0 0 3px rgba(242,15,22,0.22);}
  .avatar-img{width:46px;height:46px;border-radius:50%;object-fit:cover;flex-shrink:0;box-shadow:0 0 0 3px rgba(242,15,22,0.28);background:#1a0809;}
  .meta{min-width:0;flex:1;}
  .name{font-size:15px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}
  .sub{font-size:12px;color:#fca5a5;margin-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}
  .actions{-webkit-app-region:no-drag;display:flex;gap:10px;}
  .btn{-webkit-app-region:no-drag;flex:1;height:40px;border:none;border-radius:999px;font-size:13.5px;font-weight:600;color:#fff;cursor:pointer;display:flex;align-items:center;justify-content:center;gap:6px;}
  .decline{background:#ef4444;}
  .decline:hover{background:#dc2626;}
  .accept{background:#22c55e;}
  .accept:hover{background:#16a34a;}
</style></head><body>
  <div class="card">
    <div class="top">
      ${avatarHtml}
      <div class="meta">
        <div class="name">${safeName}</div>
        <div class="sub">${safeSub}</div>
      </div>
    </div>
    <div class="actions">
      <button class="btn decline" onclick="window.location.href='klyro-call://decline'">Decline</button>
      <button class="btn accept" onclick="window.location.href='klyro-call://answer'">Answer</button>
    </div>
  </div>
</body></html>`;

  callPopupWindow.webContents.on("will-navigate", (event, url) => {
    event.preventDefault();
    if (url.startsWith("klyro-call://answer")) {
      showMainWindow();
      mainWindow?.webContents.send("call:popup-action", { action: "answer", callId: payload.callId });
      closeCallPopupWindow();
    } else if (url.startsWith("klyro-call://decline")) {
      mainWindow?.webContents.send("call:popup-action", { action: "decline", callId: payload.callId });
      closeCallPopupWindow();
    }
  });

  callPopupWindow.once("ready-to-show", () => {
    callPopupWindow?.showInactive();
  });

  callPopupWindow.loadURL(`data:text/html;charset=utf-8,${encodeURIComponent(html)}`);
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
    prepareWindowsAutoUpdaterFeed()
      .then((found) => {
        if (found) return autoUpdater.checkForUpdates();
        return undefined;
      })
      .catch(() => {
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
