import React, { useEffect, useMemo, useRef, useState } from "react";
import { Pause, Play } from "lucide-react";
import { base64ToAudioObjectUrl } from "../services/voiceService";
import { formatDuration } from "../types";

interface VoicePlayerProps {
  audioBase64: string;
  durationMs: number;
  waveform: number[];
  isMine: boolean;
}

export const VoicePlayer: React.FC<VoicePlayerProps> = ({
  audioBase64,
  durationMs,
  waveform,
  isMine
}) => {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [playing, setPlaying] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  const [totalMs, setTotalMs] = useState(Math.max(0, durationMs));
  const [error, setError] = useState<string | null>(null);

  const bars = useMemo(() => {
    const src = waveform && waveform.length > 0 ? waveform : Array.from({ length: 28 }, () => 0.35);
    return src.slice(0, 32);
  }, [waveform]);

  useEffect(() => {
    try {
      const url = base64ToAudioObjectUrl(audioBase64);
      setObjectUrl(url);
      setError(null);
      return () => {
        URL.revokeObjectURL(url);
      };
    } catch {
      setError("Audio unavailable");
      return undefined;
    }
  }, [audioBase64]);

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
        aria-label={playing ? "Pause voice note" : "Play voice note"}
        style={{
          width: 34,
          height: 34,
          borderRadius: "50%",
          border: "none",
          cursor: "pointer",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          flexShrink: 0,
          background: isMine ? "rgba(255,255,255,0.22)" : "rgba(239,68,68,0.22)",
          color: "#fff"
        }}
      >
        {playing ? <Pause size={16} /> : <Play size={16} style={{ marginLeft: 1 }} />}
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
          {error ? error : `${formatDuration(playing || positionMs > 0 ? positionMs : totalMs)}`}
        </div>
      </div>
    </div>
  );
};
