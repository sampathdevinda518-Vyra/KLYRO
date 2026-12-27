import React from "react";
import { MatClose, MatForward } from "./MaterialIcons";
import { Avatar } from "./Avatar";
import { peerOf, type Conversation, type GroupChat } from "../types";

interface ForwardModalProps {
  myUid: string;
  previewLabel: string;
  conversations: Conversation[];
  groups: GroupChat[];
  onSelectDM: (conv: Conversation) => void;
  onSelectGroup: (group: GroupChat) => void;
  onClose: () => void;
}

export const ForwardModal: React.FC<ForwardModalProps> = ({
  myUid,
  previewLabel,
  conversations,
  groups,
  onSelectDM,
  onSelectGroup,
  onClose
}) => {
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card"
        style={{ maxWidth: 400, maxHeight: "76vh", display: "flex", flexDirection: "column", gap: 10 }}
        onClick={(e) => e.stopPropagation()}
      >
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <MatForward size={20} color="#FCA5A5" />
            <h3 style={{ margin: 0, fontSize: 17 }}>Forward to…</h3>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close">
            <MatClose size={18} />
          </button>
        </div>
        <div
          style={{
            fontSize: 12.5,
            color: "#A1A1AA",
            whiteSpace: "nowrap",
            overflow: "hidden",
            textOverflow: "ellipsis"
          }}
        >
          {previewLabel}
        </div>
        <div style={{ display: "flex", flexDirection: "column", gap: 6, overflowY: "auto", paddingRight: 2 }}>
          {conversations.map((c) => {
            const peer = peerOf(c, myUid);
            return (
              <button
                key={`dm_${c.id}`}
                type="button"
                className="btn btn-outline"
                style={{
                  width: "100%",
                  justifyContent: "flex-start",
                  gap: 10,
                  height: 54,
                  padding: "0 10px",
                  borderRadius: 14
                }}
                onClick={() => {
                  onSelectDM(c);
                  onClose();
                }}
              >
                <Avatar initials={peer.initials} photoUrl={peer.photoUrl} size={36} accent />
                <div style={{ textAlign: "left", minWidth: 0 }}>
                  <div style={{ fontSize: 13.5, fontWeight: 600, color: "#F4F4F5" }}>{peer.displayName}</div>
                  <div style={{ fontSize: 11.5, color: "#FCA5A5" }}>@{peer.username}</div>
                </div>
              </button>
            );
          })}
          {groups.map((g) => (
            <button
              key={`grp_${g.id}`}
              type="button"
              className="btn btn-outline"
              style={{
                width: "100%",
                justifyContent: "flex-start",
                gap: 10,
                height: 54,
                padding: "0 10px",
                borderRadius: 14
              }}
              onClick={() => {
                onSelectGroup(g);
                onClose();
              }}
            >
              <Avatar initials={g.initials} photoUrl={g.photoUrl} size={36} />
              <div style={{ textAlign: "left", minWidth: 0 }}>
                <div style={{ fontSize: 13.5, fontWeight: 600, color: "#F4F4F5" }}>{g.name}</div>
                <div style={{ fontSize: 11.5, color: "#A1A1AA" }}>Group · {g.memberUids.length} members</div>
              </div>
            </button>
          ))}
        </div>
      </div>
    </div>
  );
};
