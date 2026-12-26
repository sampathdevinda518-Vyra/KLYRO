import React, { useEffect, useMemo, useRef, useState } from "react";
import { MatLock, MatPause, MatPlayArrow } from "./MaterialIcons";
import { base64ToAudioObjectUrl } from "../services/voiceService";
import { fetchAndDecryptObjectUrl, type WrappedKeyEntry } from "../services/mediaCrypto";
import { formatDuration } from "../types";

interface VoicePlayerProps {
  messageId?: string;
  chatId?: string;
  myUid?: string;
  audioBase64: string;
  durationMs: number;
  waveform: number[];
  isMine: boolean;
  isEncrypted?: boolean;
  encMime?: string;
  encKeys?: Record<string, WrappedKeyEntry>;
}

export const VoicePlayer: React.FC<VoicePlayerProps> = ({
  messageId,
  chatId,
  myUid,
  audioBase64,
  durationMs,
  waveform,
  isMine,
  isEncrypted = false,
  encMime,
  encKeys
}) => {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [playing, setPlaying] = useState(false);
  const [decrypting, setDecrypting] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  const [totalMs, setTotalMs] = useState(Math.max(0, durationMs));
  const [error, setError] = useState<string | null>(null);

  const bars = useMemo(() => {
    const src = waveform && waveform.length > 0 ? waveform : Array.from({ length: 28 }, () => 0.35);
    return src.slice(0, 32);
  }, [waveform]);

  useEffect(() => {
    let active = true;
    let localUrlToRevoke: string | null = null;

    if (isEncrypted && chatId && myUid) {
      setDecrypting(true);
      setError(null);
      fetchAndDecryptObjectUrl(
        `voice_${chatId}_${messageId || audioBase64.slice(0, 24)}`,
        audioBase64,
        chatId,
        myUid,
        encKeys,
        encMime || "audio/mp4"
      )
        .then((url) => {
          if (!active) return;
          if (!url) {
            setError("Encrypted on another device");
          } else {
            setObjectUrl(url);
            setError(null);
          }
        })
        .catch(() => {
          if (active) setError("Could not decrypt audio");
        })
        .finally(() => {
          if (active) setDecrypting(false);
        });
    } else {
      try {
        const url = base64ToAudioObjectUrl(audioBase64);
        localUrlToRevoke = url;
        setObjectUrl(url);
        setError(null);
      } catch {
        setError("Audio unavailable");
      }
    }

    return () => {
      active = false;
      if (localUrlToRevoke) URL.revokeObjectURL(localUrlToRevoke);
    };
  }, [audioBase64, isEncrypted, chatId, myUid, messageId, encMime, encKeys]);

  const toggle = async () => {
    const el = audioRef.current;
    if (!el || !objectUrl) return;
    try {
      if (playing) {
        el.pause();
        setPlaying(false);
      } else {
        await el.play();
        setPlaying(true);
      }
    } catch {
      setError("Format unsupported");
      setPlaying(false);
    }
  };

  const progress = totalMs > 0 ? Math.min(1, positionMs / totalMs) : 0;

  return (
    <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 210 }}>
      {objectUrl && (
        <audio
          ref={audioRef}
          src={objectUrl}
          preload="metadata"
          onLoadedMetadata={(e) => {
            const d = e.currentTarget.duration;
            if (Number.isFinite(d) && d > 0) setTotalMs(Math.round(d * 1000));
          }}
          onTimeUpdate={(e) => setPositionMs(Math.round(e.currentTarget.currentTime * 1000))}
          onEnded={() => {
            setPlaying(false);
            setPositionMs(0);
          }}
          onError={() => {
            setPlaying(false);
            setError("Audio codec unavailable");
          }}
        />
      )}
      <button
        type="button"
        onClick={toggle}
        disabled={decrypting || !objectUrl}
        aria-label={playing ? "Pause voice note" : "Play voice note"}
        style={{
          width: 34,
          height: 34,
          borderRadius: "50%",
          border: "none",
          cursor: decrypting || !objectUrl ? "default" : "pointer",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          flexShrink: 0,
          background: isMine ? "rgba(255,255,255,0.22)" : "rgba(239,68,68,0.22)",
          color: "#fff"
        }}
      >
        {decrypting ? (
          <MatLock size={15} />
        ) : playing ? (
          <MatPause size={18} />
        ) : (
          <MatPlayArrow size={20} />
        )}
      </button>

      <div style={{ flex: 1, display: "flex", flexDirection: "column", gap: 4 }}>
        <div
          style={{ display: "flex", alignItems: "center", gap: 2, height: 26, cursor: "pointer" }}
          onClick={(e) => {
            const el = audioRef.current;
            if (!el || !totalMs) return;
            const rect = e.currentTarget.getBoundingClientRect();
            const frac = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width));
            el.currentTime = (totalMs * frac) / 1000;
            setPositionMs(Math.round(totalMs * frac));
          }}
        >
          {bars.map((amp, i) => {
            const filled = i / bars.length <= progress;
            return (
              <span
                key={i}
                style={{
                  flex: 1,
                  minWidth: 2,
                  height: `${Math.round(Math.max(18, Math.min(100, amp * 100)))}%`,
                  borderRadius: 99,
                  background: filled
                    ? "#fff"
                    : isMine
                    ? "rgba(255,255,255,0.34)"
                    : "rgba(239,68,68,0.45)"
                }}
              />
            );
          })}
        </div>
        <div style={{ fontSize: 11, color: isMine ? "rgba(255,255,255,0.8)" : "#a1a1aa" }}>
          {decrypting
            ? "Decrypting…"
            : error
            ? error
            : `${formatDuration(playing || positionMs > 0 ? positionMs : totalMs)}`}
        </div>
      </div>
    </div>
  );
};
