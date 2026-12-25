"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.uploadImageToCatbox = uploadImageToCatbox;
const CATBOX_ENDPOINT = "https://catbox.moe/user/api.php";
const MAX_UPLOAD_BYTES = 30 * 1024 * 1024; // 30 MB
const ALLOWED_IMAGE_MIMES = new Set(["image/jpeg", "image/png", "image/webp"]);
const ALLOWED_VIDEO_MIMES = new Set(["video/mp4", "video/webm", "video/quicktime", "video/3gpp"]);
/**
 * Uploads a compressed image or video buffer to Catbox anonymous HTTPS hosting from the Electron
 * main process so renderer CORS restrictions never interfere. Returns null on any failure.
 */
async function uploadImageToCatbox(bytes, filename = "wyze_media", mime = "image/jpeg") {
    if (!(bytes instanceof Uint8Array) || bytes.byteLength === 0 || bytes.byteLength > MAX_UPLOAD_BYTES) {
        return null;
    }
    const lowerMime = String(mime || "").toLowerCase();
    const isVideo = ALLOWED_VIDEO_MIMES.has(lowerMime);
    const safeMime = isVideo
        ? lowerMime
        : ALLOWED_IMAGE_MIMES.has(lowerMime)
            ? lowerMime
            : "image/jpeg";
    const maxBytes = isVideo ? MAX_UPLOAD_BYTES : 10 * 1024 * 1024;
    if (bytes.byteLength > maxBytes) {
        return null;
    }
    const defaultName = isVideo ? "wyze_video.mp4" : "wyze_photo.jpg";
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
        if (!res.ok)
            return null;
        const text = (await res.text()).trim();
        if (text.startsWith("https://") && text.length <= 500 && !text.includes(" ")) {
            return text;
        }
        return null;
    }
    catch {
        return null;
    }
    finally {
        clearTimeout(timer);
    }
}
