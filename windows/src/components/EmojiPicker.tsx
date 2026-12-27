import React, { useMemo, useState } from "react";
import {
  MatFlag,
  MatFlight,
  MatLightbulb,
  MatMood,
  MatPets,
  MatRestaurant,
  MatSchedule,
  MatSportsSoccer,
  MatTag
} from "./MaterialIcons";

const RECENT_STORAGE_KEY = "klyro_recent_emojis_v1";
const MAX_RECENTS = 32;

interface EmojiCategory {
  id: string;
  label: string;
  Icon: React.FC<{ size?: number; color?: string }>;
  emojis: string[];
}

const EMOJI_CATEGORIES: EmojiCategory[] = [
  { id: "recent", label: "Recent", Icon: MatSchedule, emojis: [] },
  {
    id: "smileys",
    label: "Smileys & People",
    Icon: MatMood,
    emojis: [
      "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "🥲", "☺️", "😊", "😇", "🙂", "🙃", "😉", "😌",
      "😍", "🥰", "😘", "😗", "😙", "😚", "😋", "😛", "😝", "😜", "🤪", "🤨", "🧐", "🤓", "😎", "🥸",
      "🤩", "🥳", "😏", "😒", "😞", "😔", "😟", "😕", "🙁", "☹️", "😣", "😖", "😫", "😩", "🥺", "😢",
      "😭", "😤", "😠", "😡", "🤬", "🤯", "😳", "🥵", "🥶", "😱", "😨", "😰", "😥", "😓", "🤗", "🤔",
      "🤭", "🤫", "🤥", "😶", "😐", "😑", "😬", "🙄", "😯", "😦", "😧", "😮", "😲", "🥱", "😴", "🤤",
      "😪", "😵", "🤐", "🥴", "🤢", "🤮", "🤧", "😷", "🤒", "🤕", "🤑", "🤠", "😈", "👿", "👻", "💀",
      "☠️", "👽", "🤖", "💩", "😺", "😸", "😹", "😻", "👍", "👎", "👏", "🙌", "👐", "🤲", "🤝", "🙏",
      "✍️", "💅", "💪", "✌️", "🤞", "🤟", "🤘", "👌", "🤌", "🤏", "👈", "👉", "👆", "👇", "☝️", "✋",
      "👋", "🤙", "👀", "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔", "❣️", "💕", "💖"
    ]
  },
  {
    id: "animals",
    label: "Animals & Nature",
    Icon: MatPets,
    emojis: [
      "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🙈",
      "🙉", "🙊", "🐔", "🐧", "🐦", "🐤", "🦆", "🦅", "🦉", "🦇", "🐺", "🐗", "🐴", "🦄", "🐝", "🐛",
      "🦋", "🐌", "🐞", "🐜", "🐢", "🐍", "🦎", "🦖", "🦕", "🐙", "🦑", "🦐", "🦀", "🐡", "🐠", "🐟",
      "🐬", "🐳", "🐋", "🦈", "🐊", "🐅", "🐆", "🦓", "🦍", "🐘", "🦛", "🦏", "🐪", "🦒", "🦘", "🐎",
      "🌸", "🌺", "🌻", "🌹", "🥀", "🌷", "🌼", "💐", "🌱", "🌲", "🌳", "🌴", "🌵", "🍀", "🍁", "🍂",
      "🍃", "🌍", "🌙", "⭐", "🌟", "✨", "⚡", "🔥", "💥", "☀️", "🌈", "☁️", "🌧️", "⛈️", "❄️", "💧"
    ]
  },
  {
    id: "food",
    label: "Food & Drink",
    Icon: MatRestaurant,
    emojis: [
      "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🫐", "🍈", "🍒", "🍑", "🥭", "🍍", "🥥",
      "🥝", "🍅", "🥑", "🥦", "🥬", "🥒", "🌶️", "🌽", "🥕", "🧄", "🧅", "🥔", "🍞", "🥐", "🥖", "🧀",
      "🥚", "🍳", "🥞", "🧇", "🥓", "🥩", "🍗", "🍖", "🌭", "🍔", "🍟", "🍕", "🥪", "🌮", "🌯", "🥗",
      "🍝", "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🍤", "🍚", "🍦", "🍧", "🍨", "🍩", "🍪", "🎂", "🍰",
      "🧁", "🍫", "🍬", "🍭", "☕", "🍵", "🧃", "🥤", "🧋", "🍺", "🍻", "🥂", "🍷", "🍸", "🍹", "🍾"
    ]
  },
  {
    id: "activity",
    label: "Activity",
    Icon: MatSportsSoccer,
    emojis: [
      "⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐", "🏉", "🥏", "🎱", "🪀", "🏓", "🏸", "🏒", "🏑", "🥍",
      "🏏", "🪃", "🥅", "⛳", "🪁", "🏹", "🎣", "🤿", "🥊", "🥋", "🎽", "🛹", "🛼", "🛷", "⛸️", "🎿",
      "🏋️", "🤸", "🏊", "🚴", "🏆", "🥇", "🥈", "🥉", "🏅", "🎖️", "🎫", "🎭", "🎨", "🎬", "🎤", "🎧",
      "🎼", "🎹", "🥁", "🎷", "🎺", "🎸", "🎻", "🎲", "♟️", "🎯", "🎳", "🎮", "🎰", "🧩", "🎉", "🎊"
    ]
  },
  {
    id: "travel",
    label: "Travel & Places",
    Icon: MatFlight,
    emojis: [
      "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑", "🚒", "🚐", "🛻", "🚚", "🚛", "🚜", "🏍️", "🛵",
      "🚲", "🛴", "🚂", "🚆", "🚇", "🚊", "✈️", "🛫", "🛬", "🚀", "🛸", "🚁", "🛶", "⛵", "🚤", "🚢",
      "🏠", "🏡", "🏢", "🏣", "🏥", "🏦", "🏨", "🏪", "🏫", "🏛️", "⛪", "🕌", "🛕", "⛩️", "🗼", "🗽",
      "🗿", "🏝️", "🏖️", "🏜️", "🌋", "⛰️", "🏔️", "🏕️", "🌆", "🌇", "🌉", "🌌", "🌠", "🎇", "🎆", "🗺️"
    ]
  },
  {
    id: "objects",
    label: "Objects",
    Icon: MatLightbulb,
    emojis: [
      "⌚", "📱", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "🕹️", "💾", "💿", "📸", "📷", "📹", "🎥", "📞", "☎️",
      "📺", "📻", "🧭", "⏱️", "⏰", "🔋", "🔌", "💡", "🔦", "🕯️", "💸", "💵", "💰", "💳", "💎", "⚖️",
      "🔧", "🔨", "⚒️", "🛠️", "🔩", "⚙️", "🔒", "🔓", "🔑", "🗝️", "🎁", "🎈", "🎀", "📦", "📫",
      "📝", "✏️", "✒️", "📌", "📍", "📎", "✂️", "📚", "📖", "🔍", "🔎", "📅", "📊", "📈", "📉", "🔔"
    ]
  },
  {
    id: "symbols",
    label: "Symbols & Shapes",
    Icon: MatTag,
    emojis: [
      "❤️", "💔", "💯", "💢", "💥", "💫", "💦", "💨", "✅", "☑️", "✔️", "❌", "❎", "➕", "➖", "✖️",
      "➗", "‼️", "⁉️", "❓", "❔", "❕", "❗", "⚠️", "🚫", "⛔", "♻️", "✳️", "✴️", "❇️", "🔱", "🔰",
      "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪", "🟤", "🔺", "🔻", "🔸", "🔹", "🔶", "🔷", "▪️",
      "▶️", "⏸️", "⏹️", "⏺️", "⏭️", "⏮️", "🔀", "🔁", "🔂", "🎵", "🎶", "♾️", "💲", "™️", "©️"
    ]
  },
  {
    id: "flags",
    label: "Flags",
    Icon: MatFlag,
    emojis: [
      "🇱🇰", "🇮🇳", "🇺🇸", "🇬🇧", "🇨🇦", "🇦🇺", "🇳🇿", "🇸🇬", "🇲🇾", "🇯🇵", "🇰🇷", "🇨🇳", "🇹🇭", "🇻🇳", "🇮🇩", "🇵🇭",
      "🇵🇰", "🇧🇩", "🇳🇵", "🇲🇻", "🇦🇪", "🇸🇦", "🇶🇦", "🇰🇼", "🇴🇲", "🇧🇭", "🇮🇱", "🇹🇷", "🇪🇬", "🇿🇦", "🇳🇬", "🇰🇪",
      "🇩🇪", "🇫🇷", "🇮🇹", "🇪🇸", "🇵🇹", "🇳🇱", "🇧🇪", "🇨🇭", "🇦🇹", "🇸🇪", "🇳🇴", "🇩🇰", "🇫🇮", "🇮🇪", "🇵🇱", "🇺🇦",
      "🇷🇺", "🇬🇷", "🇧🇷", "🇦🇷", "🇲🇽", "🇨🇱", "🇨🇴", "🇵🇪", "🏁", "🚩", "🏳️", "🏴", "🏳️‍🌈", "🏴‍☠️", "🇺🇳", "🇪🇺"
    ]
  }
];

function loadRecents(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed) && parsed.length > 0) {
        return parsed.filter((x): x is string => typeof x === "string").slice(0, MAX_RECENTS);
      }
    }
  } catch {
    // ignore
  }
  return ["😂", "❤️", "👍", "🔥", "😍", "🙏", "😊", "🎉"];
}

function saveRecent(emoji: string): string[] {
  const next = [emoji, ...loadRecents().filter((e) => e !== emoji)].slice(0, MAX_RECENTS);
  try {
    localStorage.setItem(RECENT_STORAGE_KEY, JSON.stringify(next));
  } catch {
    // ignore
  }
  return next;
}

interface EmojiPickerProps {
  onSelect: (emoji: string) => void;
}

export const EmojiPicker: React.FC<EmojiPickerProps> = ({ onSelect }) => {
  const [recents, setRecents] = useState<string[]>(() => loadRecents());
  const [activeIdx, setActiveIdx] = useState<number>(0);

  const activeCategory = EMOJI_CATEGORIES[activeIdx] || EMOJI_CATEGORIES[1];
  const emojis = useMemo(
    () => (activeCategory.id === "recent" ? recents : activeCategory.emojis),
    [activeCategory, recents]
  );

  return (
    <div
      style={{
        display: "flex",
        flexDirection: "column",
        width: 344,
        maxWidth: "calc(100vw - 32px)",
        background: "#141417",
        border: "1px solid rgba(255,255,255,0.1)",
        borderRadius: 18,
        padding: 8,
        boxShadow: "0 14px 36px rgba(0,0,0,0.58)",
        zIndex: 40
      }}
      onClick={(e) => e.stopPropagation()}
    >
      <div
        style={{
          display: "grid",
          gridTemplateColumns: `repeat(${EMOJI_CATEGORIES.length}, 1fr)`,
          gap: 2,
          paddingBottom: 6,
          borderBottom: "1px solid rgba(255,255,255,0.08)"
        }}
      >
        {EMOJI_CATEGORIES.map((cat, idx) => {
          const active = idx === activeIdx;
          const Icon = cat.Icon;
          return (
            <button
              key={cat.id}
              type="button"
              title={cat.label}
              aria-label={cat.label}
              onClick={() => setActiveIdx(idx)}
              style={{
                height: 34,
                border: "none",
                borderRadius: 9,
                background: active ? "rgba(242,15,22,0.22)" : "transparent",
                color: active ? "#F20F16" : "#A1A1AA",
                display: "flex",
                alignItems: "center",
                justifyContent: "center",
                cursor: "pointer"
              }}
            >
              <Icon size={18} color={active ? "#F20F16" : "#A1A1AA"} />
            </button>
          );
        })}
      </div>
      <div style={{ fontSize: 11.5, color: "#A1A1AA", padding: "6px 6px 4px", fontWeight: 600 }}>
        {activeCategory.label}
      </div>
      <div
        style={{
          display: "grid",
          gridTemplateColumns: "repeat(8, 1fr)",
          gap: 2,
          maxHeight: 206,
          overflowY: "auto",
          paddingRight: 2
        }}
      >
        {emojis.map((emoji, idx) => (
          <button
            key={`${activeCategory.id}_${idx}_${emoji}`}
            type="button"
            onClick={() => {
              setRecents(saveRecent(emoji));
              onSelect(emoji);
            }}
            style={{
              height: 38,
              border: "none",
              borderRadius: 9,
              background: "transparent",
              fontSize: 21,
              cursor: "pointer",
              display: "flex",
              alignItems: "center",
              justifyContent: "center"
            }}
            onMouseEnter={(e) => {
              e.currentTarget.style.background = "rgba(255,255,255,0.08)";
            }}
            onMouseLeave={(e) => {
              e.currentTarget.style.background = "transparent";
            }}
          >
            {emoji}
          </button>
        ))}
      </div>
    </div>
  );
};
