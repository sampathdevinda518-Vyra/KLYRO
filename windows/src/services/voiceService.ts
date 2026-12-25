export interface RecordedVoiceNote {
  base64: string;
  mime: string;
  durationMs: number;
  waveform: number[];
}

function sniffAudioMime(bytes: Uint8Array): string {
  // Check ISO BMFF / M4A ("ftyp" at offset 4) — format recorded by WYZE Android
  if (
    bytes.length >= 8 &&
    bytes[4] === 0x66 &&
    bytes[5] === 0x74 &&
    bytes[6] === 0x79 &&
    bytes[7] === 0x70
  ) {
    return "audio/mp4";
  }
  // Check WebM / Matroska EBML header (1A 45 DF A3)
  if (
    bytes.length >= 4 &&
    bytes[0] === 0x1a &&
    bytes[1] === 0x45 &&
    bytes[2] === 0xdf &&
    bytes[3] === 0xa3
  ) {
    return "audio/webm";
  }
  // Check Ogg ("OggS")
  if (
    bytes.length >= 4 &&
    bytes[0] === 0x4f &&
    bytes[1] === 0x67 &&
    bytes[2] === 0x67 &&
    bytes[3] === 0x53
  ) {
    return "audio/ogg";
  }
  // Check WAV ("RIFF")
  if (
    bytes.length >= 4 &&
    bytes[0] === 0x52 &&
    bytes[1] === 0x49 &&
    bytes[2] === 0x46 &&
    bytes[3] === 0x46
  ) {
    return "audio/wav";
  }
  return "audio/mp4";
}

export function base64ToAudioObjectUrl(base64OrDataUrl: string): string {
  const clean = base64OrDataUrl.includes(",") ? base64OrDataUrl.split(",")[1] : base64OrDataUrl;
  const bin = atob(clean.trim());
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  const mime = sniffAudioMime(bytes);
  return URL.createObjectURL(new Blob([bytes], { type: mime }));
}

function resampleWaveform(samples: number[], count = 32): number[] {
  if (samples.length === 0) return Array.from({ length: count }, () => 0.25);
  return Array.from({ length: count }, (_, i) => {
    const start = Math.floor((i * samples.length) / count);
    const end = Math.min(samples.length, Math.max(start + 1, Math.floor(((i + 1) * samples.length) / count)));
    const slice = samples.slice(start, end);
    const avg = slice.reduce((a, b) => a + b, 0) / slice.length;
    return Math.min(1, Math.max(0.14, avg));
  });
}

function chooseMimeType(): string {
  const candidates = [
    "audio/mp4;codecs=mp4a.40.2",
    "audio/mp4",
    "audio/webm;codecs=opus",
    "audio/webm"
  ];
  for (const c of candidates) {
    if (typeof MediaRecorder !== "undefined" && MediaRecorder.isTypeSupported(c)) return c;
  }
  return "";
}

export class DesktopVoiceRecorder {
  private recorder: MediaRecorder | null = null;
  private stream: MediaStream | null = null;
  private audioCtx: AudioContext | null = null;
  private analyser: AnalyserNode | null = null;
  private chunks: BlobPart[] = [];
  private samples: number[] = [];
  private startMs = 0;
  private timerId: number | null = null;
  private mime = "";

  async start(onTick: (elapsedMs: number, liveBars: number[]) => void): Promise<void> {
    this.cancel();
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    this.stream = stream;
    this.chunks = [];
    this.samples = [];
    this.mime = chooseMimeType();

    const recorder = this.mime
      ? new MediaRecorder(stream, { mimeType: this.mime, audioBitsPerSecond: 24_000 })
      : new MediaRecorder(stream, { audioBitsPerSecond: 24_000 });
    this.recorder = recorder;

    recorder.ondataavailable = (ev) => {
      if (ev.data.size > 0) this.chunks.push(ev.data);
    };

    const audioCtx = new AudioContext();
    const source = audioCtx.createMediaStreamSource(stream);
    const analyser = audioCtx.createAnalyser();
    analyser.fftSize = 256;
    source.connect(analyser);
    this.audioCtx = audioCtx;
    this.analyser = analyser;

    const data = new Uint8Array(analyser.frequencyBinCount);
    this.startMs = Date.now();
    recorder.start(200);

    this.timerId = window.setInterval(() => {
      if (!this.analyser) return;
      this.analyser.getByteTimeDomainData(data);
      let sum = 0;
      for (let i = 0; i < data.length; i++) {
        const v = (data[i] - 128) / 128;
        sum += v * v;
      }
      const rms = Math.sqrt(sum / data.length);
      const amp = Math.min(1, Math.max(0.12, rms * 3.8));
      this.samples.push(amp);
      onTick(Date.now() - this.startMs, this.samples.slice(-34));
    }, 110);
  }

  async stop(): Promise<RecordedVoiceNote> {
    const recorder = this.recorder;
    if (!recorder) throw new Error("No active recording.");
    const elapsed = Math.max(400, Date.now() - this.startMs);

    const blob = await new Promise<Blob>((resolve) => {
      recorder.onstop = () => {
        resolve(new Blob(this.chunks, { type: this.mime || recorder.mimeType || "audio/webm" }));
      };
      recorder.stop();
    });

    this.cleanup();
    if (blob.size === 0) throw new Error("Voice note was empty. Record a little longer.");

    const base64 = await new Promise<string>((resolve, reject) => {
      const reader = new FileReader();
      reader.onloadend = () => {
        const s = String(reader.result || "");
        resolve(s.includes(",") ? s.split(",")[1] : s);
      };
      reader.onerror = () => reject(new Error("Could not encode voice note."));
      reader.readAsDataURL(blob);
    });

    if (base64.length > 440_000) {
      throw new Error("Voice note is too long. Please keep clips under 90 seconds.");
    }

    return {
      base64,
      mime: blob.type || "audio/webm",
      durationMs: Math.min(elapsed, 180_000),
      waveform: resampleWaveform(this.samples, 32)
    };
  }

  cancel(): void {
    if (this.recorder && this.recorder.state !== "inactive") {
      try {
        this.recorder.stop();
      } catch {
        // ignore
      }
    }
    this.cleanup();
  }

  private cleanup(): void {
    if (this.timerId !== null) {
      clearInterval(this.timerId);
      this.timerId = null;
    }
    this.stream?.getTracks().forEach((t) => t.stop());
    this.stream = null;
    this.audioCtx?.close().catch(() => {});
    this.audioCtx = null;
    this.analyser = null;
    this.recorder = null;
    this.chunks = [];
  }
}
