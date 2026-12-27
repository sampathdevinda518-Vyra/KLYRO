import React, { useEffect, useRef, useState } from "react";

interface KlyroSplashLoaderProps {
  /** Keep loader visible until initial auth/profile resolution completes (after animation hits 100%). */
  ready: boolean;
  /** Called after fade-out completes so the parent can fully unmount the loader. */
  onFinished: () => void;
}

const DURATION_MS = 3200;
const HOLD_MS = 400;
const FADE_MS = 700;
const BOTTOM_Y = 230;
const TOP_Y = 20;

function buildWavePath(time: number, amplitude: number, wavelength: number, phase: number): string {
  let d = "M -800 400 L -800 0";
  for (let x = -800; x <= 1600; x += 12) {
    const y = Math.sin(x / wavelength + time * phase) * amplitude;
    d += ` L ${x} ${y.toFixed(1)}`;
  }
  d += " L 1600 400 Z";
  return d;
}

/**
 * Exact KLYRO text liquid-fill startup splash animation matching Windows_Load_97499a99.html.
 * Smoothly runs via requestAnimationFrame and unmounts completely once finished.
 */
export const KlyroSplashLoader: React.FC<KlyroSplashLoaderProps> = ({ ready, onFinished }) => {
  const [animDone, setAnimDone] = useState(false);
  const [hiding, setHiding] = useState(false);
  const onFinishedRef = useRef(onFinished);
  onFinishedRef.current = onFinished;

  const liquidRef = useRef<SVGGElement | null>(null);
  const waveBackRef = useRef<SVGPathElement | null>(null);
  const waveFrontRef = useRef<SVGPathElement | null>(null);
  const percentRef = useRef<HTMLDivElement | null>(null);
  const bubbleRefs = useRef<(SVGCircleElement | null)[]>([null, null, null, null]);

  useEffect(() => {
    let rafId = 0;
    let holdTimer = 0;
    let startTs: number | null = null;
    let cancelled = false;

    const step = (ts: number) => {
      if (cancelled) return;
      if (startTs === null) startTs = ts;
      const elapsed = ts - startTs;
      const progress = Math.min(elapsed / DURATION_MS, 1);
      const eased = 1 - Math.pow(1 - progress, 2);
      const t = elapsed / 1000;

      const y = BOTTOM_Y - (BOTTOM_Y - TOP_Y) * eased;
      liquidRef.current?.setAttribute("transform", `translate(0,${y.toFixed(2)})`);
      waveBackRef.current?.setAttribute("d", buildWavePath(t, 9, 38, -3));
      waveFrontRef.current?.setAttribute("d", buildWavePath(t, 7, 30, 4));

      bubbleRefs.current.forEach((b, i) => {
        if (!b) return;
        const rise = (t * (40 + i * 12) + i * 60) % 220;
        b.setAttribute("cy", (260 - rise).toFixed(1));
      });

      if (percentRef.current) {
        percentRef.current.textContent = `${Math.round(eased * 100)}%`;
      }

      if (progress < 1) {
        rafId = window.requestAnimationFrame(step);
      } else {
        holdTimer = window.setTimeout(() => {
          if (!cancelled) setAnimDone(true);
        }, HOLD_MS);
      }
    };

    rafId = window.requestAnimationFrame(step);
    return () => {
      cancelled = true;
      window.cancelAnimationFrame(rafId);
      if (holdTimer) window.clearTimeout(holdTimer);
    };
  }, []);

  useEffect(() => {
    if (!animDone || !ready) return;
    setHiding(true);
    const timer = window.setTimeout(() => {
      onFinishedRef.current();
    }, FADE_MS);
    return () => window.clearTimeout(timer);
  }, [animDone, ready]);

  return (
    <div
      style={{
        position: "fixed",
        inset: 0,
        background: "#0b0506",
        display: "flex",
        flexDirection: "column",
        alignItems: "center",
        justifyContent: "center",
        gap: 20,
        zIndex: 9999,
        opacity: hiding ? 0 : 1,
        visibility: hiding ? "hidden" : "visible",
        transition: `opacity ${FADE_MS}ms ease, visibility ${FADE_MS}ms ease`,
        pointerEvents: hiding ? "none" : "auto"
      }}
    >
      <svg
        viewBox="0 0 760 220"
        xmlns="http://www.w3.org/2000/svg"
        style={{ width: "min(90vw, 760px)", height: "auto", overflow: "visible" }}
      >
        <defs>
          <clipPath id="klyroWinLetterClip">
            <text
              x="380"
              y="170"
              textAnchor="middle"
              style={{
                fontFamily: "'Segoe UI', Roboto, Arial, sans-serif",
                fontWeight: 900,
                fontSize: 150,
                letterSpacing: 10
              }}
            >
              KLYRO
            </text>
          </clipPath>
        </defs>

        <text
          x="380"
          y="170"
          textAnchor="middle"
          style={{
            fontFamily: "'Segoe UI', Roboto, Arial, sans-serif",
            fontWeight: 900,
            fontSize: 150,
            letterSpacing: 10,
            fill: "#1a0809",
            stroke: "#6b1a1f",
            strokeWidth: 2
          }}
        >
          KLYRO
        </text>

        <g clipPath="url(#klyroWinLetterClip)">
          <g ref={liquidRef} transform={`translate(0,${BOTTOM_Y})`}>
            <path ref={waveBackRef} fill="#8b0000" opacity={0.85} d="" />
            <path ref={waveFrontRef} fill="#ff2a2a" d="" />
            <circle
              ref={(el) => {
                bubbleRefs.current[0] = el;
              }}
              cx="140"
              cy="260"
              r="5"
              fill="rgba(255,255,255,0.35)"
            />
            <circle
              ref={(el) => {
                bubbleRefs.current[1] = el;
              }}
              cx="300"
              cy="260"
              r="7"
              fill="rgba(255,255,255,0.35)"
            />
            <circle
              ref={(el) => {
                bubbleRefs.current[2] = el;
              }}
              cx="460"
              cy="260"
              r="4"
              fill="rgba(255,255,255,0.35)"
            />
            <circle
              ref={(el) => {
                bubbleRefs.current[3] = el;
              }}
              cx="620"
              cy="260"
              r="6"
              fill="rgba(255,255,255,0.35)"
            />
          </g>
        </g>
      </svg>

      <div
        ref={percentRef}
        style={{
          color: "#a86a6a",
          fontSize: "1rem",
          letterSpacing: "4px",
          fontFamily: "'Segoe UI', Roboto, Arial, sans-serif",
          fontVariantNumeric: "tabular-nums"
        }}
      >
        0%
      </div>
    </div>
  );
};
