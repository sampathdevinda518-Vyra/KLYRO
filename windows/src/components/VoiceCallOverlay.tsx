import React, { useEffect, useRef, useState } from "react";
import {
  MatCall,
  MatCallEnd,
  MatClose,
  MatGroups,
  MatMic,
  MatMicOff,
  MatMinimize,
  MatOpenInFull,
  MatPersonAdd
} from "./MaterialIcons";
import { Avatar } from "./Avatar";
import { desktopBridge } from "../services/desktopBridge";
import type { CallUiState } from "../services/voiceCallService";
import type { GroupCallParticipant, GroupCallUiState } from "../services/groupCallService";

interface VoiceCallOverlayProps {
  call: CallUiState;
  groupCall?: GroupCallUiState;
  availablePeople?: GroupCallParticipant[];
  onAccept: () => void;
  onDecline: () => void;
  onEnd: () => void;
  onToggleMute: () => void;
  onAcceptGroup?: () => void;
  onDeclineGroup?: () => void;
  onLeaveGroup?: () => void;
  onToggleGroupMute?: () => void;
  onAddParticipant?: (person: GroupCallParticipant) => void;
}

function formatCallTimer(totalSec: number): string {
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

export const VoiceCallOverlay: React.FC<VoiceCallOverlayProps> = ({
  call,
  groupCall,
  availablePeople = [],
  onAccept,
  onDecline,
  onEnd,
  onToggleMute,
  onAcceptGroup,
  onDeclineGroup,
  onLeaveGroup,
  onToggleGroupMute,
  onAddParticipant
}) => {
  const isGroupActive = Boolean(groupCall && groupCall.phase !== "idle");
  const isOneToOneActive = call.phase !== "idle";
  const [minimized, setMinimized] = useState(false);
  const [showAddPicker, setShowAddPicker] = useState(false);
  const [pillPos, setPillPos] = useState<{ x: number; y: number } | null>(null);
  const dragStateRef = useRef<{
    pointerId: number;
    startX: number;
    startY: number;
    origX: number;
    origY: number;
    moved: boolean;
  } | null>(null);

  const activeCallKey = isGroupActive ? groupCall?.callId : call.callId;
  useEffect(() => {
    setMinimized(false);
    setShowAddPicker(false);
    setPillPos(null);
  }, [activeCallKey]);

  if (!isOneToOneActive && !isGroupActive) return null;

  const phase = isGroupActive ? groupCall!.phase : call.phase;

  // On Windows desktop, incoming calls ALWAYS pop up in the external native always-on-top window
  // (never inside the main app window). Once answered, the call UI appears inside the app.
  if (phase === "incoming" && desktopBridge.isDesktop) {
    return null;
  }

  const isMuted = isGroupActive ? groupCall!.isMuted : call.isMuted;
  const durationSec = isGroupActive ? groupCall!.durationSec : call.durationSec;
  const endReason = isGroupActive ? groupCall!.endReason : call.endReason;

  const title = isGroupActive
    ? groupCall!.groupName || "Group Voice Call"
    : call.peerDisplayName;
  const subtitle = isGroupActive
    ? `${groupCall!.activeUids.length} joined · ${groupCall!.participantUids.length} total`
    : `@${call.peerUsername}`;
  const initials = isGroupActive
    ? (groupCall!.groupName || "GC").slice(0, 2).toUpperCase()
    : call.peerInitials;
  const photoUrl = isGroupActive ? groupCall!.groupPhotoUrl : call.peerPhotoUrl;

  const statusText = (() => {
    switch (phase) {
      case "outgoing":
        return "Calling…";
      case "incoming":
        return isGroupActive ? "Incoming group voice call" : "Incoming voice call";
      case "connecting":
        return "Connecting audio…";
      case "connected":
        return `Voice call · ${formatCallTimer(durationSec)}`;
      case "ended":
        return endReason || "Call ended";
      default:
        return "";
    }
  })();

  const ringClass =
    phase === "connected" ? "connected" : phase === "ended" ? "ended" : "ringing";

  const handleAccept = () => {
    if (isGroupActive) onAcceptGroup?.();
    else onAccept();
  };
  const handleDecline = () => {
    if (isGroupActive) onDeclineGroup?.();
    else onDecline();
  };
  const handleEnd = () => {
    if (isGroupActive) onLeaveGroup?.();
    else onEnd();
  };
  const handleToggleMute = () => {
    if (isGroupActive) onToggleGroupMute?.();
    else onToggleMute();
  };

  const currentMemberUids = new Set(
    isGroupActive ? groupCall!.participantUids : [call.peerUid]
  );
  const invitable = availablePeople.filter((p) => p.uid && !currentMemberUids.has(p.uid));

  const onPillPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if ((e.target as HTMLElement).closest("button")) return;
    const rect = e.currentTarget.getBoundingClientRect();
    e.currentTarget.setPointerCapture(e.pointerId);
    dragStateRef.current = {
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      origX: rect.left,
      origY: rect.top,
      moved: false
    };
  };

  const onPillPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const d = dragStateRef.current;
    if (!d || d.pointerId !== e.pointerId) return;
    const dx = e.clientX - d.startX;
    const dy = e.clientY - d.startY;
    if (Math.abs(dx) > 4 || Math.abs(dy) > 4) d.moved = true;
    const rect = e.currentTarget.getBoundingClientRect();
    const maxX = Math.max(8, window.innerWidth - rect.width - 8);
    const maxY = Math.max(8, window.innerHeight - rect.height - 8);
    const nextX = Math.min(maxX, Math.max(8, d.origX + dx));
    const nextY = Math.min(maxY, Math.max(8, d.origY + dy));
    setPillPos({ x: nextX, y: nextY });
  };

  const onPillPointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    const d = dragStateRef.current;
    if (!d || d.pointerId !== e.pointerId) return;
    dragStateRef.current = null;
    if (e.currentTarget.hasPointerCapture(e.pointerId)) {
      e.currentTarget.releasePointerCapture(e.pointerId);
    }
    if (!d.moved && !(e.target as HTMLElement).closest("button")) {
      setMinimized(false);
    }
  };

  // Draggable minimized floating bar so user can move it anywhere & chat freely during a call
  if (minimized && phase !== "ended") {
    return (
      <div
        role="region"
        aria-label="Active voice call bar"
        onPointerDown={onPillPointerDown}
        onPointerMove={onPillPointerMove}
        onPointerUp={onPillPointerUp}
        style={{
          position: "fixed",
          ...(pillPos
            ? { left: pillPos.x, top: pillPos.y }
            : { top: 14, right: 18 }),
          zIndex: 1200,
          display: "flex",
          alignItems: "center",
          gap: 10,
          padding: "8px 10px 8px 12px",
          borderRadius: 999,
          background: "linear-gradient(135deg, rgba(28,8,11,0.96), rgba(14,14,18,0.96))",
          border: `1px solid ${phase === "connected" ? "rgba(34,197,94,0.65)" : "rgba(229,14,21,0.65)"}`,
          boxShadow: "0 12px 32px rgba(0,0,0,0.6)",
          backdropFilter: "blur(14px)",
          color: "#F4F4F5",
          maxWidth: 390,
          cursor: "grab",
          userSelect: "none",
          touchAction: "none"
        }}
      >
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 10,
            minWidth: 0
          }}
        >
          <Avatar initials={initials} photoUrl={photoUrl} size={34} accent />
          <div style={{ minWidth: 0 }}>
            <div
              style={{
                fontSize: 13,
                fontWeight: 700,
                whiteSpace: "nowrap",
                overflow: "hidden",
                textOverflow: "ellipsis",
                maxWidth: 145
              }}
            >
              {title}
            </div>
            <div
              style={{
                fontSize: 11,
                color: phase === "connected" ? "#4ADE80" : "#FCA5A5"
              }}
            >
              {statusText}
            </div>
          </div>
        </div>
        {phase === "incoming" ? (
          <button
            type="button"
            className="voice-call-btn accept"
            style={{ width: 34, height: 34 }}
            onClick={handleAccept}
            title="Accept"
          >
            <MatCall size={17} />
          </button>
        ) : (
          <button
            type="button"
            className={`voice-call-btn mute ${isMuted ? "active" : ""}`}
            style={{ width: 34, height: 34 }}
            onClick={handleToggleMute}
            title={isMuted ? "Unmute" : "Mute"}
          >
            {isMuted ? <MatMicOff size={16} /> : <MatMic size={16} />}
          </button>
        )}
        <button
          type="button"
          className="voice-call-btn decline"
          style={{ width: 34, height: 34 }}
          onClick={phase === "incoming" ? handleDecline : handleEnd}
          title={phase === "incoming" ? "Decline" : "End call"}
        >
          <MatCallEnd size={17} />
        </button>
        <button
          type="button"
          onClick={() => setMinimized(false)}
          title="Expand call"
          style={{
            background: "transparent",
            border: "none",
            color: "#D4D4D8",
            cursor: "pointer",
            display: "grid",
            placeItems: "center",
            padding: 4
          }}
        >
          <MatOpenInFull size={17} />
        </button>
      </div>
    );
  }

  return (
    <div className="voice-call-backdrop" role="dialog" aria-modal="true" aria-label="Voice call">
      <div className="voice-call-card" style={{ position: "relative" }}>
        {phase !== "ended" && (
          <button
            type="button"
            onClick={() => setMinimized(true)}
            title="Minimize to chat"
            aria-label="Minimize call to chat"
            style={{
              position: "absolute",
              top: 14,
              left: 14,
              display: "inline-flex",
              alignItems: "center",
              gap: 6,
              padding: "6px 12px",
              borderRadius: 999,
              border: "1px solid rgba(255,255,255,0.14)",
              background: "rgba(255,255,255,0.08)",
              color: "#F4F4F5",
              fontSize: 12,
              fontWeight: 600,
              cursor: "pointer"
            }}
          >
            <MatMinimize size={15} />
            Chat
          </button>
        )}

        <div className="voice-call-badge" style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
          {isGroupActive && <MatGroups size={14} />}
          {isGroupActive ? "GROUP VOICE" : "AUDIO ONLY"}
        </div>

        <div className={`voice-call-avatar-ring ${ringClass}`}>
          <Avatar initials={initials} photoUrl={photoUrl} size={96} accent={false} />
        </div>

        <div style={{ textAlign: "center" }}>
          <h2 className="voice-call-name">{title}</h2>
          <div className="voice-call-handle">{subtitle}</div>
          <div className={`voice-call-status ${ringClass}`}>{statusText}</div>
        </div>

        {isGroupActive && groupCall!.participantUids.length > 0 && (
          <div
            style={{
              display: "flex",
              flexWrap: "wrap",
              justifyContent: "center",
              gap: 6,
              maxWidth: 320
            }}
          >
            {groupCall!.participantUids.map((uid) => {
              const active = groupCall!.activeUids.includes(uid);
              return (
                <div
                  key={uid}
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: 6,
                    padding: "4px 10px 4px 5px",
                    borderRadius: 999,
                    background: active ? "rgba(34,197,94,0.14)" : "rgba(255,255,255,0.06)",
                    border: `1px solid ${active ? "rgba(34,197,94,0.45)" : "rgba(255,255,255,0.1)"}`,
                    fontSize: 11.5,
                    color: active ? "#86EFAC" : "#A1A1AA"
                  }}
                >
                  <Avatar
                    initials={groupCall!.memberInitials[uid] || "?"}
                    photoUrl={groupCall!.memberPhotos[uid]}
                    size={22}
                  />
                  <span>{groupCall!.memberNames[uid] || "Member"}</span>
                </div>
              );
            })}
          </div>
        )}

        {showAddPicker && onAddParticipant && (
          <div
            style={{
              width: "100%",
              maxWidth: 320,
              maxHeight: 190,
              overflowY: "auto",
              background: "rgba(18,18,22,0.96)",
              border: "1px solid rgba(255,255,255,0.14)",
              borderRadius: 14,
              padding: 10,
              display: "flex",
              flexDirection: "column",
              gap: 6
            }}
          >
            <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", paddingBottom: 4 }}>
              <span style={{ fontSize: 12, fontWeight: 700, color: "#F4F4F5" }}>Add people to call</span>
              <button
                type="button"
                onClick={() => setShowAddPicker(false)}
                style={{ background: "transparent", border: "none", color: "#A1A1AA", cursor: "pointer" }}
              >
                <MatClose size={16} />
              </button>
            </div>
            {invitable.length === 0 ? (
              <div style={{ fontSize: 12, color: "#A1A1AA", textAlign: "center", padding: 10 }}>
                No more contacts to add.
              </div>
            ) : (
              invitable.map((p) => (
                <button
                  key={p.uid}
                  type="button"
                  onClick={() => {
                    onAddParticipant(p);
                    setShowAddPicker(false);
                  }}
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: 10,
                    width: "100%",
                    padding: "7px 9px",
                    borderRadius: 10,
                    border: "1px solid rgba(255,255,255,0.08)",
                    background: "rgba(255,255,255,0.04)",
                    color: "#F4F4F5",
                    cursor: "pointer",
                    textAlign: "left"
                  }}
                >
                  <Avatar initials={p.initials} photoUrl={p.photoUrl} size={30} />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ fontSize: 13, fontWeight: 600 }}>{p.displayName}</div>
                    <div style={{ fontSize: 11, color: "#FCA5A5" }}>@{p.username}</div>
                  </div>
                  <MatPersonAdd size={16} />
                </button>
              ))
            )}
          </div>
        )}

        <div className="voice-call-actions">
          {phase === "incoming" ? (
            <>
              <button
                type="button"
                className="voice-call-btn decline"
                onClick={handleDecline}
                aria-label="Decline call"
                title="Decline"
              >
                <MatCallEnd size={24} />
              </button>
              <button
                type="button"
                className="voice-call-btn accept"
                onClick={handleAccept}
                aria-label="Accept voice call"
                title="Accept"
              >
                <MatCall size={24} />
              </button>
            </>
          ) : phase === "ended" ? null : (
            <>
              <button
                type="button"
                className={`voice-call-btn mute ${isMuted ? "active" : ""}`}
                onClick={handleToggleMute}
                aria-label={isMuted ? "Unmute microphone" : "Mute microphone"}
                title={isMuted ? "Unmute" : "Mute"}
              >
                {isMuted ? <MatMicOff size={22} /> : <MatMic size={22} />}
              </button>
              {onAddParticipant && (
                <button
                  type="button"
                  className="voice-call-btn mute"
                  onClick={() => setShowAddPicker((v) => !v)}
                  aria-label="Add people to call"
                  title="Add people"
                >
                  <MatPersonAdd size={21} />
                </button>
              )}
              <button
                type="button"
                className="voice-call-btn decline"
                onClick={handleEnd}
                aria-label="End voice call"
                title="End call"
              >
                <MatCallEnd size={24} />
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
};
