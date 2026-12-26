const PREF_MSG_KEY = "klyro_message_sound_enabled";
const PREF_CALL_KEY = "klyro_call_ringtone_enabled";

export interface SoundPrefs {
  messageSoundEnabled: boolean;
  callRingtoneEnabled: boolean;
}

export function getSoundPrefs(): SoundPrefs {
  try {
    const msg = localStorage.getItem(PREF_MSG_KEY);
    const call = localStorage.getItem(PREF_CALL_KEY);
    return {
      messageSoundEnabled: msg === null ? true : msg === "true",
      callRingtoneEnabled: call === null ? true : call === "true"
    };
  } catch {
    return { messageSoundEnabled: true, callRingtoneEnabled: true };
  }
}

export function setSoundPrefs(patch: Partial<SoundPrefs>): SoundPrefs {
  const next: SoundPrefs = { ...getSoundPrefs(), ...patch };
  try {
    localStorage.setItem(PREF_MSG_KEY, String(next.messageSoundEnabled));
    localStorage.setItem(PREF_CALL_KEY, String(next.callRingtoneEnabled));
  } catch {
    // Ignore storage errors
  }
  return next;
}

let sharedAudioCtx: AudioContext | null = null;
let ringIntervalId: number | null = null;

function getAudioContext(): AudioContext | null {
  try {
    if (!sharedAudioCtx) {
      const Ctx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!Ctx) return null;
      sharedAudioCtx = new Ctx();
    }
    if (sharedAudioCtx.state === "suspended") {
      sharedAudioCtx.resume().catch(() => {});
    }
    return sharedAudioCtx;
  } catch {
    return null;
  }
}

function playTone(ctx: AudioContext, freq: number, startOffset: number, duration: number, peak = 0.08) {
  const osc = ctx.createOscillator();
  const gain = ctx.createGain();
  osc.type = "sine";
  osc.frequency.setValueAtTime(freq, ctx.currentTime + startOffset);

  gain.gain.setValueAtTime(0.0001, ctx.currentTime + startOffset);
  gain.gain.exponentialRampToValueAtTime(peak, ctx.currentTime + startOffset + 0.015);
  gain.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + startOffset + duration);

  osc.connect(gain);
  gain.connect(ctx.destination);
  osc.start(ctx.currentTime + startOffset);
  osc.stop(ctx.currentTime + startOffset + duration + 0.02);
}

/** Synthesized KLYRO 3-note incoming message chime */
export function playMessageChime(force = false): void {
  if (!force && !getSoundPrefs().messageSoundEnabled) return;
  const ctx = getAudioContext();
  if (!ctx) return;
  try {
    playTone(ctx, 587.33, 0.0, 0.14, 0.07);  // D5
    playTone(ctx, 783.99, 0.08, 0.16, 0.065); // G5
    playTone(ctx, 1046.5, 0.16, 0.24, 0.055); // C6
  } catch {
    // Ignore playback errors
  }
}

function playSingleRingBurst(): void {
  const ctx = getAudioContext();
  if (!ctx) return;
  try {
    playTone(ctx, 659.25, 0.0, 0.28, 0.08);
    playTone(ctx, 880.0, 0.12, 0.34, 0.07);
    playTone(ctx, 659.25, 0.52, 0.28, 0.08);
    playTone(ctx, 987.77, 0.64, 0.38, 0.07);
  } catch {
    // Ignore playback errors
  }
}

export function startCallRingtone(force = false): void {
  if (!force && !getSoundPrefs().callRingtoneEnabled) return;
  stopCallRingtone();
  playSingleRingBurst();
  ringIntervalId = window.setInterval(() => {
    playSingleRingBurst();
  }, 2400);
}

export function stopCallRingtone(): void {
  if (ringIntervalId !== null) {
    clearInterval(ringIntervalId);
    ringIntervalId = null;
  }
}

export function previewCallRingtone(): void {
  playSingleRingBurst();
}
