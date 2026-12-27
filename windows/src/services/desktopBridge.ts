import type { PublicDesktopSettings, UpdateStatusPayload } from "../types";

const FALLBACK_KEY = "wyze_desktop_fallback_prefs";
const webNotifications = new Map<string, Notification>();

function readFallback(): PublicDesktopSettings {
  try {
    const raw = localStorage.getItem(FALLBACK_KEY);
    if (raw) {
      const p = JSON.parse(raw) as Partial<PublicDesktopSettings>;
      return {
        visualMode:
          p.visualMode === "PERFORMANCE" || p.visualMode === "BALANCED" || p.visualMode === "APPEARANCE"
            ? p.visualMode
            : "BALANCED",
        notificationsEnabled: p.notificationsEnabled ?? true,
        minimizeToTray: p.minimizeToTray ?? true,
        startWithWindows: false,
        appLockEnabled: false,
        hasPin: false,
        encryptionAvailable: false
      };
    }
  } catch {
    // ignore
  }
  return {
    visualMode: "BALANCED",
    notificationsEnabled: true,
    minimizeToTray: true,
    startWithWindows: false,
    appLockEnabled: false,
    hasPin: false,
    encryptionAvailable: false
  };
}

export const desktopBridge = {
  get isDesktop(): boolean {
    return Boolean(window.wyzeDesktop?.isDesktop);
  },

  async getSettings(): Promise<PublicDesktopSettings> {
    if (window.wyzeDesktop) return window.wyzeDesktop.getSettings();
    return readFallback();
  },

  async updateSettings(
    patch: Partial<
      Pick<
        PublicDesktopSettings,
        "visualMode" | "notificationsEnabled" | "minimizeToTray" | "startWithWindows" | "appLockEnabled"
      >
    >
  ): Promise<PublicDesktopSettings> {
    if (window.wyzeDesktop) return window.wyzeDesktop.updateSettings(patch);
    const next = { ...readFallback(), ...patch };
    localStorage.setItem(FALLBACK_KEY, JSON.stringify(next));
    return next;
  },

  async setPin(pin: string): Promise<PublicDesktopSettings> {
    if (!window.wyzeDesktop) {
      throw new Error("Encrypted PIN lock is only available inside KLYRO Desktop (.exe).");
    }
    return window.wyzeDesktop.setPin(pin);
  },

  async verifyPin(pin: string): Promise<boolean> {
    if (!window.wyzeDesktop) return true;
    return window.wyzeDesktop.verifyPin(pin);
  },

  async removePin(currentPin: string): Promise<{ ok: boolean; settings: PublicDesktopSettings }> {
    if (!window.wyzeDesktop) return { ok: true, settings: readFallback() };
    return window.wyzeDesktop.removePin(currentPin);
  },

  async uploadToCatbox(bytes: Uint8Array, filename: string, mime: string): Promise<string | null> {
    if (!window.wyzeDesktop) return null;
    return window.wyzeDesktop.uploadToCatbox(bytes, filename, mime);
  },

  async showNotification(payload: {
    conversationId: string;
    title: string;
    body: string;
  }): Promise<void> {
    if (window.wyzeDesktop) {
      await window.wyzeDesktop.showNotification(payload);
    } else if (typeof Notification !== "undefined" && Notification.permission === "granted") {
      try {
        webNotifications.get(payload.conversationId)?.close();
      } catch {
        // ignore
      }
      const n = new Notification(payload.title, { body: payload.body });
      webNotifications.set(payload.conversationId, n);
      n.onclose = () => {
        if (webNotifications.get(payload.conversationId) === n) {
          webNotifications.delete(payload.conversationId);
        }
      };
    }
  },

  async dismissNotification(conversationId: string): Promise<void> {
    if (!conversationId) return;
    if (window.wyzeDesktop) {
      await window.wyzeDesktop.dismissNotification(conversationId);
    } else {
      const n = webNotifications.get(conversationId);
      if (n) {
        try {
          n.close();
        } catch {
          // ignore
        }
        webNotifications.delete(conversationId);
      }
    }
  },

  async googleLoopbackSignIn(clientId: string) {
    if (!window.wyzeDesktop) {
      throw new Error("Desktop loopback OAuth requires Electron.");
    }
    return window.wyzeDesktop.googleLoopbackSignIn(clientId);
  },

  async firebaseBrowserSignIn() {
    if (!window.wyzeDesktop) {
      throw new Error("System-browser Firebase sign-in requires Electron.");
    }
    return window.wyzeDesktop.firebaseBrowserSignIn();
  },

  async getAppVersion(): Promise<string> {
    if (!window.wyzeDesktop) return "1.0.0";
    return window.wyzeDesktop.getAppVersion();
  },

  async checkForUpdates(): Promise<UpdateStatusPayload> {
    if (!window.wyzeDesktop) {
      return {
        status: "browser",
        currentVersion: "1.0.0",
        message: "Automatic updates run inside the installed KLYRO Windows app (.exe)."
      };
    }
    return window.wyzeDesktop.checkForUpdates();
  },

  async installUpdate(): Promise<boolean> {
    if (!window.wyzeDesktop) return false;
    return window.wyzeDesktop.installUpdate();
  },

  onUpdateStatus(cb: (payload: UpdateStatusPayload) => void): () => void {
    return window.wyzeDesktop ? window.wyzeDesktop.onUpdateStatus(cb) : () => {};
  },

  onOpenConversation(cb: (conversationId: string) => void): () => void {
    return window.wyzeDesktop ? window.wyzeDesktop.onOpenConversation(cb) : () => {};
  },

  onBeforeShutdown(cb: () => void): () => void {
    return window.wyzeDesktop ? window.wyzeDesktop.onBeforeShutdown(cb) : () => {};
  },

  onFocusSearch(cb: () => void): () => void {
    return window.wyzeDesktop ? window.wyzeDesktop.onFocusSearch(cb) : () => {};
  },

  onWindowVisibility(cb: (visible: boolean) => void): () => void {
    return window.wyzeDesktop ? window.wyzeDesktop.onWindowVisibility(cb) : () => {};
  },

  showIncomingCallPopup(payload: {
    callId: string;
    callerName: string;
    callerUsername: string;
    subtitle?: string;
    initials?: string;
    photoUrl?: string;
  }) {
    window.wyzeDesktop?.showIncomingCallPopup(payload);
  },

  closeIncomingCallPopup() {
    window.wyzeDesktop?.closeIncomingCallPopup();
  },

  onCallPopupAction(
    cb: (payload: { action: "answer" | "decline"; callId: string }) => void
  ): () => void {
    return window.wyzeDesktop ? window.wyzeDesktop.onCallPopupAction(cb) : () => {};
  },

  setContentProtection(enabled: boolean) {
    window.wyzeDesktop?.setContentProtection(enabled);
  },

  notifyShutdownReady() {
    window.wyzeDesktop?.notifyShutdownReady();
  }
};
