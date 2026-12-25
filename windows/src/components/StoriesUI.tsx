import React, { useEffect, useRef, useState } from "react";
import { Eye, Image as ImageIcon, Plus, Trash2, Video, X } from "lucide-react";
import { Avatar } from "./Avatar";
import { uploadChatPhoto, uploadChatVideo } from "../services/mediaService";
import {
  formatTime,
  type Story,
  type StoryGroup,
  type StoryMediaType,
  type UserProfile
} from "../types";

const STORY_BG_PRESETS = [
  "#7F1D1D",
  "#1E1B4B",
  "#064E3B",
  "#78350F",
  "#4C1D95",
  "#18181B"
];

interface StoriesStripProps {
  me: UserProfile;
  storyGroups: StoryGroup[];
  onAddStory: () => void;
  onOpenGroup: (group: StoryGroup) => void;
}

export const StoriesStrip: React.FC<StoriesStripProps> = ({
  me,
  storyGroups,
  onAddStory,
  onOpenGroup
}) => {
  const myGroup = storyGroups.find((g) => g.authorId === me.userId) || null;
  const otherGroups = storyGroups.filter((g) => g.authorId !== me.userId);

  return (
    <div className="stories-strip">
      <button
        type="button"
        className="story-ring-btn"
        onClick={() => (myGroup ? onOpenGroup(myGroup) : onAddStory())}
        title={myGroup ? "View my story" : "Add 24h story"}
      >
        <div className={`story-ring-outer ${myGroup ? "unviewed" : "empty"}`}>
          <Avatar initials={me.avatarInitials} photoUrl={me.photoUrl} size={44} accent={Boolean(myGroup)} />
          <span className="story-add-badge">
            <Plus size={12} color="#fff" />
          </span>
        </div>
        <span className="story-ring-label">{myGroup ? "My Story" : "Add Story"}</span>
      </button>

      {otherGroups.map((group) => (
        <button
          key={group.authorId}
          type="button"
          className="story-ring-btn"
          onClick={() => onOpenGroup(group)}
          title={`${group.authorDisplayName}'s story`}
        >
          <div className={`story-ring-outer ${group.hasUnviewed ? "unviewed" : "viewed"}`}>
            <Avatar initials={group.authorInitials} photoUrl={group.authorPhotoUrl} size={44} />
          </div>
          <span className={`story-ring-label ${group.hasUnviewed ? "bright" : ""}`}>
            {group.authorDisplayName.split(" ")[0] || group.authorUsername}
          </span>
        </button>
      ))}
    </div>
  );
};

interface CreateStoryModalProps {
  onCreate: (payload: {
    mediaType: StoryMediaType;
    text?: string;
    bgColorHex?: string;
    imageUrl?: string;
    imageBase64?: string;
    imageMime?: string;
    videoUrl?: string;
    videoMime?: string;
    videoDurationMs?: number;
  }) => Promise<void>;
  onClose: () => void;
  onNotify: (msg: string) => void;
}

export const CreateStoryModal: React.FC<CreateStoryModalProps> = ({
  onCreate,
  onClose,
  onNotify
}) => {
  const [text, setText] = useState("");
  const [bgHex, setBgHex] = useState(STORY_BG_PRESETS[0]);
  const [busy, setBusy] = useState(false);
  const photoRef = useRef<HTMLInputElement | null>(null);
  const videoRef = useRef<HTMLInputElement | null>(null);

  const submitText = async () => {
    const clean = text.trim();
    if (!clean) return;
    setBusy(true);
    try {
      await onCreate({ mediaType: "TEXT", text: clean, bgColorHex: bgHex });
      onClose();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not post story.");
    } finally {
      setBusy(false);
    }
  };

  const handlePhoto = async (file: File) => {
    setBusy(true);
    try {
      const uploaded = await uploadChatPhoto(file);
      await onCreate({
        mediaType: "IMAGE",
        text: text.trim() || undefined,
        bgColorHex: bgHex,
        imageUrl: uploaded.imageUrl,
        imageBase64: uploaded.imageBase64,
        imageMime: uploaded.mime
      });
      onClose();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not post photo story.");
    } finally {
      setBusy(false);
    }
  };

  const handleVideo = async (file: File) => {
    setBusy(true);
    try {
      const uploaded = await uploadChatVideo(file);
      await onCreate({
        mediaType: "VIDEO",
        text: text.trim() || undefined,
        bgColorHex: bgHex,
        videoUrl: uploaded.videoUrl,
        videoMime: uploaded.videoMime,
        videoDurationMs: uploaded.videoDurationMs
      });
      onClose();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not post video story.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={() => !busy && onClose()}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()} style={{ maxWidth: 440 }}>
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
          <h3 style={{ margin: 0, fontSize: 17 }}>New 24h Story</h3>
          <button
            type="button"
            className="icon-btn"
            disabled={busy}
            onClick={onClose}
            aria-label="Close"
          >
            <X size={18} />
          </button>
        </div>

        <div
          style={{
            height: 180,
            borderRadius: 18,
            padding: 20,
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            textAlign: "center",
            background: `linear-gradient(180deg, ${bgHex}, #09090b)`,
            border: "1px solid rgba(255,255,255,0.14)",
            fontWeight: 700,
            fontSize: text.length > 80 ? 16 : 21,
            color: text ? "#fff" : "rgba(255,255,255,0.52)",
            overflow: "hidden",
            wordBreak: "break-word"
          }}
        >
          {text || "Write a story or share a photo / video…"}
        </div>

        <div style={{ display: "flex", gap: 10 }}>
          {STORY_BG_PRESETS.map((hex) => (
            <button
              key={hex}
              type="button"
              onClick={() => setBgHex(hex)}
              aria-label={`Select color ${hex}`}
              style={{
                width: 34,
                height: 34,
                borderRadius: "50%",
                background: hex,
                cursor: "pointer",
                border: bgHex === hex ? "2.5px solid #fff" : "1px solid rgba(255,255,255,0.28)"
              }}
            />
          ))}
        </div>

        <textarea
          className="composer-input"
          rows={3}
          maxLength={500}
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="Story text or optional caption for photo / video…"
          style={{ borderRadius: 14 }}
        />

        <input
          ref={photoRef}
          type="file"
          accept="image/*"
          hidden
          onChange={(e) => {
            const f = e.target.files?.[0];
            e.target.value = "";
            if (f) handlePhoto(f);
          }}
        />
        <input
          ref={videoRef}
          type="file"
          accept="video/mp4,video/webm,video/quicktime,video/*"
          hidden
          onChange={(e) => {
            const f = e.target.files?.[0];
            e.target.value = "";
            if (f) handleVideo(f);
          }}
        />

        <div style={{ display: "flex", gap: 8 }}>
          <button
            type="button"
            className="btn btn-outline"
            disabled={busy}
            style={{ flex: 1 }}
            onClick={() => photoRef.current?.click()}
          >
            <ImageIcon size={16} color="#FCA5A5" /> Photo
          </button>
          <button
            type="button"
            className="btn btn-outline"
            disabled={busy}
            style={{ flex: 1 }}
            onClick={() => videoRef.current?.click()}
          >
            <Video size={16} color="#FCA5A5" /> Video
          </button>
        </div>

        <button
          type="button"
          className="btn btn-primary"
          disabled={busy || !text.trim()}
          onClick={submitText}
        >
          {busy ? "Posting…" : "Share Text Story"}
        </button>
      </div>
    </div>
  );
};

interface StoryViewerModalProps {
  group: StoryGroup;
  myUid: string;
  onViewed: (story: Story) => void;
  onDelete: (story: Story) => void;
  onViewAuthorProfile: () => void;
  onAddAnother: () => void;
  onClose: () => void;
}

export const StoryViewerModal: React.FC<StoryViewerModalProps> = ({
  group,
  myUid,
  onViewed,
  onDelete,
  onViewAuthorProfile,
  onAddAnother,
  onClose
}) => {
  const [index, setIndex] = useState(0);
  const [progress, setProgress] = useState(0);
  const safeIndex = Math.min(Math.max(0, index), Math.max(0, group.stories.length - 1));
  const story = group.stories[safeIndex];

  useEffect(() => {
    if (!story) {
      onClose();
      return;
    }
    onViewed(story);
    setProgress(0);
    if (story.mediaType === "VIDEO") return;

    const start = Date.now();
    const duration = 5500;
    const id = window.setInterval(() => {
      const pct = Math.min(1, (Date.now() - start) / duration);
      setProgress(pct);
      if (pct >= 1) {
        clearInterval(id);
        if (safeIndex < group.stories.length - 1) setIndex(safeIndex + 1);
        else onClose();
      }
    }, 50);
    return () => clearInterval(id);
  }, [story?.id]);

  if (!story) return null;

  const isMine = story.authorId === myUid;
  const imgSrc =
    story.imageUrl?.startsWith("https://")
      ? story.imageUrl
      : story.imageBase64
        ? story.imageBase64.startsWith("data:")
          ? story.imageBase64
          : `data:${story.imageMime || "image/jpeg"};base64,${story.imageBase64}`
        : null;
  const videoSrc = story.videoUrl?.startsWith("https://") ? story.videoUrl : null;

  return (
    <div
      className="story-viewer-backdrop"
      style={{
        background: `linear-gradient(180deg, ${story.bgColorHex || "#7F1D1D"}, #09090b)`
      }}
      onClick={(e) => {
        const rect = e.currentTarget.getBoundingClientRect();
        const x = e.clientX - rect.left;
        if (x < rect.width * 0.33) {
          if (safeIndex > 0) setIndex(safeIndex - 1);
        } else {
          if (safeIndex < group.stories.length - 1) setIndex(safeIndex + 1);
          else onClose();
        }
      }}
    >
      <div className="story-viewer-top" onClick={(e) => e.stopPropagation()}>
        <div className="story-progress-row">
          {group.stories.map((s, i) => (
            <div key={s.id} className="story-progress-track">
              <div
                className="story-progress-fill"
                style={{
                  width: `${
                    i < safeIndex
                      ? 100
                      : i === safeIndex
                        ? story.mediaType === "VIDEO"
                          ? progress * 100
                          : progress * 100
                        : 0
                  }%`
                }}
              />
            </div>
          ))}
        </div>

        <div className="story-viewer-header">
          <button
            type="button"
            className="story-author-btn"
            onClick={onViewAuthorProfile}
          >
            <Avatar initials={group.authorInitials} photoUrl={group.authorPhotoUrl} size={36} />
            <div style={{ textAlign: "left" }}>
              <div style={{ fontWeight: 700, fontSize: 14, color: "#fff" }}>
                {group.authorDisplayName}
              </div>
              <div style={{ fontSize: 11.5, color: "rgba(255,255,255,0.75)" }}>
                {formatTime(story.createdAt)}
              </div>
            </div>
          </button>

          <div style={{ display: "flex", gap: 4 }}>
            {isMine && (
              <>
                <button
                  type="button"
                  className="icon-btn"
                  onClick={onAddAnother}
                  title="Add another story"
                  aria-label="Add another story"
                >
                  <Plus size={19} color="#fff" />
                </button>
                <button
                  type="button"
                  className="icon-btn"
                  onClick={() => onDelete(story)}
                  title="Delete story"
                  aria-label="Delete story"
                >
                  <Trash2 size={18} color="#FCA5A5" />
                </button>
              </>
            )}
            <button
              type="button"
              className="icon-btn"
              onClick={onClose}
              aria-label="Close story viewer"
            >
              <X size={21} color="#fff" />
            </button>
          </div>
        </div>
      </div>

      <div className="story-viewer-body">
        {story.mediaType === "IMAGE" && imgSrc && (
          <img src={imgSrc} alt="Story" className="story-viewer-media" />
        )}
        {story.mediaType === "VIDEO" && videoSrc && (
          <video
            src={videoSrc}
            controls
            autoPlay
            playsInline
            className="story-viewer-media"
            onClick={(e) => e.stopPropagation()}
            onTimeUpdate={(e) => {
              const v = e.currentTarget;
              if (v.duration > 0) setProgress(v.currentTime / v.duration);
            }}
            onEnded={() => {
              if (safeIndex < group.stories.length - 1) setIndex(safeIndex + 1);
              else onClose();
            }}
          />
        )}
        {story.mediaType === "TEXT" && (
          <div className="story-viewer-text">{story.text}</div>
        )}
      </div>

      {story.mediaType !== "TEXT" && story.text && (
        <div className="story-viewer-caption" onClick={(e) => e.stopPropagation()}>
          {story.text}
        </div>
      )}

      {isMine && (
        <div className="story-viewer-views" onClick={(e) => e.stopPropagation()}>
          <Eye size={14} />
          <span>{story.viewerUids.filter((id) => id !== myUid).length} views</span>
        </div>
      )}
    </div>
  );
};
