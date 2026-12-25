import React from "react";
import { Mic, MicOff, Phone, PhoneOff } from "lucide-react";
import { Avatar } from "./Avatar";
import type { CallUiState } from "../services/voiceCallService";

interface VoiceCallOverlayProps {
  call: CallUiState;
  onAccept: () => void;
  onDecline: () => void;
  onEnd: () => void;
  onToggleMute: () => void;
}

function formatCallTimer(totalSec: number): string {
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

export const VoiceCallOverlay: React.FC<VoiceCallOverlayProps> = ({
  call,
  onAccept,
  onDecline,
  onEnd,
  onToggleMute
}) => {
  if (call.phase === "idle") return null;

  const statusText = (() => {
    switch (call.phase) {
      case "outgoing":
        return "Calling…";
      case "incoming":
        return "Incoming voice call";
      case "connecting":
        return "Connecting audio…";
      case "connected":
        return `Voice call · ${formatCallTimer(call.durationSec)}`;
      case "ended":
        return call.endReason || "Call ended";
      default:
        return "";
    }
  })();

  const ringClass =
    call.phase === "connected"
      ? "connected"
      : call.phase === "ended"
        ? "ended"
        : "ringing";

  return (
    <div className="voice-call-backdrop" role="dialog" aria-modal="true" aria-label="Voice call">
      <div className="voice-call-card">
        <div className="voice-call-badge">AUDIO ONLY</div>

        <div className={`voice-call-avatar-ring ${ringClass}`}>
          <Avatar
            initials={call.peerInitials}
            photoUrl={call.peerPhotoUrl}
            size={96}
            accent={false}
          />
        </div>

        <div style={{ textAlign: "center" }}>
          <h2 className="voice-call-name">{call.peerDisplayName}</h2>
          <div className="voice-call-handle">@{call.peerUsername}</div>
          <div className={`voice-call-status ${ringClass}`}>{statusText}</div>
        </div>

        <div className="voice-call-actions">
          {call.phase === "incoming" ? (
            <>
              <button
                type="button"
                className="voice-call-btn decline"
                onClick={onDecline}
                aria-label="Decline call"
                title="Decline"
              >
                <PhoneOff size={24} />
              </button>
              <button
                type="button"
                className="voice-call-btn accept"
                onClick={onAccept}
                aria-label="Accept voice call"
                title="Accept"
              >
                <Phone size={24} />
              </button>
            </>
          ) : call.phase === "ended" ? null : (
            <>
              <button
                type="button"
                className={`voice-call-btn mute ${call.isMuted ? "active" : ""}`}
                onClick={onToggleMute}
                aria-label={call.isMuted ? "Unmute microphone" : "Mute microphone"}
                title={call.isMuted ? "Unmute" : "Mute"}
              >
                {call.isMuted ? <MicOff size={22} /> : <Mic size={22} />}
              </button>
              <button
                type="button"
                className="voice-call-btn decline"
                onClick={onEnd}
                aria-label="End voice call"
                title="End call"
              >
                <PhoneOff size={24} />
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
};
