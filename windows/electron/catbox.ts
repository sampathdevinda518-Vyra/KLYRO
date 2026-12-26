const CATBOX_ENDPOINT = "https://catbox.moe/user/api.php";
const MAX_UPLOAD_BYTES = 30 * 1024 * 1024; // 30 MB

const ALLOWED_IMAGE_MIMES = new Set(["image/jpeg", "image/png", "image/webp"]);
const ALLOWED_VIDEO_MIMES = new Set(["video/mp4", "video/webm", "video/quicktime", "video/3gpp"]);
const ALLOWED_BINARY_MIMES = new Set(["application/octet-stream"]);

/**
 * Uploads a compressed image, video, or E2EE encrypted binary blob to Catbox anonymous HTTPS hosting
 * from the Electron main process so renderer CORS restrictions never interfere. Returns null on failure.
 */
export async function uploadImageToCatbox(
  bytes: Uint8Array,
  filename = "wyze_media",
  mime = "application/octet-stream"
): Promise<string | null> {
  if (!(bytes instanceof Uint8Array) || bytes.byteLength === 0 || bytes.byteLength > MAX_UPLOAD_BYTES) {
    return null;
  }

  const lowerMime = String(mime || "").toLowerCase().split(";")[0].trim();
  const isVideo = ALLOWED_VIDEO_MIMES.has(lowerMime);
  const isEncryptedBlob = ALLOWED_BINARY_MIMES.has(lowerMime) || filename.toLowerCase().endsWith(".enc");
  const safeMime = isEncryptedBlob
    ? "application/octet-stream"
    : isVideo
      ? lowerMime
      : ALLOWED_IMAGE_MIMES.has(lowerMime)
        ? lowerMime
        : "application/octet-stream";
  const maxBytes = (isVideo || isEncryptedBlob) ? MAX_UPLOAD_BYTES : 10 * 1024 * 1024;
  if (bytes.byteLength > maxBytes) {
    return null;
  }

  const defaultName = isEncryptedBlob ? "klyro_media.enc" : isVideo ? "klyro_video.mp4" : "klyro_photo.jpg";
  const safeName = filename.replace(/[^a-zA-Z0-9._-]/g, "_").slice(0, 64) || defaultName;

  const form = new FormData();
  form.append("reqtype", "fileupload");
  form.append("fileToUpload", new Blob([Buffer.from(bytes)], { type: safeMime }), safeName);

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), isVideo ? 90_000 : 25_000);
  try {
    const res = await fetch(CATBOX_ENDPOINT, {
      method: "POST",
      body: form,
      headers: {
        "User-Agent": "WYZE-Desktop-Chat/1.0"
      },
      signal: controller.signal
    });
    if (!res.ok) return null;
    const text = (await res.text()).trim();
    if (text.startsWith("https://") && text.length <= 500 && !text.includes(" ")) {
      return text;
    }
    return null;
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}
