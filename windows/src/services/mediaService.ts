import { desktopBridge } from "./desktopBridge";
import {
  ENC_VERSION,
  encryptMediaBytes,
  generateContentKey,
  uint8ToBase64,
  wrapContentKeyForDevices,
  type WrappedKeyEntry
} from "./mediaCrypto";

const MAX_CLOUD_DIM = 1600;
const MAX_FIRESTORE_BASE64 = 420_000;
const MAX_AVATAR_DATA_URL = 78_000;
const MAX_VIDEO_BYTES = 25 * 1024 * 1024;
const MAX_FILE_BYTES = 25 * 1024 * 1024;
const SUPPORTED_VIDEO_MIMES = new Set(["video/mp4", "video/webm", "video/quicktime", "video/3gpp"]);

export interface EncryptedUploadMeta {
  isEncrypted: true;
  encVersion: number;
  encMime: string;
  encFileName: string;
  encSize: number;
  encKeys: Record<string, WrappedKeyEntry>;
}

function loadImageElement(file: File): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      URL.revokeObjectURL(url);
      resolve(img);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error("Could not open the selected image."));
    };
    img.src = url;
  });
}

function renderJpegBlob(img: HTMLImageElement, maxDim: number, quality: number): Promise<Blob> {
  const w = img.naturalWidth || img.width || 1;
  const h = img.naturalHeight || img.height || 1;
  const largest = Math.max(w, h);
  const ratio = largest > maxDim ? maxDim / largest : 1;
  const targetW = Math.max(1, Math.round(w * ratio));
  const targetH = Math.max(1, Math.round(h * ratio));

  const canvas = document.createElement("canvas");
  canvas.width = targetW;
  canvas.height = targetH;
  const ctx = canvas.getContext("2d");
  if (!ctx) return Promise.reject(new Error("Canvas unavailable."));
  ctx.imageSmoothingEnabled = true;
  ctx.imageSmoothingQuality = "high";
  ctx.drawImage(img, 0, 0, targetW, targetH);

  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (blob) resolve(blob);
        else reject(new Error("Failed to compress image."));
      },
      "image/jpeg",
      quality
    );
  });
}

function blobToBase64NoPrefix(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const res = String(reader.result || "");
      const idx = res.indexOf(",");
      resolve(idx >= 0 ? res.slice(idx + 1) : res);
    };
    reader.onerror = () => reject(new Error("Failed to read compressed image."));
    reader.readAsDataURL(blob);
  });
}

function readVideoDurationMs(file: File): Promise<number> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const video = document.createElement("video");
    video.preload = "metadata";
    const done = (ms: number) => {
      URL.revokeObjectURL(url);
      resolve(Math.min(600_000, Math.max(0, Math.round(ms))));
    };
    const timer = window.setTimeout(() => done(0), 5_000);
    video.onloadedmetadata = () => {
      clearTimeout(timer);
      done(Number.isFinite(video.duration) ? video.duration * 1000 : 0);
    };
    video.onerror = () => {
      clearTimeout(timer);
      done(0);
    };
    video.src = url;
  });
}

/**
 * Unencrypted legacy chat photo upload (used only when no encryption context is passed, e.g., stories).
 */
export async function uploadChatPhoto(
  file: File
): Promise<{ imageUrl?: string; imageBase64?: string; mime: string }> {
  if (!file.type.startsWith("image/")) {
    throw new Error("Please select an image file.");
  }
  const img = await loadImageElement(file);
  const cloudBlob = await renderJpegBlob(img, MAX_CLOUD_DIM, 0.84);
  const bytes = new Uint8Array(await cloudBlob.arrayBuffer());

  if (desktopBridge.isDesktop) {
    const uploadedUrl = await desktopBridge.uploadToCatbox(
      bytes,
      file.name || "klyro_photo.jpg",
      "image/jpeg"
    );
    if (uploadedUrl && uploadedUrl.startsWith("https://")) {
      return { imageUrl: uploadedUrl, mime: "image/jpeg" };
    }
  }

  let targetDim = 1024;
  let quality = 0.78;
  for (let i = 0; i < 8; i++) {
    const blob = await renderJpegBlob(img, targetDim, quality);
    const b64 = await blobToBase64NoPrefix(blob);
    if (b64.length <= MAX_FIRESTORE_BASE64) {
      return { imageBase64: b64, mime: "image/jpeg" };
    }
    quality = Math.max(0.35, quality - 0.1);
    targetDim = Math.max(360, Math.round(targetDim * 0.78));
  }
  throw new Error("Image is too large even after compression. Please pick a smaller photo.");
}

/**
 * End-to-End Encrypted photo upload:
 * Encrypts the JPEG bytes on the sender's device before uploading `.enc` to Catbox
 * (or storing encrypted base64 in Firestore fallback if offline/upload unavailable).
 */
export async function uploadEncryptedPhoto(
  file: File,
  chatId: string,
  myUid: string,
  peerDevicePublicKeys: Record<string, Record<string, string>>
): Promise<{ imageUrl?: string; imageBase64?: string; mime: string } & EncryptedUploadMeta> {
  if (!file.type.startsWith("image/")) {
    throw new Error("Please select an image file.");
  }
  const img = await loadImageElement(file);
  const cloudBlob = await renderJpegBlob(img, MAX_CLOUD_DIM, 0.84);
  const plainBytes = new Uint8Array(await cloudBlob.arrayBuffer());

  const cek = generateContentKey();
  const encKeys = await wrapContentKeyForDevices(chatId, cek, myUid, peerDevicePublicKeys);
  const cipherBytes = await encryptMediaBytes(plainBytes, cek);
  const safeName = (file.name || "photo.jpg").slice(0, 120);

  if (desktopBridge.isDesktop) {
    const uploadedUrl = await desktopBridge.uploadToCatbox(
      cipherBytes,
      `klyro_${Date.now()}.enc`,
      "application/octet-stream"
    );
    if (uploadedUrl && uploadedUrl.startsWith("https://")) {
      return {
        imageUrl: uploadedUrl,
        mime: "application/octet-stream",
        isEncrypted: true,
        encVersion: ENC_VERSION,
        encMime: "image/jpeg",
        encFileName: safeName,
        encSize: plainBytes.byteLength,
        encKeys
      };
    }
  }

  // Encrypted Firestore base64 fallback (still 100% encrypted before leaving device)
  let targetDim = 960;
  let quality = 0.76;
  for (let i = 0; i < 8; i++) {
    const blob = await renderJpegBlob(img, targetDim, quality);
    const pt = new Uint8Array(await blob.arrayBuffer());
    const ct = await encryptMediaBytes(pt, cek);
    const b64 = uint8ToBase64(ct);
    if (b64.length <= 560_000) {
      return {
        imageBase64: b64,
        mime: "application/octet-stream",
        isEncrypted: true,
        encVersion: ENC_VERSION,
        encMime: "image/jpeg",
        encFileName: safeName,
        encSize: pt.byteLength,
        encKeys
      };
    }
    quality = Math.max(0.32, quality - 0.1);
    targetDim = Math.max(320, Math.round(targetDim * 0.78));
  }
  throw new Error("Photo is too large to encrypt and send.");
}

/**
 * High-resolution profile avatar upload (800x800 q86 Catbox URL for crisp fullscreen zoom,
 * sharp 380x380 Firestore data-URL fallback).
 */
export async function compressAvatarDataUrl(file: File): Promise<string> {
  if (!file.type.startsWith("image/")) {
    throw new Error("Please select an image file.");
  }
  const img = await loadImageElement(file);

  if (desktopBridge.isDesktop) {
    try {
      const hdBlob = await renderJpegBlob(img, 800, 0.86);
      const hdBytes = new Uint8Array(await hdBlob.arrayBuffer());
      const hdUrl = await desktopBridge.uploadToCatbox(
        hdBytes,
        `klyro_avatar_${Date.now()}.jpg`,
        "image/jpeg"
      );
      if (hdUrl && hdUrl.startsWith("https://") && hdUrl.length <= 500) {
        return hdUrl;
      }
    } catch {
      // Fall back to sharp compressed data URL below
    }
  }

  const dims = [380, 320, 260, 220];
  for (const dim of dims) {
    let quality = 0.82;
    for (let i = 0; i < 4; i++) {
      const blob = await renderJpegBlob(img, dim, quality);
      const b64 = await blobToBase64NoPrefix(blob);
      const dataUrl = `data:image/jpeg;base64,${b64}`;
      if (dataUrl.length <= MAX_AVATAR_DATA_URL) return dataUrl;
      quality = Math.max(0.42, quality - 0.12);
    }
  }
  throw new Error("Profile photo is too large. Please pick a simpler image.");
}

export async function uploadChatVideo(
  file: File
): Promise<{ videoUrl: string; videoMime: string; videoDurationMs: number }> {
  const mime = SUPPORTED_VIDEO_MIMES.has(file.type.toLowerCase())
    ? file.type.toLowerCase()
    : file.type.startsWith("video/")
      ? "video/mp4"
      : "";
  if (!mime) {
    throw new Error("Please select an MP4, WebM, MOV, or 3GP video.");
  }
  if (file.size <= 0) throw new Error("Selected video file is empty.");
  if (file.size > MAX_VIDEO_BYTES) {
    throw new Error("Video is larger than 25 MB. Please trim or pick a smaller clip.");
  }
  if (!desktopBridge.isDesktop) {
    throw new Error("Video upload works inside the KLYRO Desktop app (.exe) to avoid browser CORS limits.");
  }
  const [durationMs, buffer] = await Promise.all([readVideoDurationMs(file), file.arrayBuffer()]);
  const uploadedUrl = await desktopBridge.uploadToCatbox(
    new Uint8Array(buffer),
    file.name || "klyro_video.mp4",
    mime
  );
  if (!uploadedUrl || !uploadedUrl.startsWith("https://")) {
    throw new Error("Video upload failed. Check your connection or try a smaller clip.");
  }
  return { videoUrl: uploadedUrl, videoMime: mime, videoDurationMs: durationMs };
}

/**
 * End-to-End Encrypted video upload.
 */
export async function uploadEncryptedVideo(
  file: File,
  chatId: string,
  myUid: string,
  peerDevicePublicKeys: Record<string, Record<string, string>>
): Promise<{ videoUrl: string; videoMime: string; videoDurationMs: number } & EncryptedUploadMeta> {
  const mime = SUPPORTED_VIDEO_MIMES.has(file.type.toLowerCase())
    ? file.type.toLowerCase()
    : file.type.startsWith("video/")
      ? "video/mp4"
      : "";
  if (!mime) {
    throw new Error("Please select an MP4, WebM, MOV, or 3GP video.");
  }
  if (file.size <= 0) throw new Error("Selected video file is empty.");
  if (file.size > MAX_VIDEO_BYTES) {
    throw new Error("Video is larger than 25 MB. Please trim or pick a smaller clip.");
  }
  if (!desktopBridge.isDesktop) {
    throw new Error("Encrypted video upload works inside the KLYRO Desktop app (.exe).");
  }

  const [durationMs, buffer] = await Promise.all([readVideoDurationMs(file), file.arrayBuffer()]);
  const plainBytes = new Uint8Array(buffer);
  const cek = generateContentKey();
  const encKeys = await wrapContentKeyForDevices(chatId, cek, myUid, peerDevicePublicKeys);
  const cipherBytes = await encryptMediaBytes(plainBytes, cek);

  const uploadedUrl = await desktopBridge.uploadToCatbox(
    cipherBytes,
    `klyro_vid_${Date.now()}.enc`,
    "application/octet-stream"
  );
  if (!uploadedUrl || !uploadedUrl.startsWith("https://")) {
    throw new Error("Encrypted video upload failed. Check your connection or try a smaller clip.");
  }
  return {
    videoUrl: uploadedUrl,
    videoMime: "application/octet-stream",
    videoDurationMs: durationMs,
    isEncrypted: true,
    encVersion: ENC_VERSION,
    encMime: mime,
    encFileName: (file.name || "video.mp4").slice(0, 120),
    encSize: plainBytes.byteLength,
    encKeys
  };
}

/**
 * End-to-End Encrypted voice note encryption (encrypts raw bytes before saving in Firestore).
 */
export async function encryptVoiceBase64(
  plainAudioBase64: string,
  plainMime: string,
  chatId: string,
  myUid: string,
  peerDevicePublicKeys: Record<string, Record<string, string>>
): Promise<{ audioBase64: string } & EncryptedUploadMeta> {
  const clean = plainAudioBase64.includes(",") ? plainAudioBase64.split(",")[1] : plainAudioBase64;
  const bin = atob(clean.trim());
  const plainBytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) plainBytes[i] = bin.charCodeAt(i);

  const cek = generateContentKey();
  const encKeys = await wrapContentKeyForDevices(chatId, cek, myUid, peerDevicePublicKeys);
  const cipherBytes = await encryptMediaBytes(plainBytes, cek);

  return {
    audioBase64: uint8ToBase64(cipherBytes),
    isEncrypted: true,
    encVersion: ENC_VERSION,
    encMime: plainMime || "audio/mp4",
    encFileName: `voice_${Date.now()}.m4a`,
    encSize: plainBytes.byteLength,
    encKeys
  };
}

/**
 * End-to-End Encrypted arbitrary file attachment upload (PDF, ZIP, docs, etc. up to 25 MB).
 */
export async function uploadEncryptedFile(
  file: File,
  chatId: string,
  myUid: string,
  peerDevicePublicKeys: Record<string, Record<string, string>>
): Promise<{ fileUrl: string; fileName: string; fileMime: string; fileSize: number } & EncryptedUploadMeta> {
  if (file.size <= 0) throw new Error("Selected file is empty.");
  if (file.size > MAX_FILE_BYTES) {
    throw new Error("File is larger than 25 MB. Please choose a smaller file.");
  }
  if (!desktopBridge.isDesktop) {
    throw new Error("Encrypted file upload works inside the KLYRO Desktop app (.exe).");
  }
  const plainBytes = new Uint8Array(await file.arrayBuffer());
  const cek = generateContentKey();
  const encKeys = await wrapContentKeyForDevices(chatId, cek, myUid, peerDevicePublicKeys);
  const cipherBytes = await encryptMediaBytes(plainBytes, cek);

  const uploadedUrl = await desktopBridge.uploadToCatbox(
    cipherBytes,
    `klyro_file_${Date.now()}.enc`,
    "application/octet-stream"
  );
  if (!uploadedUrl || !uploadedUrl.startsWith("https://")) {
    throw new Error("Encrypted file upload failed. Check your connection and retry.");
  }
  const safeName = (file.name || "attachment").slice(0, 120);
  const safeMime = (file.type || "application/octet-stream").slice(0, 80);
  return {
    fileUrl: uploadedUrl,
    fileName: safeName,
    fileMime: "application/octet-stream",
    fileSize: plainBytes.byteLength,
    isEncrypted: true,
    encVersion: ENC_VERSION,
    encMime: safeMime,
    encFileName: safeName,
    encSize: plainBytes.byteLength,
    encKeys
  };
}
