import React, { useState } from "react";

type EmojiAnimKind =
  | "heartbeat"
  | "laugh"
  | "fire"
  | "celebrate"
  | "sad"
  | "sparkle"
  | "bounce";

function classifyEmoji(emoji: string): EmojiAnimKind {
  if (/[❤♥💖💗💓💕💞💘💝😍🥰😘🫶]/.test(emoji)) return "heartbeat";
  if (/[😂🤣😆😄😁😹]/.test(emoji)) return "laugh";
  if (/[🔥💯⚡💥]/.test(emoji)) return "fire";
  if (/[🎉🥳🎊👏🙌🚀]/.test(emoji)) return "celebrate";
  if (/[😭😢😞😔💔]/.test(emoji)) return "sad";
  if (/[✨🌟⭐💫👑]/.test(emoji)) return "sparkle";
  return "bounce";
}

function glowColorFor(kind: EmojiAnimKind): string {
  switch (kind) {
    case "heartbeat":
      return "rgba(239, 68, 68, 0.34)";
    case "fire":
      return "rgba(249, 115, 22, 0.34)";
    case "celebrate":
      return "rgba(251, 191, 36, 0.32)";
    case "laugh":
      return "rgba(250, 204, 21, 0.28)";
    case "sparkle":
      return "rgba(192, 132, 252, 0.30)";
    case "sad":
      return "rgba(56, 189, 248, 0.24)";
    default:
      return "rgba(239, 68, 68, 0.22)";
  }
}

interface AnimatedEmojiRowProps {
  emojis: string[];
  performanceMode: boolean;
}

export const AnimatedEmojiRow: React.FC<AnimatedEmojiRowProps> = ({ emojis, performanceMode }) => {
  const [replayKey, setReplayKey] = useState(0);
  const sizePx = emojis.length === 1 ? 66 : emojis.length === 2 ? 50 : 40;

  return (
    <div
      className={`emoji-anim-row ${performanceMode ? "perf-mode" : ""}`}
      onClick={() => setReplayKey((k) => k + 1)}
      title="Click to replay animation"
    >
      {emojis.map((emoji, idx) => {
        const kind = classifyEmoji(emoji);
        const glow = glowColorFor(kind);
        return (
          <span
            key={`${replayKey}-${idx}-${emoji}`}
            className={`emoji-anim-item anim-${kind}`}
            style={
              {
                fontSize: `${sizePx}px`,
                "--emoji-glow": glow,
                animationDelay: `${idx * 0.08}s`
              } as React.CSSProperties
            }
          >
            <span className="emoji-anim-glyph">{emoji}</span>
          </span>
        );
      })}
    </div>
  );
};
