import React, { useEffect, useState } from "react";
import { MatDownload, MatInsertDriveFile, MatLock } from "./MaterialIcons";
import {
  fetchAndDecryptMediaBytes,
  fetchAndDecryptObjectUrl,
  type WrappedKeyEntry
} from "../services/mediaCrypto";
import { formatFileSize } from "../types";

interface EncryptedPhotoProps {
  messageId: string;
  chatId: string;
  myUid: string;
  source: string;
  isEncrypted?: boolean;
  encMime?: string;
  encKeys?: Record<string, WrappedKeyEntry>;
  onOpenLightbox: (src: string) => void;
}

export const EncryptedPhoto: React.FC<EncryptedPhotoProps> = React.memo(({
  messageId,
  chatId,
  myUid,
  source,
  isEncrypted,
  encMime,
  encKeys,
  onOpenLightbox
}) => {
  const [src, setSrc] = useState<string | null>(isEncrypted ? null : source);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    if (!isEncrypted) {
      setSrc(source);
      setError(null);
      return;
    }
    fetchAndDecryptObjectUrl(
      `img_${chatId}_${messageId}`,
      source,
      chatId,
      myUid,
      encKeys,
      encMime || "image/jpeg"
    )
      .then((url) => {
        if (!active) return;
        if (!url) setError("Encrypted for another device");
        else setSrc(url);
      })
      .catch(() => {
        if (active) setError("Could not decrypt photo");
      });
    return () => {
      active = false;
    };
  }, [messageId, chatId, myUid, source, isEncrypted, encMime, encKeys]);

  if (error) {
    return (
      <div className="enc-media-placeholder">
        <MatLock size={16} color="#FCA5A5" />
        <span>{error}</span>
      </div>
    );
  }
  if (!src) {
    return (
      <div className="enc-media-placeholder">
        <MatLock size={16} />
        <span>Decrypting photo…</span>
      </div>
    );
  }
  return (
    <img
      src={src}
      alt="Shared photo"
      loading="lazy"
      decoding="async"
      className="msg-photo"
      onClick={() => onOpenLightbox(src)}
    />
  );
});

interface EncryptedVideoProps {
  messageId: string;
  chatId: string;
  myUid: string;
  source: string;
  isEncrypted?: boolean;
  encMime?: string;
  encKeys?: Record<string, WrappedKeyEntry>;
}

export const EncryptedVideo: React.FC<EncryptedVideoProps> = React.memo(({
  messageId,
  chatId,
  myUid,
  source,
  isEncrypted,
  encMime,
  encKeys
}) => {
  const [src, setSrc] = useState<string | null>(isEncrypted ? null : source);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    if (!isEncrypted) {
      setSrc(source);
      setError(null);
      return;
    }
    fetchAndDecryptObjectUrl(
      `vid_${chatId}_${messageId}`,
      source,
      chatId,
      myUid,
      encKeys,
      encMime || "video/mp4"
    )
      .then((url) => {
        if (!active) return;
        if (!url) setError("Encrypted for another device");
        else setSrc(url);
      })
      .catch(() => {
        if (active) setError("Could not decrypt video");
      });
    return () => {
      active = false;
    };
  }, [messageId, chatId, myUid, source, isEncrypted, encMime, encKeys]);

  if (error) {
    return (
      <div className="enc-media-placeholder">
        <MatLock size={16} color="#FCA5A5" />
        <span>{error}</span>
      </div>
    );
  }
  if (!src) {
    return (
      <div className="enc-media-placeholder">
        <MatLock size={16} />
        <span>Decrypting video…</span>
      </div>
    );
  }
  return (
    <video
      src={src}
      controls
      preload="metadata"
      playsInline
      className="msg-video"
    />
  );
});

interface EncryptedFileCardProps {
  messageId: string;
  chatId: string;
  myUid: string;
  fileUrl: string;
  fileName: string;
  fileSize?: number;
  isEncrypted?: boolean;
  encMime?: string;
  encKeys?: Record<string, WrappedKeyEntry>;
  onNotify: (msg: string) => void;
}

export const EncryptedFileCard: React.FC<EncryptedFileCardProps> = React.memo(({
  messageId,
  chatId,
  myUid,
  fileUrl,
  fileName,
  fileSize,
  isEncrypted,
  encMime,
  encKeys,
  onNotify
}) => {
  const [busy, setBusy] = useState(false);

  const handleDownload = async () => {
    if (busy) return;
    setBusy(true);
    try {
      let blobUrl: string;
      let shouldRevoke = false;
      if (isEncrypted) {
        const decrypted = await fetchAndDecryptMediaBytes(
          `file_${chatId}_${messageId}`,
          fileUrl,
          chatId,
          myUid,
          encKeys,
          encMime || "application/octet-stream"
        );
        if (!decrypted) {
          onNotify("This encrypted file cannot be decrypted on this device.");
          return;
        }
        const buf = new Uint8Array(decrypted.bytes.byteLength);
        buf.set(decrypted.bytes);
        blobUrl = URL.createObjectURL(new Blob([buf], { type: decrypted.mime }));
        shouldRevoke = true;
      } else {
        blobUrl = fileUrl;
      }

      const a = document.createElement("a");
      a.href = blobUrl;
      a.download = fileName || "attachment";
      a.target = "_blank";
      a.rel = "noopener noreferrer";
      document.body.appendChild(a);
      a.click();
      a.remove();
      if (shouldRevoke) {
        window.setTimeout(() => URL.revokeObjectURL(blobUrl), 5_000);
      }
    } catch {
      onNotify("Could not download or decrypt file.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="file-msg-card">
      <div
        style={{
          width: 38,
          height: 38,
          borderRadius: 10,
          background: "rgba(239,68,68,0.22)",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          flexShrink: 0
        }}
      >
        <MatInsertDriveFile size={20} color="#FCA5A5" />
      </div>
      <div className="file-msg-info">
        <div className="file-msg-name" title={fileName}>
          {fileName}
        </div>
        <div className="file-msg-sub">
          {isEncrypted && <MatLock size={11} />}
          <span>
            {isEncrypted ? "Encrypted" : "File"}
            {fileSize ? ` · ${formatFileSize(fileSize)}` : ""}
          </span>
        </div>
      </div>
      <button
        type="button"
        className="icon-btn"
        disabled={busy}
        onClick={handleDownload}
        title={isEncrypted ? "Decrypt & download file" : "Download file"}
        aria-label="Download file"
        style={{ width: 34, height: 34, flexShrink: 0 }}
      >
        <MatDownload size={18} />
      </button>
    </div>
  );
});
