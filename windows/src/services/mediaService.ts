import { desktopBridge } from "./desktopBridge";

const MAX_CLOUD_DIM = 1600;
const MAX_FIRESTORE_BASE64 = 420_000;
const MAX_AVATAR_DATA_URL = 78_000;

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

export async function uploadChatPhoto(
  file: File
): Promise<{ imageUrl?: string; imageBase64?: string; mime: string }> {
  if (!file.type.startsWith("image/")) {
    throw new Error("Please select an image file.");
  }
  const img = await loadImageElement(file);

  // 1) Compress for Catbox free anonymous HTTPS cloud upload (matches Android)
  const cloudBlob = await renderJpegBlob(img, MAX_CLOUD_DIM, 0.82);
  const bytes = new Uint8Array(await cloudBlob.arrayBuffer());

  if (desktopBridge.isDesktop) {
    const uploadedUrl = await desktopBridge.uploadToCatbox(
      bytes,
      file.name || "wyze_photo.jpg",
      "image/jpeg"
    );
    if (uploadedUrl && uploadedUrl.startsWith("https://")) {
      return { imageUrl: uploadedUrl, mime: "image/jpeg" };
    }
  }

  // 2) Seamless zero-fee fallback: tightly compressed JPEG stored in Firestore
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

export async function compressAvatarDataUrl(file: File): Promise<string> {
  if (!file.type.startsWith("image/")) {
    throw new Error("Please select an image file.");
  }
  const img = await loadImageElement(file);
  let quality = 0.74;
  for (let i = 0; i < 5; i++) {
    const blob = await renderJpegBlob(img, 200, quality);
    const b64 = await blobToBase64NoPrefix(blob);
    const dataUrl = `data:image/jpeg;base64,${b64}`;
    if (dataUrl.length <= MAX_AVATAR_DATA_URL) return dataUrl;
    quality = Math.max(0.35, quality - 0.12);
  }
  throw new Error("Profile photo is too large. Please pick a simpler image.");
}

const MAX_VIDEO_BYTES = 30 * 1024 * 1024; // 30 MB
const SUPPORTED_VIDEO_MIMES = new Set(["video/mp4", "video/webm", "video/quicktime", "video/3gpp"]);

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
  if (file.size <= 0) {
    throw new Error("Selected video file is empty.");
  }
  if (file.size > MAX_VIDEO_BYTES) {
    throw new Error("Video is larger than 30 MB. Please trim or pick a smaller clip.");
  }
  if (!desktopBridge.isDesktop) {
    throw new Error("Free video upload works inside the KLYRO Desktop app (.exe) to avoid browser CORS limits.");
  }

  const [durationMs, buffer] = await Promise.all([
    readVideoDurationMs(file),
    file.arrayBuffer()
  ]);

  const uploadedUrl = await desktopBridge.uploadToCatbox(
    new Uint8Array(buffer),
    file.name || "wyze_video.mp4",
    mime
  );
  if (!uploadedUrl || !uploadedUrl.startsWith("https://")) {
    throw new Error("Video upload failed. Check your connection or try a smaller clip.");
  }
  return {
    videoUrl: uploadedUrl,
    videoMime: mime,
    videoDurationMs: durationMs
  };
}
