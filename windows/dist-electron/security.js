"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.loadPublicSettings = loadPublicSettings;
exports.updateSettings = updateSettings;
exports.hashPin = hashPin;
exports.verifyPinHash = verifyPinHash;
exports.setAppLockPin = setAppLockPin;
exports.clearAppLockPin = clearAppLockPin;
exports.verifyAppLockPin = verifyAppLockPin;
const crypto_1 = __importDefault(require("crypto"));
const fs_1 = __importDefault(require("fs"));
const path_1 = __importDefault(require("path"));
const electron_1 = require("electron");
const DEFAULT_SETTINGS = {
    visualMode: "BALANCED",
    notificationsEnabled: true,
    minimizeToTray: true,
    startWithWindows: false,
    appLockEnabled: false
};
function settingsFilePath() {
    return path_1.default.join(electron_1.app.getPath("userData"), "wyze-settings.bin");
}
function safeReadRaw() {
    const filePath = settingsFilePath();
    if (!fs_1.default.existsSync(filePath))
        return { ...DEFAULT_SETTINGS };
    try {
        const rawBuf = fs_1.default.readFileSync(filePath);
        let jsonText;
        if (electron_1.safeStorage.isEncryptionAvailable()) {
            jsonText = electron_1.safeStorage.decryptString(rawBuf);
        }
        else {
            jsonText = rawBuf.toString("utf8");
        }
        const parsed = JSON.parse(jsonText);
        return {
            visualMode: parsed.visualMode === "PERFORMANCE" ||
                parsed.visualMode === "BALANCED" ||
                parsed.visualMode === "APPEARANCE"
                ? parsed.visualMode
                : "BALANCED",
            notificationsEnabled: typeof parsed.notificationsEnabled === "boolean"
                ? parsed.notificationsEnabled
                : true,
            minimizeToTray: typeof parsed.minimizeToTray === "boolean" ? parsed.minimizeToTray : true,
            startWithWindows: typeof parsed.startWithWindows === "boolean" ? parsed.startWithWindows : false,
            appLockEnabled: typeof parsed.appLockEnabled === "boolean" ? parsed.appLockEnabled : false,
            pinHash: typeof parsed.pinHash === "string" ? parsed.pinHash : undefined
        };
    }
    catch {
        return { ...DEFAULT_SETTINGS };
    }
}
function safeWriteRaw(settings) {
    const filePath = settingsFilePath();
    fs_1.default.mkdirSync(path_1.default.dirname(filePath), { recursive: true });
    const payload = JSON.stringify(settings);
    if (electron_1.safeStorage.isEncryptionAvailable()) {
        fs_1.default.writeFileSync(filePath, electron_1.safeStorage.encryptString(payload));
    }
    else {
        fs_1.default.writeFileSync(filePath, payload, { encoding: "utf8", mode: 0o600 });
    }
}
function loadPublicSettings() {
    const current = safeReadRaw();
    const { pinHash, ...rest } = current;
    return {
        ...rest,
        hasPin: Boolean(pinHash),
        encryptionAvailable: electron_1.safeStorage.isEncryptionAvailable()
    };
}
function updateSettings(patch) {
    const current = safeReadRaw();
    const next = {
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
function hashPin(pin) {
    const salt = crypto_1.default.randomBytes(16).toString("hex");
    const hash = crypto_1.default.scryptSync(pin, salt, 64).toString("hex");
    return `${salt}:${hash}`;
}
function verifyPinHash(pin, stored) {
    const [salt, expectedHex] = stored.split(":");
    if (!salt || !expectedHex)
        return false;
    const derived = crypto_1.default.scryptSync(pin, salt, 64);
    const expected = Buffer.from(expectedHex, "hex");
    if (derived.length !== expected.length)
        return false;
    return crypto_1.default.timingSafeEqual(derived, expected);
}
function setAppLockPin(pin) {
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
function clearAppLockPin(currentPin) {
    const current = safeReadRaw();
    if (current.pinHash && !verifyPinHash(currentPin.trim(), current.pinHash)) {
        return { ok: false, settings: loadPublicSettings() };
    }
    current.pinHash = undefined;
    current.appLockEnabled = false;
    safeWriteRaw(current);
    return { ok: true, settings: loadPublicSettings() };
}
function verifyAppLockPin(pin) {
    const current = safeReadRaw();
    if (!current.pinHash)
        return true;
    return verifyPinHash(pin.trim(), current.pinHash);
}
