/**
 * Cross-platform End-to-End Encryption (E2EE) helper for KLYRO media files (photos, videos,
 * voice notes, and file attachments) on Windows Desktop using Web Crypto API.
 *
 * Byte-compatible with Android's `KlyroMediaCrypto.kt`:
 * - Media blob: [4B ASCII "KLY1"][12B IV][AES-256-GCM ciphertext + 16B tag]
 * - Per-device wrapped CEK map (`encKeys["${uid}__${deviceId}"]`):
 *   { epk: Base64(ephemeral ECDH P-256 SPKI),
 *     iv: Base64(12B GCM IV),
 *     wk: Base64(AES-256-GCM(key=HKDF-SHA256(shared, salt=chatId, info="KLYRO-MEDIA-KEY-V1"), iv, CEK)) }
 *
 * Plaintext media never leaves the sender's device unencrypted.
 */

const STORAGE_DEVICE_ID = "klyro_e2ee_device_id_v1";
const STORAGE_PRIV_PKCS8 = "klyro_e2ee_priv_pkcs8_v1";
const STORAGE_PUB_SPKI = "klyro_e2ee_pub_spki_v1";

const MAGIC = new Uint8Array([0x4b, 0x4c, 0x59, 0x31]); // "KLY1"
const HKDF_INFO = new TextEncoder().encode("KLYRO-MEDIA-KEY-V1");
const IV_LEN = 12;
const CEK_LEN = 32;
export const ENC_VERSION = 1;

export interface WrappedKeyEntry {
  epk: string;
  iv: string;
  wk: string;
}

export interface DeviceIdentity {
  deviceId: string;
  publicKeySpkiB64: string;
}

let cachedIdentity: DeviceIdentity | null = null;
let cachedPrivateKey: CryptoKey | null = null;
const MAX_OBJECT_URL_ENTRIES = 60;
const MAX_BYTES_CACHE_ENTRIES = 80;
const MAX_BYTES_CACHE_TOTAL = 64 * 1024 * 1024; // 64 MB RAM cap
const MAX_SINGLE_CACHED_BLOB = 16 * 1024 * 1024; // Skip pinning >16 MB blobs in JS heap

const decryptedObjectUrlCache = new Map<string, string>();
const decryptedBytesCache = new Map<string, { bytes: Uint8Array; mime: string }>();
let decryptedBytesCacheSize = 0;
const inFlightDecryptBytes = new Map<string, Promise<{ bytes: Uint8Array; mime: string } | null>>();

function getCachedBytes(key: string): { bytes: Uint8Array; mime: string } | undefined {
  const val = decryptedBytesCache.get(key);
  if (!val) return undefined;
  // Refresh LRU order
  decryptedBytesCache.delete(key);
  decryptedBytesCache.set(key, val);
  return val;
}

function setCachedBytes(key: string, entry: { bytes: Uint8Array; mime: string }): void {
  const size = entry.bytes.byteLength;
  if (size > MAX_SINGLE_CACHED_BLOB) return;
  const existing = decryptedBytesCache.get(key);
  if (existing) {
    decryptedBytesCacheSize -= existing.bytes.byteLength;
    decryptedBytesCache.delete(key);
  }
  while (
    (decryptedBytesCache.size >= MAX_BYTES_CACHE_ENTRIES ||
      decryptedBytesCacheSize + size > MAX_BYTES_CACHE_TOTAL) &&
    decryptedBytesCache.size > 0
  ) {
    const oldestKey = decryptedBytesCache.keys().next().value;
    if (oldestKey === undefined) break;
    const oldest = decryptedBytesCache.get(oldestKey);
    if (oldest) decryptedBytesCacheSize -= oldest.bytes.byteLength;
    decryptedBytesCache.delete(oldestKey);
  }
  decryptedBytesCache.set(key, entry);
  decryptedBytesCacheSize += size;
}

function getCachedObjectUrl(key: string): string | undefined {
  const url = decryptedObjectUrlCache.get(key);
  if (!url) return undefined;
  decryptedObjectUrlCache.delete(key);
  decryptedObjectUrlCache.set(key, url);
  return url;
}

function setCachedObjectUrl(key: string, url: string): void {
  const existing = decryptedObjectUrlCache.get(key);
  if (existing && existing !== url) {
    try {
      URL.revokeObjectURL(existing);
    } catch {
      // ignore
    }
    decryptedObjectUrlCache.delete(key);
  }
  while (decryptedObjectUrlCache.size >= MAX_OBJECT_URL_ENTRIES && decryptedObjectUrlCache.size > 0) {
    const oldestKey = decryptedObjectUrlCache.keys().next().value;
    if (oldestKey === undefined) break;
    const oldestUrl = decryptedObjectUrlCache.get(oldestKey);
    decryptedObjectUrlCache.delete(oldestKey);
    if (oldestUrl) {
      try {
        URL.revokeObjectURL(oldestUrl);
      } catch {
        // ignore
      }
    }
  }
  decryptedObjectUrlCache.set(key, url);
}

export function clearDecryptedMediaCaches(): void {
  for (const url of decryptedObjectUrlCache.values()) {
    try {
      URL.revokeObjectURL(url);
    } catch {
      // ignore
    }
  }
  decryptedObjectUrlCache.clear();
  decryptedBytesCache.clear();
  decryptedBytesCacheSize = 0;
  inFlightDecryptBytes.clear();
}

function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

function base64ToBytes(b64: string): Uint8Array {
  const clean = b64.replace(/\s+/g, "");
  const binary = atob(clean);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

function buildDeviceId(): string {
  const rnd = new Uint8Array(9);
  crypto.getRandomValues(rnd);
  const raw = bytesToBase64(rnd).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  return `win_${raw}`;
}

export async function ensureDeviceIdentity(): Promise<DeviceIdentity> {
  if (cachedIdentity && cachedPrivateKey) return cachedIdentity;

  try {
    const savedId = localStorage.getItem(STORAGE_DEVICE_ID);
    const savedPriv = localStorage.getItem(STORAGE_PRIV_PKCS8);
    const savedPub = localStorage.getItem(STORAGE_PUB_SPKI);
    if (savedId && savedPriv && savedPub) {
      const privKey = await crypto.subtle.importKey(
        "pkcs8",
        toArrayBuffer(base64ToBytes(savedPriv)),
        { name: "ECDH", namedCurve: "P-256" },
        true,
        ["deriveBits"]
      );
      cachedPrivateKey = privKey;
      cachedIdentity = { deviceId: savedId, publicKeySpkiB64: savedPub };
      return cachedIdentity;
    }
  } catch {
    // Regenerate below if stored key material is unreadable.
  }

  const kp = await crypto.subtle.generateKey(
    { name: "ECDH", namedCurve: "P-256" },
    true,
    ["deriveBits"]
  );
  const privBuf = new Uint8Array(await crypto.subtle.exportKey("pkcs8", kp.privateKey));
  const pubBuf = new Uint8Array(await crypto.subtle.exportKey("spki", kp.publicKey));
  const deviceId = localStorage.getItem(STORAGE_DEVICE_ID) || buildDeviceId();
  const pubB64 = bytesToBase64(pubBuf);

  localStorage.setItem(STORAGE_DEVICE_ID, deviceId);
  localStorage.setItem(STORAGE_PRIV_PKCS8, bytesToBase64(privBuf));
  localStorage.setItem(STORAGE_PUB_SPKI, pubB64);

  cachedPrivateKey = kp.privateKey;
  cachedIdentity = { deviceId, publicKeySpkiB64: pubB64 };
  return cachedIdentity;
}

export function generateContentKey(): Uint8Array {
  const cek = new Uint8Array(CEK_LEN);
  crypto.getRandomValues(cek);
  return cek;
}

export function isEncryptedBlob(bytes: Uint8Array): boolean {
  if (bytes.byteLength <= MAGIC.length + IV_LEN + 16) return false;
  return (
    bytes[0] === MAGIC[0] &&
    bytes[1] === MAGIC[1] &&
    bytes[2] === MAGIC[2] &&
    bytes[3] === MAGIC[3]
  );
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return copy.buffer;
}

export async function encryptMediaBytes(plaintext: Uint8Array, cek: Uint8Array): Promise<Uint8Array> {
  const iv = new Uint8Array(IV_LEN);
  crypto.getRandomValues(iv);
  const aesKey = await crypto.subtle.importKey("raw", toArrayBuffer(cek), { name: "AES-GCM" }, false, ["encrypt"]);
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: toArrayBuffer(iv) }, aesKey, toArrayBuffer(plaintext)));
  const out = new Uint8Array(MAGIC.length + iv.length + ct.length);
  out.set(MAGIC, 0);
  out.set(iv, MAGIC.length);
  out.set(ct, MAGIC.length + iv.length);
  return out;
}

export async function decryptMediaBytes(blob: Uint8Array, cek: Uint8Array): Promise<Uint8Array> {
  if (!isEncryptedBlob(blob)) {
    throw new Error("Invalid KLYRO encrypted media header.");
  }
  const iv = blob.subarray(MAGIC.length, MAGIC.length + IV_LEN);
  const ct = blob.subarray(MAGIC.length + IV_LEN);
  const aesKey = await crypto.subtle.importKey("raw", toArrayBuffer(cek), { name: "AES-GCM" }, false, ["decrypt"]);
  const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: toArrayBuffer(iv) }, aesKey, toArrayBuffer(ct));
  return new Uint8Array(pt);
}

async function deriveKek(sharedBits: ArrayBuffer, chatId: string): Promise<CryptoKey> {
  const hkdfKey = await crypto.subtle.importKey("raw", sharedBits, "HKDF", false, ["deriveKey"]);
  const salt = toArrayBuffer(new TextEncoder().encode(chatId));
  return crypto.subtle.deriveKey(
    { name: "HKDF", hash: "SHA-256", salt, info: toArrayBuffer(HKDF_INFO) },
    hkdfKey,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"]
  );
}

async function wrapForSinglePublicKey(
  chatId: string,
  cek: Uint8Array,
  recipientSpkiB64: string
): Promise<WrappedKeyEntry | null> {
  try {
    const recipientPub = await crypto.subtle.importKey(
      "spki",
      toArrayBuffer(base64ToBytes(recipientSpkiB64)),
      { name: "ECDH", namedCurve: "P-256" },
      false,
      []
    );
    const eph = await crypto.subtle.generateKey(
      { name: "ECDH", namedCurve: "P-256" },
      true,
      ["deriveBits"]
    );
    const shared = await crypto.subtle.deriveBits({ name: "ECDH", public: recipientPub }, eph.privateKey, 256);
    const kek = await deriveKek(shared, chatId);
    const iv = new Uint8Array(IV_LEN);
    crypto.getRandomValues(iv);
    const wk = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: toArrayBuffer(iv) }, kek, toArrayBuffer(cek)));
    const epk = new Uint8Array(await crypto.subtle.exportKey("spki", eph.publicKey));
    return {
      epk: bytesToBase64(epk),
      iv: bytesToBase64(iv),
      wk: bytesToBase64(wk)
    };
  } catch {
    return null;
  }
}

export async function wrapContentKeyForDevices(
  chatId: string,
  cek: Uint8Array,
  myUid: string,
  peerDevicePublicKeys: Record<string, Record<string, string>>
): Promise<Record<string, WrappedKeyEntry>> {
  const result: Record<string, WrappedKeyEntry> = {};
  const myIdentity = await ensureDeviceIdentity();

  const selfWrap = await wrapForSinglePublicKey(chatId, cek, myIdentity.publicKeySpkiB64);
  if (selfWrap) {
    result[`${myUid}__${myIdentity.deviceId}`] = selfWrap;
  }

  for (const [uid, deviceMap] of Object.entries(peerDevicePublicKeys)) {
    if (!uid || !deviceMap) continue;
    for (const [deviceId, spkiB64] of Object.entries(deviceMap)) {
      if (!deviceId || !spkiB64) continue;
      const mapKey = `${uid}__${deviceId}`;
      if (result[mapKey]) continue;
      const wrapped = await wrapForSinglePublicKey(chatId, cek, spkiB64);
      if (wrapped) result[mapKey] = wrapped;
    }
  }
  return result;
}

export async function unwrapContentKey(
  chatId: string,
  myUid: string,
  encKeys?: Record<string, WrappedKeyEntry> | null
): Promise<Uint8Array | null> {
  if (!encKeys) return null;
  try {
    const identity = await ensureDeviceIdentity();
    const priv = cachedPrivateKey;
    if (!priv) return null;
    const entry = encKeys[`${myUid}__${identity.deviceId}`];
    if (!entry?.epk || !entry?.iv || !entry?.wk) return null;

    const ephPub = await crypto.subtle.importKey(
      "spki",
      toArrayBuffer(base64ToBytes(entry.epk)),
      { name: "ECDH", namedCurve: "P-256" },
      false,
      []
    );
    const shared = await crypto.subtle.deriveBits({ name: "ECDH", public: ephPub }, priv, 256);
    const kek = await deriveKek(shared, chatId);
    const pt = await crypto.subtle.decrypt(
      { name: "AES-GCM", iv: toArrayBuffer(base64ToBytes(entry.iv)) },
      kek,
      toArrayBuffer(base64ToBytes(entry.wk))
    );
    return new Uint8Array(pt);
  } catch {
    return null;
  }
}

export async function fetchAndDecryptMediaBytes(
  cacheKey: string,
  urlOrBase64: string,
  chatId: string,
  myUid: string,
  encKeys?: Record<string, WrappedKeyEntry> | null,
  encMime?: string | null
): Promise<{ bytes: Uint8Array; mime: string } | null> {
  const cached = getCachedBytes(cacheKey);
  if (cached) return cached;

  const existingPromise = inFlightDecryptBytes.get(cacheKey);
  if (existingPromise) return existingPromise;

  const task = (async () => {
    try {
      const cek = await unwrapContentKey(chatId, myUid, encKeys);
      if (!cek) return null;

      let cipherBytes: Uint8Array;
      if (urlOrBase64.startsWith("http://") || urlOrBase64.startsWith("https://")) {
        const res = await fetch(urlOrBase64);
        if (!res.ok) return null;
        cipherBytes = new Uint8Array(await res.arrayBuffer());
      } else {
        const rawB64 = urlOrBase64.includes(",") ? urlOrBase64.split(",")[1] : urlOrBase64;
        cipherBytes = base64ToBytes(rawB64);
      }

      const plain = await decryptMediaBytes(cipherBytes, cek);
      const entry = { bytes: plain, mime: encMime || "application/octet-stream" };
      setCachedBytes(cacheKey, entry);
      return entry;
    } finally {
      inFlightDecryptBytes.delete(cacheKey);
    }
  })();

  inFlightDecryptBytes.set(cacheKey, task);
  return task;
}

export async function fetchAndDecryptObjectUrl(
  cacheKey: string,
  urlOrBase64: string,
  chatId: string,
  myUid: string,
  encKeys?: Record<string, WrappedKeyEntry> | null,
  encMime?: string | null
): Promise<string | null> {
  const cached = getCachedObjectUrl(cacheKey);
  if (cached) return cached;

  const decrypted = await fetchAndDecryptMediaBytes(cacheKey, urlOrBase64, chatId, myUid, encKeys, encMime);
  if (!decrypted) return null;

  const blob = new Blob([toArrayBuffer(decrypted.bytes)], { type: decrypted.mime });
  const objectUrl = URL.createObjectURL(blob);
  setCachedObjectUrl(cacheKey, objectUrl);
  return objectUrl;
}

export function uint8ToBase64(bytes: Uint8Array): string {
  return bytesToBase64(bytes);
}

export function base64ToUint8(b64: string): Uint8Array {
  return base64ToBytes(b64);
}
