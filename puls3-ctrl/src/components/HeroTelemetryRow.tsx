"use client";

import { Clock, Flame, Radio, Shield } from "lucide-react";
import { formatDurationMs, formatRelativeTime } from "@/lib/format";
import type { DeviceStatus, RealtimeState } from "@/lib/types";

interface HeroTelemetryRowProps {
  activeDevice: DeviceStatus | null;
  nowMs: number | null;
  totalScreenTimeMs: number;
  activeAppsTodayCount: number;
  topAppName: string | null;
  blockedCount: number;
  totalAppsCount: number;
  realtimeState: RealtimeState;
  deepFocusActive: boolean;
  deepFocusBusy: boolean;
  deepFocusTargetCount: number;
  onToggleDeepFocus: () => void;
}

export function HeroTelemetryRow({
  activeDevice,
  nowMs,
  totalScreenTimeMs,
  activeAppsTodayCount,
  topAppName,
  blockedCount,
  totalAppsCount,
  realtimeState,
  deepFocusActive,
  deepFocusBusy,
  deepFocusTargetCount,
  onToggleDeepFocus,
}: HeroTelemetryRowProps) {
  const activeName =
    activeDevice?.active_app_label ||
    activeDevice?.active_package ||
    "Standby";

  return (
    <section className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
      {/* Card 1 — LIVE NOW */}
      <div className="deck-card flex flex-col justify-between p-5">
        <div className="flex items-center justify-between">
          <span className="font-mono text-[10px] font-medium tracking-[0.14em] text-[#A1A1AA] uppercase">
            Live Now
          </span>
          <span
            className={`h-2 w-2 rounded-full ${
              activeDevice?.is_screen_on ? "bg-[#00FF9D]" : "bg-[#52525B]"
            }`}
          />
        </div>
        <div className="mt-4 min-w-0">
          <p className="truncate text-2xl font-bold tracking-tight text-[#FAFAFA]">
            {activeName}
          </p>
          <p className="mt-1 truncate font-mono text-xs text-[#52525B]">
            {activeDevice?.active_package || activeDevice?.device_id || "waiting for feed"}
          </p>
        </div>
        <div className="mt-4 flex items-center gap-1.5 font-mono text-[11px] text-[#A1A1AA]">
          <Clock className="h-3 w-3 text-[#52525B]" />
          <span>Updated {formatRelativeTime(activeDevice?.last_seen, nowMs)}</span>
        </div>
      </div>

      {/* Card 2 — SCREEN TIME TODAY */}
      <div className="deck-card flex flex-col justify-between p-5">
        <div className="flex items-center justify-between">
          <span className="font-mono text-[10px] font-medium tracking-[0.14em] text-[#A1A1AA] uppercase">
            Screen Time Today
          </span>
          <span className="font-mono text-[10px] text-[#00FF9D]">
            {activeAppsTodayCount} apps
          </span>
        </div>
        <div className="mt-4 min-w-0">
          <p className="font-mono text-3xl font-bold tracking-tight text-[#FAFAFA]">
            {formatDurationMs(totalScreenTimeMs)}
          </p>
          <p className="mt-1 truncate text-xs text-[#A1A1AA]">
            {topAppName ? (
              <>
                Top: <span className="font-medium text-[#FAFAFA]">{topAppName}</span>
              </>
            ) : (
              "No usage recorded yet"
            )}
          </p>
        </div>
        <div className="mt-4 font-mono text-[11px] text-[#52525B]">
          daily_usage · auto-synced
        </div>
      </div>

      {/* Card 3 — CONTROL SHIELD */}
      <div className="deck-card flex flex-col justify-between p-5">
        <div className="flex items-center justify-between">
          <span className="font-mono text-[10px] font-medium tracking-[0.14em] text-[#A1A1AA] uppercase">
            Control Shield
          </span>
          <Shield
            className={`h-3.5 w-3.5 ${
              blockedCount > 0 ? "text-[#FF3B5C]" : "text-[#52525B]"
            }`}
          />
        </div>
        <div className="mt-4">
          <p className="font-mono text-2xl font-bold tracking-tight text-[#FAFAFA]">
            <span className={blockedCount > 0 ? "text-[#FF3B5C]" : "text-[#FAFAFA]"}>
              {blockedCount}
            </span>{" "}
            <span className="font-sans text-lg font-semibold text-[#A1A1AA]">Blocked</span>
          </p>
          <p className="mt-1 font-mono text-xs text-[#52525B]">
            {totalAppsCount} installed apps tracked
          </p>
        </div>
        <div className="mt-4">
          <span
            className={`inline-flex items-center gap-1.5 rounded-full border px-2 py-0.5 font-mono text-[10px] font-semibold tracking-wider uppercase ${
              realtimeState === "LIVE"
                ? "border-[#00FF9D]/30 bg-[#00FF9D]/[0.08] text-[#00FF9D]"
                : "border-white/[0.08] bg-white/[0.03] text-[#A1A1AA]"
            }`}
          >
            <Radio className="h-3 w-3" />
            {realtimeState === "LIVE" ? "AUTO-SYNC LIVE" : realtimeState}
          </span>
        </div>
      </div>

      {/* Card 4 — FOCUS MODE */}
      <div className="deck-card flex flex-col justify-between p-5">
        <div className="flex items-center justify-between">
          <span className="font-mono text-[10px] font-medium tracking-[0.14em] text-[#A1A1AA] uppercase">
            Focus Mode
          </span>
          <Flame
            className={`h-3.5 w-3.5 ${
              deepFocusActive ? "text-[#FF3B5C]" : "text-[#52525B]"
            }`}
          />
        </div>
        <div className="mt-3">
          <p className="text-sm font-semibold text-[#FAFAFA]">
            {deepFocusActive ? "Deep Focus Engaged" : "Distraction Guard"}
          </p>
          <p className="mt-1 text-xs text-[#52525B]">
            {deepFocusTargetCount > 0
              ? `${deepFocusTargetCount} distraction app${deepFocusTargetCount === 1 ? "" : "s"} targeted`
              : "Tag apps in ⌘K or sync apps"}
          </p>
        </div>
        <button
          type="button"
          onClick={onToggleDeepFocus}
          disabled={deepFocusBusy}
          className={`mt-4 inline-flex h-9 w-full cursor-pointer items-center justify-center rounded-xl border text-xs font-semibold transition disabled:cursor-wait disabled:opacity-60 ${
            deepFocusActive
              ? "border-[#FF3B5C]/40 bg-[#FF3B5C]/15 text-[#FF3B5C] hover:bg-[#FF3B5C]/25"
              : "border-white/[0.12] bg-white/[0.05] text-[#FAFAFA] hover:border-[#00FF9D]/40 hover:bg-[#00FF9D]/[0.08] hover:text-[#00FF9D]"
          }`}
        >
          {deepFocusBusy
            ? "Applying…"
            : deepFocusActive
              ? "Exit Deep Focus"
              : "Deep Focus"}
        </button>
      </div>
    </section>
  );
}
