import React from "react";

interface AvatarProps {
  initials: string;
  photoUrl?: string;
  size?: number;
  accent?: boolean;
  showOnlineDot?: boolean;
  isOnline?: boolean;
}

export const Avatar: React.FC<AvatarProps> = React.memo(({
  initials,
  photoUrl,
  size = 44,
  accent = true,
  showOnlineDot = false,
  isOnline = false
}) => {
  const safePhoto =
    photoUrl && (photoUrl.startsWith("data:image/") || photoUrl.startsWith("https://"))
      ? photoUrl
      : undefined;

  const dotSize = Math.max(10, Math.min(14, Math.round(size * 0.27)));

  return (
    <div style={{ position: "relative", width: size, height: size, flexShrink: 0 }}>
      <div
        style={{
          width: size,
          height: size,
          borderRadius: "50%",
          overflow: "hidden",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          fontWeight: 700,
          fontSize: Math.round(size * 0.34),
          color: "#F4F4F5",
          border: `1px solid ${accent ? "rgba(220,38,38,0.75)" : "rgba(239,68,68,0.22)"}`,
          background: accent
            ? "linear-gradient(135deg, rgba(239,68,68,0.88), rgba(63,18,20,0.95))"
            : "linear-gradient(135deg, #222226, rgba(63,18,20,0.65))"
        }}
      >
        {safePhoto ? (
          <img
            src={safePhoto}
            alt="Profile avatar"
            loading="lazy"
            decoding="async"
            style={{ width: "100%", height: "100%", objectFit: "cover" }}
          />
        ) : (
          <span>{(initials || "KL").slice(0, 2).toUpperCase()}</span>
        )}
      </div>
      {showOnlineDot && (
        <span
          title={isOnline ? "Online" : "Offline"}
          style={{
            position: "absolute",
            right: 0,
            bottom: 0,
            width: dotSize,
            height: dotSize,
            borderRadius: "50%",
            background: isOnline ? "#22C55E" : "#6B7280",
            border: "2px solid #09090B"
          }}
        />
      )}
    </div>
  );
});
