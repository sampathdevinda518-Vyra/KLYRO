import crypto from "crypto";
import fs from "fs";
import path from "path";
import { app, safeStorage } from "electron";

export type VisualMode = "PERFORMANCE" | "BALANCED" | "APPEARANCE";

export interface StoredSettings {
  visualMode: VisualMode;
  notificationsEnabled: boolean;
  minimizeToTray: boolean;
  startWithWindows: boolean;
  appLockEnabled: boolean;
  /** scrypt-hashed PIN stored as "<saltHex>:<hashHex>", never plaintext */
  pinHash?: string;
}

const DEFAULT_SETTINGS: StoredSettings = {
  visualMode: "BALANCED",
  notificationsEnabled: true,
  minimizeToTray: true,
  startWithWindows: false,
  appLockEnabled: false
};

function settingsFilePath(): string {
  return path.join(app.getPath("userData"), "wyze-settings.bin");
}

function safeReadRaw(): StoredSettings {
  const filePath = settingsFilePath();
  if (!fs.existsSync(filePath)) return { ...DEFAULT_SETTINGS };
  try {
    const rawBuf = fs.readFileSync(filePath);
    let jsonText: string;
    if (safeStorage.isEncryptionAvailable()) {
      jsonText = safeStorage.decryptString(rawBuf);
    } else {
      jsonText = rawBuf.toString("utf8");
    }
    const parsed = JSON.parse(jsonText) as Partial<StoredSettings>;
    return {
      visualMode:
        parsed.visualMode === "PERFORMANCE" ||
        parsed.visualMode === "BALANCED" ||
        parsed.visualMode === "APPEARANCE"
          ? parsed.visualMode
          : "BALANCED",
      notificationsEnabled:
        typeof parsed.notificationsEnabled === "boolean"
          ? parsed.notificationsEnabled
          : true,
      minimizeToTray:
        typeof parsed.minimizeToTray === "boolean" ? parsed.minimizeToTray : true,
      startWithWindows:
        typeof parsed.startWithWindows === "boolean" ? parsed.startWithWindows : false,
      appLockEnabled:
        typeof parsed.appLockEnabled === "boolean" ? parsed.appLockEnabled : false,
      pinHash: typeof parsed.pinHash === "string" ? parsed.pinHash : undefined
    };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

function safeWriteRaw(settings: StoredSettings): void {
  const filePath = settingsFilePath();
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  const payload = JSON.stringify(settings);
  if (safeStorage.isEncryptionAvailable()) {
    fs.writeFileSync(filePath, safeStorage.encryptString(payload));
  } else {
    fs.writeFileSync(filePath, payload, { encoding: "utf8", mode: 0o600 });
  }
}

export function loadPublicSettings(): Omit<StoredSettings, "pinHash"> & { hasPin: boolean; encryptionAvailable: boolean } {
  const current = safeReadRaw();
  const { pinHash, ...rest } = current;
  return {
    ...rest,
    hasPin: Boolean(pinHash),
    encryptionAvailable: safeStorage.isEncryptionAvailable()
  };
}

export function updateSettings(
  patch: Partial<Pick<StoredSettings, "visualMode" | "notificationsEnabled" | "minimizeToTray" | "startWithWindows" | "appLockEnabled">>
): ReturnType<typeof loadPublicSettings> {
  const current = safeReadRaw();
  const next: StoredSettings = {
    ...current,
    ...(patch.visualMode && ["PERFORMANCE", "BALANCED", "APPEARANCE"].includes(patch.visualMode)
      ? { visualMode: patch.visualMode }
      : {}),
    ...(typeof patch.notificationsEnabled === "boolean"
      ? { notificationsEnabled: patch.notificationsEnabled }
      : {}),
    ...(typeof patch.minimizeToTray === "boolean" ? { minimizeToTray: patch.minimizeToTray } : {}),
    ...(typeof patch.startWithWindows === "boolean"
      ? { startWithWindows: patch.startWithWindows }
      : {}),
    ...(typeof patch.appLockEnabled === "boolean"
      ? { appLockEnabled: current.pinHash ? patch.appLockEnabled : false }
      : {})
  };
  safeWriteRaw(next);
  return loadPublicSettings();
}

export function hashPin(pin: string): string {
  const salt = crypto.randomBytes(16).toString("hex");
  const hash = crypto.scryptSync(pin, salt, 64).toString("hex");
  return `${salt}:${hash}`;
}

export function verifyPinHash(pin: string, stored: string): boolean {
  const [salt, expectedHex] = stored.split(":");
  if (!salt || !expectedHex) return false;
  const derived = crypto.scryptSync(pin, salt, 64);
  const expected = Buffer.from(expectedHex, "hex");
  if (derived.length !== expected.length) return false;
  return crypto.timingSafeEqual(derived, expected);
}

export function setAppLockPin(pin: string): ReturnType<typeof loadPublicSettings> {
  const trimmed = pin.trim();
  if (!/^\d{4,8}$/.test(trimmed)) {
    throw new Error("PIN must be 4 to 8 digits.");
  }
  const current = safeReadRaw();
  current.pinHash = hashPin(trimmed);
  current.appLockEnabled = true;
  safeWriteRaw(current);
  return loadPublicSettings();
}

export function clearAppLockPin(currentPin: string): { ok: boolean; settings: ReturnType<typeof loadPublicSettings> } {
  const current = safeReadRaw();
  if (current.pinHash && !verifyPinHash(currentPin.trim(), current.pinHash)) {
    return { ok: false, settings: loadPublicSettings() };
  }
  current.pinHash = undefined;
  current.appLockEnabled = false;
  safeWriteRaw(current);
  return { ok: true, settings: loadPublicSettings() };
}

export function verifyAppLockPin(pin: string): boolean {
  const current = safeReadRaw();
  if (!current.pinHash) return true;
  return verifyPinHash(pin.trim(), current.pinHash);
}
