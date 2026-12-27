import { contextBridge, ipcRenderer } from "electron";

export type VisualMode = "PERFORMANCE" | "BALANCED" | "APPEARANCE";

export interface PublicDesktopSettings {
  visualMode: VisualMode;
  notificationsEnabled: boolean;
  minimizeToTray: boolean;
  startWithWindows: boolean;
  appLockEnabled: boolean;
  hasPin: boolean;
  encryptionAvailable: boolean;
}

export interface UpdateStatusPayload {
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

export interface WyzeDesktopBridge {
  isDesktop: true;
  platform: string;
  getSettings: () => Promise<PublicDesktopSettings>;
  updateSettings: (
    patch: Partial<
      Pick<
        PublicDesktopSettings,
        "visualMode" | "notificationsEnabled" | "minimizeToTray" | "startWithWindows" | "appLockEnabled"
      >
    >
  ) => Promise<PublicDesktopSettings>;
  setPin: (pin: string) => Promise<PublicDesktopSettings>;
  verifyPin: (pin: string) => Promise<boolean>;
  removePin: (currentPin: string) => Promise<{ ok: boolean; settings: PublicDesktopSettings }>;
  uploadToCatbox: (bytes: Uint8Array, filename: string, mime: string) => Promise<string | null>;
  showNotification: (payload: { conversationId: string; title: string; body: string }) => Promise<void>;
  dismissNotification: (conversationId: string) => Promise<void>;
  googleLoopbackSignIn: (clientId: string) => Promise<{ idToken?: string; accessToken?: string }>;
  firebaseBrowserSignIn: () => Promise<{ idToken?: string; accessToken?: string }>;
  getAppVersion: () => Promise<string>;
  checkForUpdates: () => Promise<UpdateStatusPayload>;
  installUpdate: () => Promise<boolean>;
  onUpdateStatus: (cb: (payload: UpdateStatusPayload) => void) => () => void;
  onOpenConversation: (cb: (conversationId: string) => void) => () => void;
  onBeforeShutdown: (cb: () => void) => () => void;
  onFocusSearch: (cb: () => void) => () => void;
  onWindowVisibility: (cb: (visible: boolean) => void) => () => void;
  showIncomingCallPopup: (payload: {
    callId: string;
    callerName: string;
    callerUsername: string;
    subtitle?: string;
    initials?: string;
    photoUrl?: string;
  }) => void;
  closeIncomingCallPopup: () => void;
  onCallPopupAction: (cb: (payload: { action: "answer" | "decline"; callId: string }) => void) => () => void;
  setContentProtection: (enabled: boolean) => void;
  notifyShutdownReady: () => void;
  minimizeWindow: () => void;
  toggleMaximizeWindow: () => void;
  hideOrCloseWindow: () => void;
}

const bridge: WyzeDesktopBridge = {
  isDesktop: true,
  platform: process.platform,
  getSettings: () => ipcRenderer.invoke("settings:get"),
  updateSettings: (patch) => ipcRenderer.invoke("settings:update", patch),
  setPin: (pin) => ipcRenderer.invoke("lock:set-pin", pin),
  verifyPin: (pin) => ipcRenderer.invoke("lock:verify-pin", pin),
  removePin: (currentPin) => ipcRenderer.invoke("lock:remove-pin", currentPin),
  uploadToCatbox: (bytes, filename, mime) =>
    ipcRenderer.invoke("media:upload-catbox", bytes, filename, mime),
  showNotification: (payload) => ipcRenderer.invoke("notify:show", payload),
  dismissNotification: (conversationId) => ipcRenderer.invoke("notify:dismiss", conversationId),
  googleLoopbackSignIn: (clientId) => ipcRenderer.invoke("auth:google-loopback", clientId),
  firebaseBrowserSignIn: () => ipcRenderer.invoke("auth:firebase-browser"),
  getAppVersion: () => ipcRenderer.invoke("app:get-version"),
  checkForUpdates: () => ipcRenderer.invoke("app:check-updates"),
  installUpdate: () => ipcRenderer.invoke("app:install-update"),
  onUpdateStatus: (cb) => {
    const handler = (_: Electron.IpcRendererEvent, payload: UpdateStatusPayload) => cb(payload);
    ipcRenderer.on("klyro:update-status", handler);
    return () => ipcRenderer.removeListener("klyro:update-status", handler);
  },
  onOpenConversation: (cb) => {
    const handler = (_: Electron.IpcRendererEvent, convId: string) => cb(convId);
    ipcRenderer.on("wyze:open-conversation", handler);
    return () => ipcRenderer.removeListener("wyze:open-conversation", handler);
  },
  onBeforeShutdown: (cb) => {
    const handler = () => cb();
    ipcRenderer.on("wyze:before-shutdown", handler);
    return () => ipcRenderer.removeListener("wyze:before-shutdown", handler);
  },
  onFocusSearch: (cb) => {
    const handler = () => cb();
    ipcRenderer.on("wyze:focus-search", handler);
    return () => ipcRenderer.removeListener("wyze:focus-search", handler);
  },
  onWindowVisibility: (cb) => {
    const handler = (_: Electron.IpcRendererEvent, visible: boolean) => cb(Boolean(visible));
    ipcRenderer.on("wyze:window-visibility", handler);
    return () => ipcRenderer.removeListener("wyze:window-visibility", handler);
  },
  showIncomingCallPopup: (payload) => ipcRenderer.send("call:show-popup", payload),
  closeIncomingCallPopup: () => ipcRenderer.send("call:close-popup"),
  onCallPopupAction: (cb) => {
    const handler = (
      _: Electron.IpcRendererEvent,
      payload: { action: "answer" | "decline"; callId: string }
    ) => cb(payload);
    ipcRenderer.on("call:popup-action", handler);
    return () => ipcRenderer.removeListener("call:popup-action", handler);
  },
  setContentProtection: (enabled) => ipcRenderer.send("window:set-content-protection", Boolean(enabled)),
  notifyShutdownReady: () => ipcRenderer.send("wyze:shutdown-ready"),
  minimizeWindow: () => ipcRenderer.send("window:minimize"),
  toggleMaximizeWindow: () => ipcRenderer.send("window:toggle-maximize"),
  hideOrCloseWindow: () => ipcRenderer.send("window:close-or-hide")
};

contextBridge.exposeInMainWorld("wyzeDesktop", bridge);
