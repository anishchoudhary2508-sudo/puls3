"use client";

import Link from "next/link";
import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { SupabaseClient } from "@supabase/supabase-js";
import { getSupabaseClient } from "@/lib/supabase";
import type { AppLimit } from "@/lib/types";

// ============================================================================
// TYPES
// ============================================================================
interface DeviceStatus {
  device_id: string;
  device_name: string | null;
  is_screen_on: boolean;
  active_package: string | null;
  active_app_label: string | null;
  battery_level: number | null;
  is_charging: boolean | null;
  rustdesk_id: string | null;
  last_seen: string | null;
}

interface InstalledApp {
  device_id: string;
  package_name: string;
  app_name: string | null;
  install_date: string | null;
  granted_permissions: string[] | null;
  is_blocked: boolean;
  updated_at: string | null;
}

interface DailyUsageRow {
  device_id: string;
  usage_date: string;
  package_name: string;
  app_name: string | null;
  usage_ms: number;
  last_time_used: string | null;
}

interface ToastItem {
  id: number;
  title: string;
  subtitle: string;
  accent: "acid" | "coral" | "violet";
}

// ============================================================================
// CONSTANTS & CLEAN APP NAME MAPPING
// ============================================================================
const PREFERRED_DEVICE_ID = process.env.NEXT_PUBLIC_DEFAULT_DEVICE_ID?.trim() ?? "";
const LIMIT_PRESETS: ReadonlyArray<{ label: string; minutes: number }> = [
  { label: "30m", minutes: 30 },
  { label: "1h", minutes: 60 },
  { label: "2h", minutes: 120 },
  { label: "5h", minutes: 300 },
];
const DISTRACTION_PACKAGES = [
  "com.instagram.android",
  "com.google.android.youtube",
  "com.dts.freefiremax",
  "com.snapchat.android",
  "com.zhiliaoapp.musically",
];

const PACKAGE_LABEL_FALLBACK: Record<string, string> = {
  "com.dts.freefiremax": "Free Fire MAX",
  "com.instagram.android": "Instagram",
  "com.google.android.youtube": "YouTube",
  "com.whatsapp": "WhatsApp",
  "com.android.chrome": "Chrome",
  "com.google.android.gms": "Google Play Services",
  "com.android.vending": "Google Play Store",
  "com.puls3.agent": "Puls3Agent",
  "com.android.systemui": "System UI",
  "com.miui.home": "System Launcher",
  "com.snapchat.android": "Snapchat",
  "com.discord": "Discord",
  "org.telegram.messenger": "Telegram",
  "com.openai.chatgpt": "ChatGPT",
  "com.myairtelapp": "Airtel",
  "com.fampay.in": "FamApp",
  "com.flipkart.android": "Flipkart",
};

const APP_COLORS = ["#FF2A5F", "#8B5CF6", "#CCFF00", "#34D399", "#38BDF8", "#F97316"];

function colorForPackage(pkg: string): string {
  const p = pkg.toLowerCase();
  if (p.includes("instagram")) return "#FF2A5F";
  if (p.includes("youtube")) return "#EF4444";
  if (p.includes("whatsapp")) return "#22C55E";
  if (p.includes("chrome")) return "#38BDF8";
  if (p.includes("freefire") || p.includes("pubg") || p.includes("bgmi")) return "#CCFF00";
  if (p.includes("airtel")) return "#EF4444";
  if (p.includes("chatgpt") || p.includes("openai")) return "#10B981";
  if (p.includes("flipkart")) return "#3B82F6";
  if (p.includes("fampay")) return "#F59E0B";
  if (p.includes("puls3")) return "#CCFF00";
  if (p.includes("discord")) return "#8B5CF6";
  if (p.includes("telegram")) return "#38BDF8";
  if (p.includes("snapchat")) return "#FACC15";
  let hash = 0;
  for (let i = 0; i < pkg.length; i++) {
    hash = pkg.charCodeAt(i) + ((hash << 5) - hash);
  }
  return APP_COLORS[Math.abs(hash) % APP_COLORS.length];
}

// ============================================================================
// CUSTOM NATIVE SVG APP ICON LIBRARY (Zero External Broken Links)
// ============================================================================
function AppGlyph({ pkg, name, size = "w-6 h-6" }: { pkg: string; name: string; size?: string }) {
  const p = (pkg || "").toLowerCase();
  const n = (name || "").toLowerCase();

  // Instagram
  if (p.includes("instagram") || n.includes("instagram")) {
    return (
      <svg className={`${size} text-white`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <rect x="2" y="2" width="20" height="20" rx="5" />
        <circle cx="12" cy="12" r="4" />
        <circle cx="17.5" cy="6.5" r="1.2" fill="currentColor" />
      </svg>
    );
  }
  // YouTube
  if (p.includes("youtube") || n.includes("youtube")) {
    return (
      <svg className={`${size} text-white`} viewBox="0 0 24 24" fill="currentColor">
        <path d="M23.5 6.2a3 3 0 0 0-2.1-2.1C19.5 3.5 12 3.5 12 3.5s-7.5 0-9.4.6A3 3 0 0 0 .5 6.2 31.4 31.4 0 0 0 0 12a31.4 31.4 0 0 0 .5 5.8 3 3 0 0 0 2.1 2.1c1.9.6 9.4.6 9.4.6s7.5 0 9.4-.6a3 3 0 0 0 2.1-2.1c.5-1.9.5-5.8.5-5.8s0-3.9-.5-5.8zM9.6 15.6V8.4l6.3 3.6-6.3 3.6z" />
      </svg>
    );
  }
  // WhatsApp
  if (p.includes("whatsapp") || n.includes("whatsapp")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.3">
        <path d="M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8v.5z" />
      </svg>
    );
  }
  // Free Fire / Games
  if (p.includes("freefire") || p.includes("pubg") || p.includes("game")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.3">
        <polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2" />
      </svg>
    );
  }
  // Chrome / Browser
  if (p.includes("chrome") || n.includes("chrome") || n.includes("browser")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <circle cx="12" cy="12" r="10" />
        <circle cx="12" cy="12" r="4" />
        <line x1="21.17" y1="8" x2="12" y2="8" />
        <line x1="3.95" y1="6.06" x2="8.54" y2="14" />
        <line x1="10.88" y1="21.94" x2="15.46" y2="14" />
      </svg>
    );
  }
  // Airtel / Telecom
  if (p.includes("airtel") || n.includes("airtel") || p.includes("jio")) {
    return (
      <svg className={`${size} text-white`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.3">
        <path d="M5 12.55a11 11 0 0 1 14.08 0" />
        <path d="M1.42 9a16 16 0 0 1 21.16 0" />
        <path d="M8.53 16.11a6 6 0 0 1 6.95 0" />
        <circle cx="12" cy="20" r="1.2" fill="currentColor" />
      </svg>
    );
  }
  // ChatGPT / AI
  if (p.includes("chatgpt") || p.includes("openai") || n.includes("gemini")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <path d="M12 2l2.5 6.5L21 11l-6.5 2.5L12 20l-2.5-6.5L3 11l6.5-2.5L12 2z" />
      </svg>
    );
  }
  // Calculator
  if (p.includes("calculator") || n.includes("calculator")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <rect x="4" y="2" width="16" height="20" rx="2" />
        <line x1="8" y1="6" x2="16" y2="6" />
        <line x1="8" y1="12" x2="10" y2="12" />
        <line x1="14" y1="12" x2="16" y2="12" />
        <line x1="8" y1="17" x2="10" y2="17" />
        <line x1="14" y1="17" x2="16" y2="17" />
      </svg>
    );
  }
  // Calendar
  if (p.includes("calendar") || n.includes("calendar")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <rect x="3" y="4" width="18" height="18" rx="2" />
        <line x1="16" y1="2" x2="16" y2="6" />
        <line x1="8" y1="2" x2="8" y2="6" />
        <line x1="3" y1="10" x2="21" y2="10" />
      </svg>
    );
  }
  // Clock
  if (p.includes("clock") || n.includes("clock")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <circle cx="12" cy="12" r="10" />
        <polyline points="12 6 12 12 16 14" />
      </svg>
    );
  }
  // Compass
  if (p.includes("compass") || n.includes("compass")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <circle cx="12" cy="12" r="10" />
        <polygon points="16.24 7.76 14.12 14.12 7.76 16.24 9.88 9.88 16.24 7.76" />
      </svg>
    );
  }
  // Flipkart / Shopping
  if (p.includes("flipkart") || p.includes("amazon") || n.includes("shop")) {
    return (
      <svg className={`${size} text-white`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <path d="M6 2L3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4z" />
        <line x1="3" y1="6" x2="21" y2="6" />
        <path d="M16 10a4 4 0 0 1-8 0" />
      </svg>
    );
  }
  // FamApp / Payments
  if (p.includes("fampay") || p.includes("pay") || p.includes("upi")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <rect x="2" y="5" width="20" height="14" rx="2" />
        <line x1="2" y1="10" x2="22" y2="10" />
      </svg>
    );
  }
  // Phone / Dialer
  if (p.includes("dialer") || p.includes("incallui") || n === "phone") {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <path d="M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.12.96.36 1.9.7 2.81a2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45c.91.34 1.85.58 2.81.7A2 2 0 0 1 22 16.92z" />
      </svg>
    );
  }
  // Camera
  if (p.includes("camera") || n.includes("camera")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <path d="M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z" />
        <circle cx="12" cy="13" r="4" />
      </svg>
    );
  }
  // Play Store
  if (p.includes("vending") || n.includes("play store")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
        <polygon points="5 3 19 12 5 21 5 3" />
      </svg>
    );
  }
  // Puls3Agent
  if (p.includes("puls3")) {
    return (
      <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6">
        <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
      </svg>
    );
  }
  // Default crisp cyber-app icon
  return (
    <svg className={`${size} text-obsidian`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2">
      <rect x="3" y="3" width="7" height="7" rx="1.5" />
      <rect x="14" y="3" width="7" height="7" rx="1.5" />
      <rect x="14" y="14" width="7" height="7" rx="1.5" />
      <rect x="3" y="14" width="7" height="7" rx="1.5" />
    </svg>
  );
}

// ============================================================================
// UTILITY FUNCTIONS
// ============================================================================
function cleanAppName(
  pkg: string | null | undefined,
  rawName: string | null | undefined,
  appMap?: Map<string, string>
): string {
  const p = (pkg ?? "").trim();
  if (p && appMap?.has(p)) {
    const mapped = appMap.get(p)!;
    if (mapped && !mapped.includes(".")) return mapped;
  }
  if (rawName && rawName.trim() && !rawName.includes(".")) {
    return rawName.trim();
  }
  if (p && PACKAGE_LABEL_FALLBACK[p]) return PACKAGE_LABEL_FALLBACK[p];
  if (rawName && rawName.trim()) return rawName.trim();
  if (p) {
    const last = p.split(".").pop() || p;
    return last.charAt(0).toUpperCase() + last.slice(1);
  }
  return "Idle";
}

function toLocalDateStr(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

function getLastNDates(n: number): string[] {
  const out: string[] = [];
  const now = new Date();
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(now);
    d.setDate(now.getDate() - i);
    out.push(toLocalDateStr(d));
  }
  return out;
}

function formatDurationMs(ms: number): string {
  const totalMins = Math.floor(Math.max(0, ms) / 60000);
  const h = Math.floor(totalMins / 60);
  const m = totalMins % 60;
  if (h > 0) return `${h}h ${m}m`;
  if (m > 0) return `${m}m`;
  const secs = Math.floor(Math.max(0, ms) / 1000);
  return secs > 0 ? `${secs}s` : "0m";
}

function formatShortDay(dateStr: string): string {
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(y, (m || 1) - 1, d || 1);
  return dt.toLocaleDateString("en-US", { weekday: "short" }).toUpperCase();
}

function formatDateLabel(dateStr: string, todayStr: string): string {
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(y, (m || 1) - 1, d || 1);
  const formatted = dt.toLocaleDateString("en-US", { month: "short", day: "numeric" });
  if (dateStr === todayStr) return `TODAY · ${formatted.toUpperCase()}`;
  const yest = new Date();
  yest.setDate(yest.getDate() - 1);
  if (dateStr === toLocalDateStr(yest)) return `YESTERDAY · ${formatted.toUpperCase()}`;
  return formatted.toUpperCase();
}

function formatRelativeAgo(iso: string | null, nowMs: number): string {
  if (!iso) return "never";
  const diffSec = Math.max(0, Math.floor((nowMs - new Date(iso).getTime()) / 1000));
  if (diffSec < 5) return "just now";
  if (diffSec < 60) return `${diffSec}s ago`;
  const mins = Math.floor(diffSec / 60);
  if (mins < 60) return `${mins}m ago`;
  return `${Math.floor(mins / 60)}h ago`;
}

function normalizePermissions(raw: unknown): string[] {
  if (Array.isArray(raw)) return raw.map(String);
  if (typeof raw === "string") {
    try {
      const parsed = JSON.parse(raw);
      return Array.isArray(parsed) ? parsed.map(String) : [];
    } catch {
      return [];
    }
  }
  return [];
}

function shortPermLabel(perm: string): string {
  const p = perm.toLowerCase();
  if (p.includes("camera")) return "CAM";
  if (p.includes("mic")) return "MIC";
  if (p.includes("loc")) return "LOC";
  if (p.includes("sms")) return "SMS";
  if (p.includes("contact")) return "CONTACTS";
  if (p.includes("storage") || p.includes("photo")) return "STORAGE";
  if (p.includes("phone")) return "PHONE";
  return perm.toUpperCase().slice(0, 8);
}

// ============================================================================
// LIGHTWEIGHT CARD WRAPPER (no per-pixel mousemove 3D tilt / layout thrash)
// ============================================================================
function TiltCard({
  children,
  className = "",
  shutterActive = false,
  index = 0,
}: {
  children: React.ReactNode;
  className?: string;
  shutterActive?: boolean;
  index?: number;
}) {
  return (
    <section
      style={{ ["--i" as string]: index }}
      className={`tilt-card pop-item ${shutterActive ? "shutter-sweep" : ""} ${className}`}
    >
      <div className="card-inner flex flex-col justify-between h-full">{children}</div>
    </section>
  );
}

// ============================================================================
// MEMOIZED LIST ROWS (prevents re-rendering unchanged rows every 5s poll)
// ============================================================================
const UsageAppRow = React.memo(function UsageAppRow({
  name,
  color,
  usageMs,
  pct,
  widthPct,
}: {
  name: string;
  color: string;
  usageMs: number;
  pct: number;
  widthPct: number;
}) {
  return (
    <div className="space-y-1.5 group">
      <div className="flex items-center justify-between text-xs font-bold">
        <span className="text-stark group-hover:text-acid transition-colors flex items-center gap-2 truncate">
          <span
            className="w-2.5 h-2.5 rounded-sm inline-block shrink-0"
            style={{ background: color }}
          />
          <span className="truncate">{name}</span>
        </span>
        <span className="text-zinc-400 shrink-0 ml-2">
          <strong className="text-stark">{formatDurationMs(usageMs)}</strong>
          <span className="text-[10px] text-zinc-500 ml-1">({pct}%)</span>
        </span>
      </div>
      <div className="w-full h-3 bg-obsidian border border-zinc-800 rounded-md overflow-hidden p-0.5">
        <div
          className="sheen-bar h-full rounded-sm transition-[width] duration-300 ease-out"
          style={{ width: `${widthPct}%`, background: color }}
        />
      </div>
    </div>
  );
});

const InstalledAppRow = React.memo(function InstalledAppRow({
  pkg,
  appName,
  isBlocked,
  perms,
  todayMs,
  limitMinutes,
  overrideDate,
  todayStr,
  isOverriding,
  isShuttered,
  onToggleBlock,
  onOpenLimitModal,
  onUnblockForToday,
}: {
  pkg: string;
  appName: string | null;
  isBlocked: boolean;
  perms: string[];
  todayMs: number;
  limitMinutes: number | null;
  overrideDate: string | null;
  todayStr: string;
  isOverriding: boolean;
  isShuttered: boolean;
  onToggleBlock: (pkg: string, nextBlocked: boolean) => void;
  onOpenLimitModal: (pkg: string) => void;
  onUnblockForToday: (pkg: string) => void;
}) {
  const name = cleanAppName(pkg, appName);
  const isCore = pkg === "com.puls3.agent";
  const color = colorForPackage(pkg);
  const usedMinutes = Math.floor(todayMs / 60_000);
  const hasLimit = limitMinutes !== null && limitMinutes > 0;
  const isOverriddenToday = hasLimit && overrideDate === todayStr;
  const isQuotaReached = hasLimit && usedMinutes >= limitMinutes && !isOverriddenToday;
  const quotaPct = hasLimit ? Math.min(100, Math.round((usedMinutes / limitMinutes) * 100)) : 0;

  return (
    <div
      className={`border-2 rounded-xl p-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-3 transition-colors ${
        isBlocked || isQuotaReached
          ? "border-coral bg-coral/10 shadow-[4px_4px_0px_#FF2A5F]"
          : isOverriddenToday
          ? "border-violet/70 bg-violet/5"
          : "border-zinc-800 bg-obsidian hover:border-zinc-600"
      } ${isShuttered ? "shutter-sweep" : ""}`}
    >
      <div className="flex items-center gap-3 min-w-0 flex-1">
        <div
          className="w-11 h-11 rounded-lg border-2 border-stark/80 flex items-center justify-center shrink-0"
          style={{ background: color }}
        >
          <AppGlyph pkg={pkg} name={name} size="w-6 h-6" />
        </div>
        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-2 flex-wrap">
            <h4
              className={`font-display font-extrabold text-sm truncate ${
                isBlocked || isQuotaReached ? "line-through text-coral" : "text-stark"
              }`}
            >
              {name}
            </h4>
            {perms.length >= 3 && (
              <span className="text-[9px] font-extrabold px-1.5 py-0.5 rounded bg-coral/20 text-coral border border-coral/50 uppercase">
                HIGH RISK
              </span>
            )}
            {isBlocked && (
              <span className="text-[9px] font-extrabold px-1.5 py-0.5 rounded bg-coral text-white uppercase">
                BLOCKED
              </span>
            )}
            {hasLimit && (
              <span
                className={`text-[9px] font-extrabold px-1.5 py-0.5 rounded border uppercase font-mono ${
                  isQuotaReached
                    ? "bg-coral/20 text-coral border-coral/60"
                    : isOverriddenToday
                    ? "bg-violet/20 text-violet border-violet/60"
                    : "bg-acid/10 text-acid border-acid/40"
                }`}
              >
                {usedMinutes}m / {limitMinutes}m
              </span>
            )}
            {isQuotaReached && (
              <span className="text-[9px] font-extrabold px-1.5 py-0.5 rounded bg-coral text-white uppercase">
                QUOTA REACHED
              </span>
            )}
            {isOverriddenToday && (
              <span className="text-[9px] font-extrabold px-1.5 py-0.5 rounded bg-violet text-white uppercase">
                OVERRIDE TODAY
              </span>
            )}
          </div>
          <p className="text-[11px] text-zinc-500 truncate mt-0.5">
            {pkg} • Today:{" "}
            <span className="text-zinc-300 font-bold">{formatDurationMs(todayMs)}</span>
          </p>
          {hasLimit && (
            <div className="h-1 w-full max-w-[220px] rounded-full bg-zinc-800 overflow-hidden mt-1.5">
              <div
                className={`h-full rounded-full transition-all ${
                  isQuotaReached ? "bg-coral" : isOverriddenToday ? "bg-violet" : "bg-acid"
                }`}
                style={{ width: `${quotaPct}%` }}
              />
            </div>
          )}
          {perms.length > 0 && (
            <div className="flex flex-wrap gap-1 mt-1.5">
              {perms.map((p) => (
                <span
                  key={p}
                  className="text-[9px] font-extrabold px-1.5 py-0.5 rounded bg-surface border border-zinc-700 text-zinc-300"
                >
                  {shortPermLabel(p)}
                </span>
              ))}
            </div>
          )}
        </div>
      </div>

      <div className="flex items-center justify-end flex-wrap gap-2 shrink-0">
        {isCore ? (
          <span className="px-3 py-1.5 rounded-lg text-xs font-extrabold uppercase bg-violet/20 text-violet border-2 border-violet">
            CORE
          </span>
        ) : (
          <>
            {isQuotaReached && (
              <button
                onClick={() => onUnblockForToday(pkg)}
                disabled={isOverriding}
                className="brutal-btn px-2.5 py-1.5 rounded-lg text-[10px] font-extrabold uppercase tracking-wide bg-violet text-white disabled:opacity-60"
              >
                {isOverriding ? "UNLOCKING..." : "Unblock for Today"}
              </button>
            )}
            <button
              onClick={() => onOpenLimitModal(pkg)}
              className="px-2.5 py-1.5 rounded-lg text-[10px] font-extrabold uppercase tracking-wide border-2 border-zinc-700 bg-surface text-zinc-200 hover:border-acid hover:text-acid transition-colors cursor-pointer"
            >
              {hasLimit ? "Edit Limit" : "Set Limit"}
            </button>
            <button
              onClick={() => onToggleBlock(pkg, !isBlocked)}
              className={`brutal-btn px-3.5 py-1.5 rounded-lg text-xs font-extrabold uppercase tracking-wide ${
                isBlocked ? "bg-coral text-white" : "bg-acid text-obsidian"
              }`}
            >
              {isBlocked ? "BLOCKED" : "ALLOWED"}
            </button>
          </>
        )}
      </div>
    </div>
  );
});

const EMPTY_PERMS: string[] = [];

function areDevicesEqual(prev: DeviceStatus[], next: DeviceStatus[]): boolean {
  if (prev.length !== next.length) return false;
  for (let i = 0; i < prev.length; i++) {
    const a = prev[i];
    const b = next[i];
    if (
      a.device_id !== b.device_id ||
      a.device_name !== b.device_name ||
      a.is_screen_on !== b.is_screen_on ||
      a.active_package !== b.active_package ||
      a.active_app_label !== b.active_app_label ||
      a.battery_level !== b.battery_level ||
      a.is_charging !== b.is_charging ||
      a.rustdesk_id !== b.rustdesk_id ||
      a.last_seen !== b.last_seen
    ) {
      return false;
    }
  }
  return true;
}

function areAppsEqual(prev: InstalledApp[], next: InstalledApp[]): boolean {
  if (prev.length !== next.length) return false;
  for (let i = 0; i < prev.length; i++) {
    const a = prev[i];
    const b = next[i];
    if (
      a.device_id !== b.device_id ||
      a.package_name !== b.package_name ||
      a.app_name !== b.app_name ||
      a.is_blocked !== b.is_blocked ||
      a.updated_at !== b.updated_at ||
      (a.granted_permissions?.length || 0) !== (b.granted_permissions?.length || 0)
    ) {
      return false;
    }
  }
  return true;
}

function areUsageRowsEqual(prev: DailyUsageRow[], next: DailyUsageRow[]): boolean {
  if (prev.length !== next.length) return false;
  for (let i = 0; i < prev.length; i++) {
    const a = prev[i];
    const b = next[i];
    if (
      a.usage_date !== b.usage_date ||
      a.package_name !== b.package_name ||
      a.usage_ms !== b.usage_ms ||
      a.app_name !== b.app_name
    ) {
      return false;
    }
  }
  return true;
}

function areAppLimitsEqual(prev: AppLimit[], next: AppLimit[]): boolean {
  if (prev.length !== next.length) return false;
  for (let i = 0; i < prev.length; i++) {
    const a = prev[i];
    const b = next[i];
    if (
      a.device_id !== b.device_id ||
      a.package_name !== b.package_name ||
      a.daily_limit_minutes !== b.daily_limit_minutes ||
      a.override_date !== b.override_date ||
      a.updated_at !== b.updated_at
    ) {
      return false;
    }
  }
  return true;
}

// ============================================================================
// MAIN DASHBOARD CLIENT
// ============================================================================
export default function DashboardClient() {
  const supabaseRef = useRef<SupabaseClient | null>(null);
  const bgCanvasRef = useRef<HTMLCanvasElement>(null);
  const fxCanvasRef = useRef<HTMLCanvasElement>(null);
  const ekgCanvasRef = useRef<HTMLCanvasElement>(null);
  const magneticBtnRef = useRef<HTMLButtonElement>(null);
  const ekgSpikeRef = useRef<number>(0);
  const screenOnRef = useRef<boolean>(true);
  const selectedDateRef = useRef<string>("");
  const effectiveDeviceIdRef = useRef<string>("");
  const appNameMapRef = useRef<Map<string, string>>(new Map());
  const appLimitsMapRef = useRef<Map<string, AppLimit>>(new Map());
  const activePkgRef = useRef<string>("");

  // Boot Sequence State
  const [bootDone, setBootDone] = useState<boolean>(false);
  const [bootOut, setBootOut] = useState<boolean>(false);
  const [bootPct, setBootPct] = useState<number>(0);
  const [bootLogs, setBootLogs] = useState<string[]>([]);

  // Telemetry State
  const [devices, setDevices] = useState<DeviceStatus[]>([]);
  const [selectedDeviceId, setSelectedDeviceId] = useState<string>(PREFERRED_DEVICE_ID);
  const [installedApps, setInstalledApps] = useState<InstalledApp[]>([]);
  const [appLimits, setAppLimits] = useState<AppLimit[]>([]);
  const [usageRows, setUsageRows] = useState<DailyUsageRow[]>([]);
  const [realtimeLive, setRealtimeLive] = useState<boolean>(false);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());

  // Usage History State (7-Day Digital Wellbeing + 30-Day Monthly)
  const todayStr = useMemo(() => toLocalDateStr(new Date()), []);
  const [usageView, setUsageView] = useState<"7d" | "month">("7d");
  const [selectedDate, setSelectedDate] = useState<string>(todayStr);

  // Apps Filter State
  const [appFilter, setAppFilter] = useState<"all" | "blocked" | "highrisk" | "sensitive">("all");
  const [appSearch, setAppSearch] = useState<string>("");

  // Upgrade FX States (Glitch, Shake, Stamp, Flash, Shutter)
  const [titleGlitch, setTitleGlitch] = useState<boolean>(false);
  const [shaking, setShaking] = useState<boolean>(false);
  const [heroShutter, setHeroShutter] = useState<boolean>(false);
  const [lockSlamKey, setLockSlamKey] = useState<number>(0);
  const [shutteredPkg, setShutteredPkg] = useState<string | null>(null);
  const [stampState, setStampState] = useState<{ text: string; tone: "coral" | "acid"; key: number } | null>(null);
  const [flashKey, setFlashKey] = useState<number>(0);
  const [scrambledAppTitle, setScrambledAppTitle] = useState<string>("Syncing...");
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const [rustdeskOpen, setRustdeskOpen] = useState<boolean>(false);
  const [limitModalPkg, setLimitModalPkg] = useState<string | null>(null);
  const [limitInputMinutes, setLimitInputMinutes] = useState<string>("60");
  const [savingLimit, setSavingLimit] = useState<boolean>(false);
  const [overridingPkg, setOverridingPkg] = useState<string | null>(null);
  const [terminalLines, setTerminalLines] = useState<{ text: string; cls: string }[]>([]);

  useEffect(() => {
    supabaseRef.current = getSupabaseClient();
  }, []);

  // Boot Sequence Effect (1.4s -> Iris Wipe -> Staggered Pop-in)
  const finishBoot = useCallback(() => {
    setBootPct(100);
    setBootOut(true);
    setTimeout(() => setBootDone(true), 920);
  }, []);

  useEffect(() => {
    const lines = [
      "linking Android telemetry...",
      "accessibility guard: armed",
      "rustdesk bridge: ready",
      "supabase realtime: live",
    ];
    const start = performance.now();
    const duration = 1400;
    let rafId = 0;
    let finished = false;

    const tick = (now: number) => {
      if (finished) return;
      const t = Math.min(1, (now - start) / duration);
      const eased = 1 - Math.pow(1 - t, 3);
      setBootPct(Math.round(eased * 100));
      setBootLogs(lines.slice(0, Math.ceil(t * lines.length)));
      if (t < 1) {
        rafId = requestAnimationFrame(tick);
      } else {
        finished = true;
        finishBoot();
      }
    };

    rafId = requestAnimationFrame(tick);
    const onKey = () => {
      if (!finished) {
        finished = true;
        finishBoot();
      }
    };
    window.addEventListener("keydown", onKey, { once: true });
    return () => {
      cancelAnimationFrame(rafId);
      window.removeEventListener("keydown", onKey);
    };
  }, [finishBoot]);

  // Periodic Title Glitch every 7s
  useEffect(() => {
    const id = setInterval(() => {
      setTitleGlitch(true);
      setTimeout(() => setTitleGlitch(false), 360);
    }, 7000);
    return () => clearInterval(id);
  }, []);

  // Stamp & Chromatic Flash triggers
  const triggerStamp = useCallback((text: string, tone: "coral" | "acid", withFlash = false) => {
    setStampState({ text, tone, key: Date.now() });
    if (withFlash) setFlashKey((k) => k + 1);
    setTimeout(() => {
      setStampState((prev) => (prev && Date.now() - prev.key >= 1100 ? null : prev));
    }, 1200);
  }, []);

  const pushToast = useCallback(
    (title: string, subtitle: string, accent: "acid" | "coral" | "violet" = "acid") => {
      const id = Date.now() + Math.floor(Math.random() * 1000);
      setToasts((prev) => [...prev.slice(-3), { id, title, subtitle, accent }]);
      setTimeout(() => {
        setToasts((prev) => prev.filter((t) => t.id !== id));
      }, 3300);
    },
    []
  );

  const triggerMicroShake = useCallback(() => {
    setShaking(false);
    requestAnimationFrame(() => {
      setShaking(true);
      setTimeout(() => setShaking(false), 360);
    });
  }, []);

  // Active Device
  const activeDevice = useMemo(() => {
    return devices.find((d) => d.device_id === selectedDeviceId) || devices[0] || null;
  }, [devices, selectedDeviceId]);

  const effectiveDeviceId = activeDevice?.device_id || selectedDeviceId;

  useEffect(() => {
    screenOnRef.current = activeDevice?.is_screen_on ?? false;
  }, [activeDevice?.is_screen_on]);

  const appNameMap = useMemo(() => {
    const map = new Map<string, string>();
    installedApps.forEach((a) => {
      if (a.package_name && a.app_name) map.set(a.package_name, a.app_name);
    });
    return map;
  }, [installedApps]);

  const appLimitsMap = useMemo(() => {
    const map = new Map<string, AppLimit>();
    appLimits.forEach((limit) => {
      if (limit.package_name) map.set(limit.package_name, limit);
    });
    return map;
  }, [appLimits]);

  const activePkg = activeDevice?.active_package || "";
  useEffect(() => {
    selectedDateRef.current = selectedDate;
    effectiveDeviceIdRef.current = effectiveDeviceId;
    appNameMapRef.current = appNameMap;
    appLimitsMapRef.current = appLimitsMap;
    activePkgRef.current = activePkg;
  }, [activePkg, appLimitsMap, appNameMap, effectiveDeviceId, selectedDate]);
  const activeInstalledRecord = useMemo(
    () => installedApps.find((a) => a.package_name === activePkg) || null,
    [installedApps, activePkg]
  );
  const activeAppDisplayName = useMemo(() => {
    if (!activeDevice) return "Connecting...";
    if (!activeDevice.is_screen_on) return "Screen Off";
    if (activeInstalledRecord?.is_blocked) return "BLOCKED";
    return cleanAppName(activePkg, activeDevice.active_app_label, appNameMap);
  }, [activeDevice, activeInstalledRecord, activePkg, appNameMap]);

  // Cyber-Decrypt Text Scramble
  useEffect(() => {
    const glyphs = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789#$%&@*!";
    let iter = 0;
    const target = activeAppDisplayName;
    const timer = setInterval(() => {
      setScrambledAppTitle(
        target
          .split("")
          .map((ch, idx) => {
            if (ch === " ") return " ";
            if (idx < iter) return target[idx];
            return glyphs[Math.floor(Math.random() * glyphs.length)];
          })
          .join("")
      );
      iter += 0.7;
      if (iter >= target.length) {
        clearInterval(timer);
        setScrambledAppTitle(target);
      }
    }, 26);
    return () => clearInterval(timer);
  }, [activeAppDisplayName]);

  useEffect(() => {
    const id = setInterval(() => setNowMs(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);

  // ============================================================================
  // 60FPS FX CANVAS: CURSOR COMET TRAIL + CLICK BURSTS
  // ============================================================================
  useEffect(() => {
    const cv = fxCanvasRef.current;
    if (!cv) return;
    const cx = cv.getContext("2d");
    if (!cx) return;

    type FxParticle = {
      x: number;
      y: number;
      vx: number;
      vy: number;
      g: number;
      r: number;
      rot: number;
      vr: number;
      life: number;
      d: number;
      c: string;
      sq?: boolean;
      trail?: boolean;
    };

    const P: FxParticle[] = [];
    let running = false;
    let W = 0;
    let H = 0;
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    const COLS = ["#CCFF00", "#FF2A5F", "#8B5CF6"];

    const resize = () => {
      W = window.innerWidth;
      H = window.innerHeight;
      cv.width = W * dpr;
      cv.height = H * dpr;
      cx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();

    const loop = () => {
      cx.clearRect(0, 0, W, H);
      for (let i = P.length - 1; i >= 0; i--) {
        const p = P[i];
        p.x += p.vx;
        p.y += p.vy;
        p.vy += p.g;
        p.vx *= 0.985;
        p.rot += p.vr;
        p.life -= p.d;
        if (p.life <= 0) {
          P.splice(i, 1);
          continue;
        }
        cx.globalAlpha = p.life;
        cx.fillStyle = p.c;
        if (p.trail) {
          cx.beginPath();
          cx.arc(p.x, p.y, p.r * p.life, 0, Math.PI * 2);
          cx.fill();
        } else {
          cx.save();
          cx.translate(p.x, p.y);
          cx.rotate(p.rot);
          if (p.sq) cx.fillRect(-p.r, -p.r, p.r * 2, p.r * 2);
          else {
            cx.beginPath();
            cx.arc(0, 0, p.r, 0, Math.PI * 2);
            cx.fill();
          }
          cx.restore();
        }
      }
      cx.globalAlpha = 1;
      if (P.length) {
        requestAnimationFrame(loop);
      } else {
        running = false;
        cx.clearRect(0, 0, W, H);
      }
    };

    const add = (p: FxParticle) => {
      P.push(p);
      if (!running) {
        running = true;
        requestAnimationFrame(loop);
      }
    };

  const onMove = undefined;

    const onDown = (e: PointerEvent) => {
      const target = e.target as HTMLElement | null;
      const btn = target?.closest("button,a");
      if (!btn) return;
      const cls = btn.className || "";
      const palette = /coral/.test(cls)
        ? ["#FF2A5F", "#FFFFFF", "#CCFF00"]
        : /violet/.test(cls)
        ? ["#8B5CF6", "#FFFFFF", "#CCFF00"]
        : ["#CCFF00", "#FFFFFF", "#8B5CF6"];
      for (let i = 0; i < 12; i++) {
        const a = Math.random() * Math.PI * 2;
        const s = 2 + Math.random() * 4.5;
        add({
          x: e.clientX,
          y: e.clientY,
          vx: Math.cos(a) * s,
          vy: Math.sin(a) * s - 2,
          g: 0.22,
          r: 2.5 + Math.random() * 3,
          rot: Math.random() * 6,
          vr: (Math.random() - 0.5) * 0.4,
          life: 1,
          d: 0.03 + Math.random() * 0.02,
          c: palette[i % palette.length],
          sq: i % 2 === 0,
        });
      }
    };

    void onMove;
    window.addEventListener("resize", resize);
    document.addEventListener("pointerdown", onDown, true);
    return () => {
      window.removeEventListener("resize", resize);
      document.removeEventListener("pointerdown", onDown, true);
    };
  }, []);

  // ============================================================================
  // STATIC LIGHTWEIGHT DOT-GRID CANVAS (renders once on resize, zero 60fps loop)
  // ============================================================================
  useEffect(() => {
    const canvas = bgCanvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const renderStaticGrid = () => {
      const w = (canvas.width = window.innerWidth);
      const h = (canvas.height = window.innerHeight);
      ctx.clearRect(0, 0, w, h);
      const spacing = 36;
      ctx.fillStyle = "rgba(244, 244, 245, 0.055)";
      for (let x = 0; x < w; x += spacing) {
        for (let y = 0; y < h; y += spacing) {
          ctx.fillRect(x, y, 1.2, 1.2);
        }
      }
    };

    renderStaticGrid();
    window.addEventListener("resize", renderStaticGrid);
    return () => {
      window.removeEventListener("resize", renderStaticGrid);
    };
  }, []);

  // ============================================================================
  // THROTTLED LIVE EKG / HEARTBEAT MONITOR CANVAS (~8fps, no shadowBlur lag)
  // ============================================================================
  useEffect(() => {
    const canvas = ekgCanvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    let points: number[] = [];
    let phase = 0;

    const resize = () => {
      const rect = canvas.getBoundingClientRect();
      canvas.width = Math.max(200, Math.floor(rect.width));
      canvas.height = Math.max(56, Math.floor(rect.height));
      points = new Array(canvas.width).fill(canvas.height / 2);
    };

    const draw = () => {
      if (document.hidden) return;
      const w = canvas.width;
      const h = canvas.height;
      const mid = h / 2;
      const isOn = screenOnRef.current;

      phase += isOn ? 0.36 : 0.12;
      let y = mid;

      if (ekgSpikeRef.current > 0) {
        y = mid + (Math.random() - 0.5) * h * 0.85;
        ekgSpikeRef.current = Math.max(0, ekgSpikeRef.current - 3);
      } else if (isOn) {
        const cycle = phase % (Math.PI * 4);
        if (cycle > 1.4 && cycle < 1.8) y = mid - h * 0.38;
        else if (cycle >= 1.8 && cycle < 2.15) y = mid + h * 0.34;
        else if (cycle >= 2.15 && cycle < 2.5) y = mid - h * 0.14;
        else y = mid + Math.sin(phase * 1.5) * 2.5;
      } else {
        y = mid + Math.sin(phase) * 4;
      }

      for (let step = 0; step < 3; step++) {
        points.push(y);
        if (points.length > w) points.shift();
      }

      ctx.clearRect(0, 0, w, h);

      ctx.strokeStyle = "rgba(255,255,255,0.06)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(0, mid);
      ctx.lineTo(w, mid);
      ctx.stroke();

      const strokeColor =
        ekgSpikeRef.current > 0 ? "#FF2A5F" : isOn ? "#CCFF00" : "#8B5CF6";
      ctx.strokeStyle = strokeColor;
      ctx.lineWidth = 2;
      ctx.beginPath();
      for (let i = 0; i < points.length; i++) {
        if (i === 0) ctx.moveTo(i, points[i]);
        else ctx.lineTo(i, points[i]);
      }
      ctx.stroke();
    };

    resize();
    draw();
    window.addEventListener("resize", resize);
    const intervalId = window.setInterval(draw, 125);

    return () => {
      window.clearInterval(intervalId);
      window.removeEventListener("resize", resize);
    };
  }, []);

  // ============================================================================
  // SUPABASE BOUNDED FETCH + REALTIME + 5s SILENT POLLING FALLBACK
  // ============================================================================
  const fetchLiveData = useCallback(
    async (devId: string, isCancelled?: () => boolean) => {
      const sb = supabaseRef.current;
      if (!sb) return;

      const devRes = await sb
        .from("device_status")
        .select("*")
        .order("last_seen", { ascending: false })
        .limit(20);

      if (isCancelled?.()) return;

      if (devRes.data && devRes.data.length > 0) {
        const nextDevices = devRes.data as DeviceStatus[];
        setDevices((prev) => (areDevicesEqual(prev, nextDevices) ? prev : nextDevices));
        const hasCurrent = nextDevices.some((d) => d.device_id === devId);
        if (!hasCurrent) {
          setSelectedDeviceId(nextDevices[0].device_id);
        }
      }

      if (!devId) return;

      const [appsRes, usageRes, limitsRes] = await Promise.all([
        sb
          .from("installed_apps")
          .select("*")
          .eq("device_id", devId)
          .order("app_name", { ascending: true })
          .limit(100),
        sb
          .from("daily_usage")
          .select("*")
          .eq("device_id", devId)
          .eq("usage_date", todayStr)
          .order("usage_ms", { ascending: false })
          .limit(100),
        sb
          .from("app_limits")
          .select("device_id,package_name,daily_limit_minutes,override_date,updated_at")
          .eq("device_id", devId)
          .limit(200),
      ]);

      if (isCancelled?.()) return;

      if (appsRes.data) {
        const nextApps = appsRes.data.map((row) => ({
          ...(row as InstalledApp),
          granted_permissions: normalizePermissions(row.granted_permissions),
        }));
        setInstalledApps((prev) => (areAppsEqual(prev, nextApps) ? prev : nextApps));
      }

      if (usageRes.data) {
        const nextTodayRows = usageRes.data.map((row) => ({
          ...(row as DailyUsageRow),
          usage_ms: Number(row.usage_ms) || 0,
        }));
        setUsageRows((prev) => {
          const otherDates = prev.filter((r) => r.usage_date !== todayStr);
          const merged = [...otherDates, ...nextTodayRows];
          return areUsageRowsEqual(prev, merged) ? prev : merged;
        });
      }

      if (limitsRes.data) {
        const nextLimits = limitsRes.data.map((row) => ({
          device_id: String(row.device_id),
          package_name: String(row.package_name),
          daily_limit_minutes: Number(row.daily_limit_minutes) || 0,
          override_date: typeof row.override_date === "string" ? row.override_date : null,
          updated_at: typeof row.updated_at === "string" ? row.updated_at : null,
        }));
        setAppLimits((prev) => (areAppLimitsEqual(prev, nextLimits) ? prev : nextLimits));
      }
    },
    [todayStr]
  );

  // Initial 7-day usage fetch so all 7 day bars render immediately with proportional heights.
  const fetchInitial7DayUsage = useCallback(
    async (devId: string, isCancelled?: () => boolean) => {
      const sb = supabaseRef.current;
      if (!sb || !devId) return;

      const sevenDaysAgo = getLastNDates(7)[0];
      const { data } = await sb
        .from("daily_usage")
        .select("*")
        .eq("device_id", devId)
        .gte("usage_date", sevenDaysAgo)
        .order("usage_date", { ascending: false })
        .order("usage_ms", { ascending: false })
        .limit(700);

      if (isCancelled?.() || !data) return;
      const fetched = data.map((row) => ({
        ...(row as DailyUsageRow),
        usage_ms: Number(row.usage_ms) || 0,
      }));
      setUsageRows((prev) => {
        const fetchedDates = new Set(fetched.map((r) => r.usage_date));
        const keptOlderDates = prev.filter(
          (r) => r.usage_date < sevenDaysAgo && !fetchedDates.has(r.usage_date)
        );
        const merged = [...keptOlderDates, ...fetched];
        return areUsageRowsEqual(prev, merged) ? prev : merged;
      });
    },
    []
  );

  // Lazy-fetch a single older historical day (>7d) when the user picks it in Month view.
  useEffect(() => {
    const sevenDaysAgo = getLastNDates(7)[0];
    if (selectedDate >= sevenDaysAgo) return;
    const sb = supabaseRef.current;
    if (!sb) return;
    let cancelled = false;

    void (async () => {
      const { data } = await sb
        .from("daily_usage")
        .select("*")
        .eq("device_id", effectiveDeviceId)
        .eq("usage_date", selectedDate)
        .order("usage_ms", { ascending: false })
        .limit(100);
      if (cancelled || !data) return;
      const fetched = data.map((row) => ({
        ...(row as DailyUsageRow),
        usage_ms: Number(row.usage_ms) || 0,
      }));
      setUsageRows((prev) => {
        const otherDates = prev.filter((r) => r.usage_date !== selectedDate);
        const merged = [...otherDates, ...fetched];
        return areUsageRowsEqual(prev, merged) ? prev : merged;
      });
    })();

    return () => {
      cancelled = true;
    };
  }, [effectiveDeviceId, selectedDate]);

  useEffect(() => {
    let cancelled = false;
    const isCancelled = () => cancelled;
    void fetchLiveData(effectiveDeviceId, isCancelled);
    void fetchInitial7DayUsage(effectiveDeviceId, isCancelled);

    const sb = supabaseRef.current;
    if (!sb || !effectiveDeviceId) return () => {
      cancelled = true;
    };

    const channel = sb
      .channel(`puls3-hud-${effectiveDeviceId}`)
      .on(
        "postgres_changes",
        { event: "*", schema: "public", table: "device_status" },
        (payload) => {
          const updated = payload.new as DeviceStatus;
          if (!updated?.device_id) return;
          ekgSpikeRef.current = 12;
          setDevices((prev) => {
            const exists = prev.some((d) => d.device_id === updated.device_id);
            const next = exists
              ? prev.map((d) => (d.device_id === updated.device_id ? updated : d))
              : [updated, ...prev];
            return areDevicesEqual(prev, next) ? prev : next;
          });
        }
      )
      .on(
        "postgres_changes",
        {
          event: "*",
          schema: "public",
          table: "installed_apps",
          filter: `device_id=eq.${effectiveDeviceId}`,
        },
        (payload) => {
          const row = payload.new as InstalledApp;
          if (!row?.package_name) return;
          const normalized: InstalledApp = {
            ...row,
            granted_permissions: normalizePermissions(row.granted_permissions),
          };
          setInstalledApps((prev) => {
            const exists = prev.some((a) => a.package_name === normalized.package_name);
            const next = exists
              ? prev.map((a) =>
                  a.package_name === normalized.package_name ? normalized : a
                )
              : [normalized, ...prev];
            return areAppsEqual(prev, next) ? prev : next;
          });
        }
      )
      .on(
        "postgres_changes",
        {
          event: "*",
          schema: "public",
          table: "daily_usage",
          filter: `device_id=eq.${effectiveDeviceId}`,
        },
        (payload) => {
          const row = payload.new as DailyUsageRow;
          if (!row?.package_name || !row?.usage_date) return;
          if (row.usage_date !== todayStr && row.usage_date !== selectedDateRef.current) {
            return;
          }
          const normalized: DailyUsageRow = {
            ...row,
            usage_ms: Number(row.usage_ms) || 0,
          };
          setUsageRows((prev) => {
            const idx = prev.findIndex(
              (u) =>
                u.usage_date === normalized.usage_date &&
                u.package_name === normalized.package_name
            );
            if (idx >= 0) {
              if (prev[idx].usage_ms === normalized.usage_ms) return prev;
              const copy = [...prev];
              copy[idx] = normalized;
              return copy;
            }
            return [...prev, normalized];
          });
        }
      )
      .on(
        "postgres_changes",
        {
          event: "*",
          schema: "public",
          table: "app_limits",
          filter: `device_id=eq.${effectiveDeviceId}`,
        },
        (payload) => {
          if (payload.eventType === "DELETE") {
            const oldPkg = (payload.old as Partial<AppLimit> | null)?.package_name;
            if (!oldPkg) return;
            setAppLimits((prev) => prev.filter((l) => l.package_name !== oldPkg));
            return;
          }
          const row = payload.new as Partial<AppLimit> | null;
          if (!row?.package_name) return;
          const normalized: AppLimit = {
            device_id: row.device_id ? String(row.device_id) : effectiveDeviceId,
            package_name: String(row.package_name),
            daily_limit_minutes: Number(row.daily_limit_minutes) || 0,
            override_date: typeof row.override_date === "string" ? row.override_date : null,
            updated_at: typeof row.updated_at === "string" ? row.updated_at : null,
          };
          setAppLimits((prev) => {
            const exists = prev.some((l) => l.package_name === normalized.package_name);
            const next = exists
              ? prev.map((l) =>
                  l.package_name === normalized.package_name ? normalized : l
                )
              : [...prev, normalized];
            return areAppLimitsEqual(prev, next) ? prev : next;
          });
        }
      )
      .on(
        "postgres_changes",
        {
          event: "UPDATE",
          schema: "public",
          table: "remote_commands",
          filter: `device_id=eq.${effectiveDeviceId}`,
        },
        (payload) => {
          const cmd = payload.new as { command?: string; status?: string };
          if (cmd?.status === "DONE") {
            ekgSpikeRef.current = 18;
            pushToast(
              `COMMAND EXECUTED // ${cmd.command}`,
              "Confirmed by Puls3Agent on device.",
              "acid"
            );
          }
        }
      )
      .subscribe((status) => {
        if (!cancelled) {
          setRealtimeLive(status === "SUBSCRIBED");
        }
      });

    // Lightweight 5-second silent polling fallback (paused when tab is hidden).
    const pollIntervalId = window.setInterval(() => {
      if (!cancelled && !document.hidden) {
        void fetchLiveData(effectiveDeviceId, isCancelled);
      }
    }, 5_000);

    return () => {
      cancelled = true;
      window.clearInterval(pollIntervalId);
      void sb.removeChannel(channel);
    };
  }, [effectiveDeviceId, fetchInitial7DayUsage, fetchLiveData, pushToast, todayStr]);

  // ============================================================================
  // 7-DAY & 30-DAY USAGE AGGREGATION (SUM OF APP usage_ms ONLY)
  // ============================================================================
  const last7Dates = useMemo(() => getLastNDates(7), []);
  const last30Dates = useMemo(() => getLastNDates(30), []);

  const usageByDate = useMemo(() => {
    const map = new Map<string, { totalMs: number; apps: DailyUsageRow[] }>();
    for (const row of usageRows) {
      if (row.usage_ms <= 0) continue;
      const entry = map.get(row.usage_date) || { totalMs: 0, apps: [] };
      entry.totalMs += row.usage_ms;
      entry.apps.push(row);
      map.set(row.usage_date, entry);
    }
    for (const [, entry] of map) {
      entry.apps.sort((a, b) => b.usage_ms - a.usage_ms);
    }
    return map;
  }, [usageRows]);

  const selectedDayData = usageByDate.get(selectedDate) || { totalMs: 0, apps: [] };
  const max7DayMs = useMemo(
    () => Math.max(1, ...last7Dates.map((d) => usageByDate.get(d)?.totalMs || 0)),
    [last7Dates, usageByDate]
  );
  const max30DayMs = useMemo(
    () => Math.max(1, ...last30Dates.map((d) => usageByDate.get(d)?.totalMs || 0)),
    [last30Dates, usageByDate]
  );

  const todayUsageMap = useMemo(() => {
    const m = new Map<string, number>();
    const todayApps = usageByDate.get(todayStr)?.apps || [];
    for (const row of todayApps) {
      m.set(row.package_name, row.usage_ms);
    }
    return m;
  }, [usageByDate, todayStr]);

  // ============================================================================
  // REMOTE COMMANDS & ACTIONS
  // ============================================================================
  const sendLockScreen = async () => {
    const sb = supabaseRef.current;
    if (!sb) return;
    ekgSpikeRef.current = 24;
    triggerMicroShake();
    triggerStamp("PHONE LOCKED", "coral", true);
    const { error } = await sb.from("remote_commands").insert({
      device_id: effectiveDeviceId,
      command: "LOCK_SCREEN",
      status: "PENDING",
    });
    if (error) {
      pushToast("LOCK FAILED", error.message, "coral");
    } else {
      pushToast("LOCK COMMAND DISPATCHED", "Locking phone screen immediately...", "coral");
    }
  };

  const toggleBlockPackage = useCallback(async (pkg: string, nextBlocked: boolean) => {
    if (!pkg || pkg === "com.puls3.agent") {
      pushToast("PROTECTED CORE AGENT", "Puls3Agent cannot be blocked.", "violet");
      return;
    }
    const sb = supabaseRef.current;
    if (!sb) return;

    const label = cleanAppName(pkg, null, appNameMapRef.current);
    ekgSpikeRef.current = 20;

    triggerStamp(
      `${label} ${nextBlocked ? "BLOCKED" : "ALLOWED"}`,
      nextBlocked ? "coral" : "acid",
      nextBlocked
    );

    if (nextBlocked) {
      triggerMicroShake();
      setShutteredPkg(pkg);
      setTimeout(() => setShutteredPkg(null), 600);
      if (pkg === activePkgRef.current) {
        setHeroShutter(true);
        setLockSlamKey((k) => k + 1);
        setTimeout(() => setHeroShutter(false), 600);
      }
    }

    setInstalledApps((prev) =>
      prev.map((a) => (a.package_name === pkg ? { ...a, is_blocked: nextBlocked } : a))
    );

    const { error } = await sb
      .from("installed_apps")
      .update({ is_blocked: nextBlocked })
      .eq("device_id", effectiveDeviceIdRef.current)
      .eq("package_name", pkg);

    if (error) {
      setInstalledApps((prev) =>
        prev.map((a) => (a.package_name === pkg ? { ...a, is_blocked: !nextBlocked } : a))
      );
      pushToast("UPDATE FAILED", error.message, "coral");
    } else {
      pushToast(
        nextBlocked ? "COMMAND DISPATCHED // BLOCKED" : "ACCESS RESTORED // ALLOWED",
        `${label} ${nextBlocked ? "suspended by Device Owner MDM." : "is now allowed."}`,
        nextBlocked ? "coral" : "acid"
      );
    }
  }, [pushToast, triggerMicroShake, triggerStamp]);

  const openLimitModal = useCallback((pkg: string) => {
    const existing = appLimitsMapRef.current.get(pkg);
    setLimitInputMinutes(existing ? String(existing.daily_limit_minutes) : "60");
    setLimitModalPkg(pkg);
  }, []);

  const saveAppLimit = useCallback(
    async (pkg: string, rawMinutes: number) => {
      const sb = supabaseRef.current;
      const devId = effectiveDeviceIdRef.current;
      if (!sb || !devId || !pkg || pkg === "com.puls3.agent") return;

      const cleanMinutes = Math.floor(rawMinutes);
      if (!Number.isFinite(cleanMinutes) || cleanMinutes <= 0 || cleanMinutes > 1440) {
        pushToast("INVALID LIMIT", "Enter a daily limit between 1 and 1440 minutes.", "coral");
        return;
      }

      setSavingLimit(true);
      const updatedAt = new Date().toISOString();
      const label = cleanAppName(pkg, null, appNameMapRef.current);

      const { error } = await sb.from("app_limits").upsert(
        {
          device_id: devId,
          package_name: pkg,
          daily_limit_minutes: cleanMinutes,
          override_date: null,
          updated_at: updatedAt,
        },
        { onConflict: "device_id,package_name" }
      );
      setSavingLimit(false);

      if (error) {
        pushToast("LIMIT SAVE FAILED", error.message, "coral");
        return;
      }

      const nextRow: AppLimit = {
        device_id: devId,
        package_name: pkg,
        daily_limit_minutes: cleanMinutes,
        override_date: null,
        updated_at: updatedAt,
      };
      setAppLimits((prev) => {
        const exists = prev.some((l) => l.package_name === pkg);
        return exists
          ? prev.map((l) => (l.package_name === pkg ? nextRow : l))
          : [...prev, nextRow];
      });
      setLimitModalPkg(null);
      ekgSpikeRef.current = 14;
      pushToast(
        "DAILY LIMIT SAVED",
        `${label} capped at ${cleanMinutes}m/day.`,
        "acid"
      );
    },
    [pushToast]
  );

  const removeAppLimit = useCallback(
    async (pkg: string) => {
      const sb = supabaseRef.current;
      const devId = effectiveDeviceIdRef.current;
      if (!sb || !devId || !pkg) return;

      setSavingLimit(true);
      const label = cleanAppName(pkg, null, appNameMapRef.current);
      const { error } = await sb
        .from("app_limits")
        .delete()
        .eq("device_id", devId)
        .eq("package_name", pkg);
      setSavingLimit(false);

      if (error) {
        pushToast("REMOVE FAILED", error.message, "coral");
        return;
      }

      setAppLimits((prev) => prev.filter((l) => l.package_name !== pkg));
      setLimitModalPkg(null);
      pushToast("LIMIT REMOVED", `Daily quota cleared for ${label}.`, "violet");
    },
    [pushToast]
  );

  const unblockForToday = useCallback(
    async (pkg: string) => {
      const sb = supabaseRef.current;
      const devId = effectiveDeviceIdRef.current;
      if (!sb || !devId || !pkg || pkg === "com.puls3.agent") return;

      const today = toLocalDateStr(new Date());
      const updatedAt = new Date().toISOString();
      const label = cleanAppName(pkg, null, appNameMapRef.current);

      setOverridingPkg(pkg);
      try {
        const { error: limitErr } = await sb
          .from("app_limits")
          .update({ override_date: today, updated_at: updatedAt })
          .eq("device_id", devId)
          .eq("package_name", pkg);

        if (limitErr) {
          pushToast("OVERRIDE FAILED", limitErr.message, "coral");
          return;
        }

        setAppLimits((prev) =>
          prev.map((l) =>
            l.package_name === pkg
              ? { ...l, override_date: today, updated_at: updatedAt }
              : l
          )
        );

        const { error: cmdErr } = await sb.from("remote_commands").insert({
          device_id: devId,
          command: `UNBLOCK_APP:${pkg}`,
          status: "PENDING",
        });

        ekgSpikeRef.current = 18;
        if (cmdErr) {
          pushToast(
            "OVERRIDE SAVED // CMD FAILED",
            `override_date set to ${today}, but command failed: ${cmdErr.message}`,
            "coral"
          );
        } else {
          pushToast(
            "UNBLOCK FOR TODAY",
            `${label} overridden for ${today} & UNBLOCK_APP dispatched.`,
            "violet"
          );
        }
      } finally {
        setOverridingPkg((curr) => (curr === pkg ? null : curr));
      }
    },
    [pushToast]
  );

  useEffect(() => {
    if (!limitModalPkg) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !savingLimit) {
        setLimitModalPkg(null);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [limitModalPkg, savingLimit]);

  const installedDistractions = useMemo(
    () => installedApps.filter((a) => DISTRACTION_PACKAGES.includes(a.package_name)),
    [installedApps]
  );
  const isDeepFocusActive =
    installedDistractions.length > 0 && installedDistractions.every((a) => a.is_blocked);

  const toggleDeepFocus = async () => {
    const sb = supabaseRef.current;
    if (!sb || installedDistractions.length === 0) {
      pushToast("NO TARGET APPS", "No distraction apps found on device yet.", "violet");
      return;
    }
    const nextState = !isDeepFocusActive;
    const pkgs = installedDistractions.map((a) => a.package_name);
    ekgSpikeRef.current = 22;
    if (nextState) triggerMicroShake();
    triggerStamp(
      nextState ? "DEEP FOCUS ARMED" : "FOCUS DISARMED",
      nextState ? "coral" : "acid",
      nextState
    );

    setInstalledApps((prev) =>
      prev.map((a) => (pkgs.includes(a.package_name) ? { ...a, is_blocked: nextState } : a))
    );

    const { error } = await sb
      .from("installed_apps")
      .update({ is_blocked: nextState })
      .eq("device_id", effectiveDeviceId)
      .in("package_name", pkgs);

    if (error) {
      pushToast("DEEP FOCUS ERROR", error.message, "coral");
    } else {
      pushToast(
        nextState ? "DEEP FOCUS ARMED" : "DEEP FOCUS DISARMED",
        `${pkgs.length} distraction apps ${nextState ? "blocked" : "allowed"}.`,
        nextState ? "coral" : "acid"
      );
    }
  };

  const rustdeskId = activeDevice?.rustdesk_id?.trim() || "NOT SET";
  const cleanRustdeskHref =
    rustdeskId !== "NOT SET" ? `rustdesk://${rustdeskId.replace(/\s+/g, "")}` : "#";

  const copyRustDesk = async () => {
    if (rustdeskId === "NOT SET") {
      pushToast("NO RUSTDESK ID", "Set your RustDesk ID inside Puls3Agent on phone.", "violet");
      return;
    }
    try {
      await navigator.clipboard.writeText(rustdeskId.replace(/\s+/g, ""));
      pushToast("PEER ID COPIED", `${rustdeskId} copied to clipboard.`, "violet");
    } catch {
      pushToast("COPY FAILED", "Could not access clipboard.", "coral");
    }
  };

  const handleSignOut = async () => {
    const sb = getSupabaseClient();
    if (!sb) return;
    await sb.auth.signOut();
  };

  const openRustDeskModal = () => {
    setRustdeskOpen(true);
    setTerminalLines([]);
    const steps = [
      { t: 120, text: `[OK] Resolving Peer ID ${rustdeskId}...`, cls: "text-zinc-400" },
      { t: 550, text: "[OK] NAT Traversal & STUN Handshake Complete (19ms)...", cls: "text-violet" },
      { t: 1050, text: "[OK] Verifying Permanent E2E Access Key...", cls: "text-zinc-300" },
      { t: 1550, text: "[LIVE] H.264 Stream Ready — Unattended Control Armed.", cls: "text-acid font-extrabold" },
    ];
    steps.forEach((s) => {
      setTimeout(() => {
        setTerminalLines((prev) => [...prev, { text: s.text, cls: s.cls }]);
      }, s.t);
    });
  };

  const filteredApps = useMemo(() => {
    const q = appSearch.toLowerCase().trim();
    return installedApps.filter((app) => {
      const name = cleanAppName(app.package_name, app.app_name).toLowerCase();
      const pkg = app.package_name.toLowerCase();
      if (q && !name.includes(q) && !pkg.includes(q)) return false;
      const perms = app.granted_permissions || [];
      if (appFilter === "blocked") return app.is_blocked;
      if (appFilter === "highrisk") return perms.length >= 3;
      if (appFilter === "sensitive") return perms.length > 0;
      return true;
    });
  }, [installedApps, appSearch, appFilter]);

  const isScreenOn = activeDevice?.is_screen_on ?? false;
  const batteryPct = activeDevice?.battery_level ?? 0;
  const isCharging = activeDevice?.is_charging ?? false;
  const blockedCount = installedApps.filter((a) => a.is_blocked).length;

  return (
    <div className={`min-h-screen relative ${bootOut ? "hud-revealed" : ""}`}>
      {/* Drifting Aurora Blobs */}
      <div className="aurora" aria-hidden="true">
        <i />
        <i />
        <i />
      </div>

      {/* 60FPS Background Cyber-Grid Canvas */}
      <canvas
        ref={bgCanvasRef}
        className="fixed inset-0 w-full h-full z-0 pointer-events-none"
      />

      {/* 60FPS FX Canvas (Comet Trail + Click Bursts) */}
      <canvas
        ref={fxCanvasRef}
        className="fixed inset-0 w-full h-full z-[90] pointer-events-none"
      />

      {/* Chromatic Flash */}
      {flashKey > 0 && <div key={flashKey} className="hud-flash" aria-hidden="true" />}

      {/* Giant Slam Stamp */}
      {stampState && (
        <div
          key={stampState.key}
          className={`hud-stamp ${stampState.tone}`}
          aria-hidden="true"
        >
          {stampState.text}
        </div>
      )}

      {/* Boot Sequence Overlay */}
      {!bootDone && (
        <div
          onClick={finishBoot}
          className={`boot-overlay ${bootOut ? "out" : ""}`}
          aria-hidden="true"
        >
          <div className="boot-word" data-text="PULS3">
            PULS3
          </div>
          <div className="w-[min(420px,80vw)] h-3 border-2 border-acid p-[1px]">
            <div
              className="h-full bg-acid transition-all duration-75"
              style={{ width: `${bootPct}%` }}
            />
          </div>
          <div className="font-mono font-extrabold text-base text-acid">{bootPct}%</div>
          <pre className="font-mono text-xs leading-relaxed text-zinc-400 min-h-[6.4em] w-[min(420px,80vw)] m-0">
            {bootLogs.map((l) => `> ${l}`).join("\n")}
          </pre>
        </div>
      )}

      {/* Film-Grain Noise Overlay */}
      <div className="noise-layer" />

      {/* TOP KINETIC MARQUEE */}
      <div className="w-full bg-acid text-obsidian border-b-2 border-obsidian overflow-hidden py-1.5 select-none sticky top-0 z-40">
        <div className="marquee-track font-mono text-xs font-extrabold tracking-widest uppercase">
          {[0, 1].map((dup) => (
            <div key={dup} className="flex items-center">
              <span className="mx-6">
                ● LIVE LINK: {realtimeLive ? "AUTO-SYNC ACTIVE" : "CONNECTING..."}
              </span>
              <span className="mx-6">
                // DEVICE: {(activeDevice?.device_name || effectiveDeviceId).toUpperCase()}
              </span>
              <span className="mx-6">// ACCESSIBILITY GUARD: {blockedCount} BLOCKED</span>
              <span className="mx-6">// EKG TELEMETRY: 60FPS</span>
              <span className="mx-6">// HISTORY: 30-DAY WINDOW</span>
              <span className="mx-6">// E2E SUPABASE REALTIME</span>
            </div>
          ))}
        </div>
      </div>

      {/* MAIN HUD WRAPPER */}
      <div
        className={`max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6 pb-20 space-y-6 relative z-10 ${
          shaking ? "screen-shake" : ""
        }`}
      >
        {/* HEADER & LIVE CONTROL BAR */}
        <header
          style={{ ["--i" as string]: 0 }}
          className="pop-item flex flex-col xl:flex-row xl:items-center justify-between gap-4"
        >
          <div className="flex flex-wrap items-center gap-4">
            <div className="flex items-center gap-3">
              <div className="w-12 h-12 rounded-xl bg-acid border-2 border-stark flex items-center justify-center shadow-[4px_4px_0px_#FF2A5F]">
                <svg
                  className="w-7 h-7 text-obsidian"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.6"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                >
                  <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
                </svg>
              </div>
              <div>
                <div className="flex items-center gap-2.5">
                  <h1
                    data-text="PULS3 // CTRL"
                    className={`glitch-title ${
                      titleGlitch ? "g" : ""
                    } font-display text-2xl sm:text-3xl font-extrabold tracking-tight text-stark leading-none`}
                  >
                    PULS3 <span className="text-acid">//</span> CTRL
                  </h1>
                  <span className="w-2.5 h-2.5 rounded-full bg-acid text-acid radar-ring inline-block" />
                </div>
                <p className="text-[11px] text-zinc-400 tracking-widest uppercase mt-1">
                  CYBER-HUD // LIVE ANDROID TELEMETRY &amp; CONTROL
                </p>
              </div>
            </div>

            {/* Device Selector Pill */}
            <div className="flex items-center gap-2 bg-surface/90 border-2 border-zinc-700 rounded-xl px-3.5 py-2 text-xs font-bold text-stark shadow-[4px_4px_0px_#1A1A24]">
              <svg
                className="w-4 h-4 text-violet"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.2"
              >
                <rect x="5" y="2" width="14" height="20" rx="2" />
                <line x1="12" y1="18" x2="12.01" y2="18" />
              </svg>
              <select
                value={effectiveDeviceId}
                onChange={(e) => setSelectedDeviceId(e.target.value)}
                className="bg-transparent font-grotesk font-bold text-stark outline-none cursor-pointer"
              >
                {devices.length === 0 ? (
                  <option value={effectiveDeviceId} className="bg-obsidian">
                    {effectiveDeviceId}
                  </option>
                ) : (
                  devices.map((d) => (
                    <option key={d.device_id} value={d.device_id} className="bg-obsidian">
                      {d.device_name || d.device_id}
                    </option>
                  ))
                )}
              </select>
              <span className="px-1.5 py-0.5 text-[10px] rounded bg-acid/15 text-acid border border-acid/40">
                {realtimeLive ? "LIVE" : "INIT"}
              </span>
            </div>
          </div>

          {/* LIVE CONTROL DECK BAR */}
          <div className="flex flex-wrap items-center gap-2 bg-surface/95 border-2 border-violet rounded-2xl p-2 shadow-[5px_5px_0px_#8B5CF6]">
            <span className="text-[10px] font-extrabold uppercase tracking-widest text-violet px-2 flex items-center gap-1.5">
              <span className="w-2 h-2 rounded-full bg-acid status-pulse" />
              AUTO-SYNC
            </span>

            <a
              href="/puls3-agent.apk"
              download="puls3-agent.apk"
              className="brutal-btn bg-acid text-obsidian text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide inline-flex items-center gap-1.5 whitespace-nowrap"
            >
              <svg
                className="w-3.5 h-3.5 shrink-0"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.6"
                strokeLinecap="round"
                strokeLinejoin="round"
                aria-hidden="true"
              >
                <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
                <polyline points="7 10 12 15 17 10" />
                <line x1="12" y1="15" x2="12" y2="3" />
              </svg>
              Download Agent APK
            </a>

            <button
              onClick={toggleDeepFocus}
              className={`brutal-btn text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide ${
                isDeepFocusActive ? "bg-coral text-white" : "bg-violet text-white"
              }`}
            >
              {isDeepFocusActive ? "FOCUS: ARMED" : "DEEP FOCUS"}
            </button>

            <button
              onClick={sendLockScreen}
              className="brutal-btn bg-coral text-white text-xs font-extrabold px-3.5 py-1.5 rounded-lg uppercase tracking-wide"
            >
              LOCK PHONE
            </button>

            <Link
              href="/admin"
              className="brutal-btn bg-obsidian text-stark border-zinc-600 text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide whitespace-nowrap"
            >
              ADMIN
            </Link>

            <button
              type="button"
              onClick={() => void handleSignOut()}
              className="brutal-btn bg-surface text-zinc-300 hover:text-coral border-zinc-700 text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide whitespace-nowrap"
            >
              SIGN OUT
            </button>
          </div>
        </header>

        {/* TOP BENTO ROW */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* 01 // DEVICE TELEMETRY + LIVE EKG */}
          <TiltCard
            index={1}
            className={`lg:col-span-4 rounded-2xl p-5 ${
              isScreenOn ? "tilt-card-acid" : "tilt-card-violet"
            }`}
          >
            <div className="flex flex-col justify-between h-full gap-4">
              <div className="flex items-center justify-between">
                <span className="text-xs font-bold uppercase tracking-widest text-zinc-400">
                  01 // DEVICE TELEMETRY
                </span>
                <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-[11px] font-extrabold uppercase bg-acid/15 text-acid border border-acid">
                  <span className="w-2 h-2 rounded-full bg-acid status-pulse" />
                  {formatRelativeAgo(activeDevice?.last_seen ?? null, nowMs)}
                </span>
              </div>

              <div
                className={`rounded-xl bg-obsidian border-2 p-3.5 flex items-center justify-between transition-all duration-300 ${
                  isScreenOn ? "border-acid/40" : "border-violet/40"
                }`}
              >
                <div>
                  <p className="text-[10px] text-zinc-400 uppercase tracking-widest">
                    DISPLAY STATE
                  </p>
                  <h2
                    className={`font-display text-3xl font-extrabold tracking-tight mt-0.5 ${
                      isScreenOn ? "text-acid" : "text-violet"
                    }`}
                  >
                    {isScreenOn ? "SCREEN ON" : "SCREEN OFF"}
                  </h2>
                </div>
                <div
                  className={`w-11 h-11 rounded-xl border-2 flex items-center justify-center ${
                    isScreenOn
                      ? "bg-acid/15 border-acid text-acid"
                      : "bg-violet/15 border-violet text-violet"
                  }`}
                >
                  <svg
                    className="w-6 h-6"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.2"
                  >
                    <circle cx="12" cy="12" r="5" />
                    <line x1="12" y1="1" x2="12" y2="3" />
                    <line x1="12" y1="21" x2="12" y2="23" />
                    <line x1="1" y1="12" x2="3" y2="12" />
                    <line x1="21" y1="12" x2="23" y2="12" />
                  </svg>
                </div>
              </div>

              {/* LIVE 60FPS EKG CANVAS */}
              <div className="rounded-xl bg-obsidian border-2 border-zinc-800 p-2.5 relative overflow-hidden">
                <div className="flex items-center justify-between text-[10px] font-bold uppercase tracking-wider mb-1">
                  <span className="text-zinc-400">HEARTBEAT // EKG</span>
                  <span className={isScreenOn ? "text-acid" : "text-violet"}>
                    {isScreenOn ? "ACTIVE PULSE" : "STANDBY WAVE"}
                  </span>
                </div>
                <canvas ref={ekgCanvasRef} className="w-full h-16 block rounded" />
              </div>

              {/* Liquid-Sheen Battery Bar */}
              <div className="space-y-1.5">
                <div className="flex items-center justify-between text-xs font-bold">
                  <span className="text-zinc-300 flex items-center gap-1.5">
                    <svg className="w-4 h-4 text-acid" viewBox="0 0 24 24" fill="currentColor">
                      <path d="M13 2L3 14h7l-1 8 10-12h-7l1-8z" />
                    </svg>
                    BATTERY // {isCharging ? "CHARGING" : "DISCHARGING"}
                  </span>
                  <span className="text-acid font-extrabold">{batteryPct}%</span>
                </div>
                <div className="w-full h-4 bg-obsidian border-2 border-zinc-700 rounded-md overflow-hidden p-0.5">
                  <div
                    className="sheen-bar h-full bg-acid rounded-sm transition-all duration-700 ease-out"
                    style={{ width: `${Math.min(100, Math.max(4, batteryPct))}%` }}
                  />
                </div>
              </div>
            </div>
          </TiltCard>

          {/* 02 // LIVE RIGHT NOW HERO CARD (HOLOGRAPHIC SPINNING BORDER) */}
          <TiltCard
            index={2}
            shutterActive={heroShutter}
            className="lg:col-span-5 tilt-card-coral holo-card rounded-2xl p-5"
          >
            <div className="flex flex-col justify-between h-full gap-5">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2.5">
                  <span className="w-2.5 h-2.5 rounded-full bg-coral text-coral radar-ring inline-block" />
                  <span className="text-xs font-extrabold uppercase tracking-widest text-coral">
                    {!isScreenOn
                      ? "02 // STANDBY MODE"
                      : activeInstalledRecord?.is_blocked
                      ? "02 // ACCESS DENIED"
                      : "02 // LIVE RIGHT NOW"}
                  </span>
                </div>
                <span className="px-2.5 py-1 rounded-lg bg-obsidian border border-zinc-700 text-xs font-extrabold text-acid tracking-wider">
                  TODAY: {formatDurationMs(todayUsageMap.get(activePkg) || 0)}
                </span>
              </div>

              {/* Active App Box */}
              <div className="flex items-center gap-4 bg-obsidian border-2 border-zinc-800 rounded-xl p-4">
                <div
                  className="bob-icon w-16 h-16 rounded-xl border-2 border-stark flex items-center justify-center shrink-0 shadow-[4px_4px_0px_#CCFF00]"
                  style={{ background: colorForPackage(activePkg || "idle") }}
                >
                  <AppGlyph pkg={activePkg} name={activeAppDisplayName} size="w-8 h-8" />
                </div>
                <div className="min-w-0 flex-1">
                  <p className="text-[10px] uppercase tracking-widest text-zinc-400">
                    {isScreenOn ? "FOREGROUND PROCESS" : "DEVICE STANDBY // LOCKED"}
                  </p>
                  <h2 className="font-display text-2xl sm:text-3xl font-extrabold text-stark truncate tracking-tight">
                    {scrambledAppTitle}
                  </h2>
                  <p className="text-[11px] text-zinc-500 truncate mt-0.5">
                    {activePkg || "No active package"}
                  </p>
                </div>

                {/* 5-Bar Equalizer */}
                <div
                  className={`${
                    isScreenOn && !activeInstalledRecord?.is_blocked
                      ? "eq-active"
                      : "eq-idle"
                  } flex items-end gap-1.5 h-12 px-1 shrink-0`}
                >
                  <div className="eq-bar eq-b1 w-1.5 h-full bg-acid rounded-t-sm" />
                  <div className="eq-bar eq-b2 w-1.5 h-full bg-coral rounded-t-sm" />
                  <div className="eq-bar eq-b3 w-1.5 h-full bg-violet rounded-t-sm" />
                  <div className="eq-bar eq-b4 w-1.5 h-full bg-acid rounded-t-sm" />
                  <div className="eq-bar eq-b5 w-1.5 h-full bg-coral rounded-t-sm" />
                </div>
              </div>

              {/* Instant Block Panic Button */}
              <button
                onClick={() =>
                  toggleBlockPackage(
                    activePkg,
                    !(activeInstalledRecord?.is_blocked ?? false)
                  )
                }
                disabled={!activePkg || activePkg === "com.puls3.agent"}
                className="brutal-btn-coral w-full py-3.5 px-4 rounded-xl font-display font-extrabold text-sm sm:text-base tracking-wider uppercase flex items-center justify-center gap-2.5 disabled:opacity-50"
              >
                <span key={lockSlamKey} className={lockSlamKey > 0 ? "lock-slam" : ""}>
                  <svg
                    className="w-5 h-5"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.5"
                  >
                    <rect x="3" y="11" width="18" height="11" rx="2" ry="2" />
                    <path d="M7 11V7a5 5 0 0 1 10 0v4" />
                  </svg>
                </span>
                <span>
                  {activeInstalledRecord?.is_blocked
                    ? `UNBLOCK ${cleanAppName(activePkg, activeDevice?.active_app_label, appNameMap).toUpperCase()}`
                    : `INSTANT BLOCK ${cleanAppName(activePkg, activeDevice?.active_app_label, appNameMap).toUpperCase()}`}
                </span>
              </button>
            </div>
          </TiltCard>

          {/* 03 // RUSTDESK REMOTE CONTROL */}
          <TiltCard index={3} className="lg:col-span-3 tilt-card-violet rounded-2xl p-5">
            <div className="flex flex-col justify-between h-full gap-4">
              <div className="flex items-center justify-between">
                <span className="text-xs font-bold uppercase tracking-widest text-violet">
                  03 // RUSTDESK
                </span>
                <span className="text-[10px] font-extrabold px-2 py-0.5 rounded bg-violet/20 text-violet border border-violet/50">
                  {rustdeskId !== "NOT SET" ? "ARMED" : "UNSET"}
                </span>
              </div>

              {/* Wireframe Phone + Scan Beam */}
              <div className="flex items-center justify-center py-1">
                <div className="relative w-24 h-36 rounded-2xl border-2 border-violet bg-obsidian flex flex-col items-center justify-between p-2 shadow-[0_0_24px_rgba(139,92,246,0.22)] overflow-hidden">
                  <div className="w-8 h-1 rounded-full bg-zinc-700" />
                  <div className="w-full space-y-1.5 px-1 opacity-70">
                    <div className="h-3 w-full rounded bg-violet/25 border border-violet/50" />
                    <div className="grid grid-cols-2 gap-1">
                      <div className="h-6 rounded bg-acid/20 border border-acid/40" />
                      <div className="h-6 rounded bg-coral/20 border border-coral/40" />
                    </div>
                    <div className="h-8 w-full rounded bg-zinc-800 border border-zinc-700" />
                  </div>
                  <div className="w-10 h-1 rounded-full bg-violet/50" />
                  <div className="scan-beam absolute left-0 right-0 h-0.5 bg-acid shadow-[0_0_10px_#CCFF00]" />
                </div>
              </div>

              {/* Peer ID + Copy */}
              <div className="bg-obsidian border-2 border-zinc-800 rounded-xl p-2.5 flex items-center justify-between">
                <div className="min-w-0">
                  <p className="text-[9px] text-zinc-500 uppercase tracking-widest">PEER ID</p>
                  <p className="text-sm font-extrabold text-stark tracking-widest truncate">
                    {rustdeskId}
                  </p>
                </div>
                <button
                  onClick={copyRustDesk}
                  className="brutal-btn bg-zinc-800 hover:bg-acid hover:text-obsidian text-stark p-2 rounded-lg shrink-0"
                  title="Copy Peer ID"
                >
                  <svg
                    className="w-4 h-4"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.2"
                  >
                    <rect x="9" y="9" width="13" height="13" rx="2" ry="2" />
                    <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
                  </svg>
                </button>
              </div>

              {/* Magnetic Launch Button */}
              <button
                ref={magneticBtnRef}
                onMouseMove={(e) => {
                  const btn = magneticBtnRef.current;
                  if (!btn) return;
                  const rect = btn.getBoundingClientRect();
                  const dx = (e.clientX - (rect.left + rect.width / 2)) * 0.2;
                  const dy = (e.clientY - (rect.top + rect.height / 2)) * 0.25;
                  btn.style.transform = `translate(${dx}px, ${dy}px)`;
                }}
                onMouseLeave={() => {
                  if (magneticBtnRef.current) {
                    magneticBtnRef.current.style.transform = "translate(0px, 0px)";
                  }
                }}
                onClick={openRustDeskModal}
                className="magnetic-btn brutal-btn-violet w-full py-3 px-3 rounded-xl font-display font-extrabold text-xs sm:text-sm uppercase tracking-wider flex items-center justify-center gap-1.5"
              >
                <span>LAUNCH RUSTDESK</span>
                <span className="text-base leading-none">↗</span>
              </button>
            </div>
          </TiltCard>
        </div>

        {/* BOTTOM BENTO ROW */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* 04 // USAGE ANALYTICS (7-DAY DIGITAL WELLBEING + 30-DAY MONTH PICKER) */}
          <TiltCard index={4} className="lg:col-span-5 rounded-2xl p-5">
            <div className="flex flex-col gap-4 h-full">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-500">
                    04 // APP USAGE HISTORY
                  </span>
                  <h3 className="font-display text-xl font-extrabold text-stark">
                    USAGE ANALYTICS
                  </h3>
                </div>
                <div className="inline-flex bg-obsidian border-2 border-zinc-700 rounded-lg p-1">
                  <button
                    onClick={() => setUsageView("7d")}
                    className={`px-3 py-1 rounded text-xs font-extrabold uppercase transition-all cursor-pointer ${
                      usageView === "7d"
                        ? "bg-acid text-obsidian"
                        : "text-zinc-400 hover:text-stark"
                    }`}
                  >
                    7 Days
                  </button>
                  <button
                    onClick={() => setUsageView("month")}
                    className={`px-3 py-1 rounded text-xs font-extrabold uppercase transition-all cursor-pointer ${
                      usageView === "month"
                        ? "bg-acid text-obsidian"
                        : "text-zinc-400 hover:text-stark"
                    }`}
                  >
                    Month
                  </button>
                </div>
              </div>

              {/* Selected Day Total App Usage KPI */}
              <div className="bg-obsidian border-2 border-zinc-800 rounded-xl p-3.5 flex items-center justify-between">
                <div>
                  <p className="text-[10px] uppercase tracking-widest text-zinc-400">
                    TOTAL APP USAGE (SUMMED)
                  </p>
                  <p className="font-display text-2xl sm:text-3xl font-extrabold text-acid mt-0.5">
                    {formatDurationMs(selectedDayData.totalMs)}
                  </p>
                </div>
                <span className="text-[11px] font-bold px-2.5 py-1 rounded bg-surface border border-zinc-700 text-zinc-300">
                  {formatDateLabel(selectedDate, todayStr)}
                </span>
              </div>

              {/* 7-DAY BAR CHART OR 30-DAY MONTHLY GRID */}
              {usageView === "7d" ? (
                <div className="bg-obsidian border-2 border-zinc-800 rounded-xl p-3.5">
                  <div className="grid grid-cols-7 gap-2 items-end h-28">
                    {last7Dates.map((d) => {
                      const total = usageByDate.get(d)?.totalMs || 0;
                      const heightPct =
                        total > 0 ? Math.max(12, Math.round((total / max7DayMs) * 100)) : 6;
                      const isSel = d === selectedDate;
                      return (
                        <button
                          key={d}
                          onClick={() => setSelectedDate(d)}
                          className="flex flex-col items-center justify-end h-full gap-1.5 group cursor-pointer"
                          title={`${d}: ${formatDurationMs(total)}`}
                        >
                          <div className="w-full flex-1 flex items-end justify-center">
                            <div
                              className={`w-full max-w-[26px] rounded-t-md transition-all duration-500 ${
                                isSel
                                  ? "bg-acid shadow-[0_0_12px_rgba(204,255,0,0.5)] sheen-bar"
                                  : total > 0
                                  ? "bg-violet/70 group-hover:bg-acid/80"
                                  : "bg-zinc-800"
                              }`}
                              style={{ height: `${heightPct}%` }}
                            />
                          </div>
                          <span
                            className={`text-[10px] font-extrabold ${
                              isSel ? "text-acid" : "text-zinc-500 group-hover:text-stark"
                            }`}
                          >
                            {formatShortDay(d)}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              ) : (
                <div className="bg-obsidian border-2 border-zinc-800 rounded-xl p-3">
                  <div className="grid grid-cols-6 sm:grid-cols-10 gap-1.5">
                    {last30Dates.map((d) => {
                      const total = usageByDate.get(d)?.totalMs || 0;
                      const ratio = total / max30DayMs;
                      const isSel = d === selectedDate;
                      const dayNum = Number(d.split("-")[2]);
                      return (
                        <button
                          key={d}
                          onClick={() => setSelectedDate(d)}
                          title={`${d}: ${formatDurationMs(total)}`}
                          className={`p-1.5 rounded-lg border text-center transition-all cursor-pointer ${
                            isSel
                              ? "border-acid bg-acid text-obsidian font-extrabold"
                              : total > 0
                              ? "border-zinc-700 bg-surface text-stark hover:border-acid"
                              : "border-zinc-800/80 bg-obsidian text-zinc-600 hover:border-zinc-700"
                          }`}
                        >
                          <div className="text-[11px] leading-none">{dayNum}</div>
                          <div
                            className={`h-1 mt-1 rounded-full ${
                              isSel
                                ? "bg-obsidian"
                                : ratio > 0.6
                                ? "bg-coral"
                                : ratio > 0.25
                                ? "bg-acid"
                                : total > 0
                                ? "bg-violet"
                                : "bg-transparent"
                            }`}
                          />
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}

              {/* Per-App Breakdown for Selected Date */}
              <div className="space-y-3.5 max-h-[300px] overflow-y-auto pr-1">
                {selectedDayData.apps.length === 0 ? (
                  <div className="text-center py-8 text-xs text-zinc-500 border-2 border-dashed border-zinc-800 rounded-xl">
                    No app usage recorded for {selectedDate}.
                  </div>
                ) : (
                  selectedDayData.apps.slice(0, 10).map((row) => {
                    const maxAppMs = selectedDayData.apps[0]?.usage_ms || 1;
                    const pct =
                      selectedDayData.totalMs > 0
                        ? Math.round((row.usage_ms / selectedDayData.totalMs) * 100)
                        : 0;
                    const widthPct = Math.max(8, Math.round((row.usage_ms / maxAppMs) * 100));
                    const color = colorForPackage(row.package_name);
                    const name = cleanAppName(row.package_name, row.app_name, appNameMap);
                    return (
                      <UsageAppRow
                        key={row.package_name}
                        name={name}
                        color={color}
                        usageMs={row.usage_ms}
                        pct={pct}
                        widthPct={widthPct}
                      />
                    );
                  })
                )}
              </div>
            </div>
          </TiltCard>

          {/* 05 // INSTALLED APPS & GLITCH-SHUTTER BLOCKER */}
          <TiltCard index={5} className="lg:col-span-7 rounded-2xl p-5">
            <div className="flex flex-col gap-4 h-full">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div>
                  <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-500">
                    05 // ACCESSIBILITY GUARD ({installedApps.length} APPS)
                  </span>
                  <h3 className="font-display text-xl font-extrabold text-stark">
                    INSTALLED APPS &amp; BLOCKER
                  </h3>
                </div>
                <div className="flex flex-wrap items-center gap-1.5">
                  {(
                    [
                      ["all", "All"],
                      ["blocked", "Blocked"],
                      ["highrisk", "High Risk"],
                      ["sensitive", "Sensitive"],
                    ] as const
                  ).map(([key, label]) => (
                    <button
                      key={key}
                      onClick={() => setAppFilter(key)}
                      className={`px-3 py-1.5 rounded-lg text-xs font-extrabold uppercase border-2 transition-all cursor-pointer ${
                        appFilter === key
                          ? "border-acid bg-acid text-obsidian"
                          : "border-zinc-700 bg-obsidian text-zinc-400 hover:text-stark"
                      }`}
                    >
                      {label}
                    </button>
                  ))}
                </div>
              </div>

              {/* Search */}
              <div className="relative">
                <svg
                  className="w-4 h-4 text-zinc-500 absolute left-3.5 top-1/2 -translate-y-1/2"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.2"
                >
                  <circle cx="11" cy="11" r="8" />
                  <line x1="21" y1="21" x2="16.65" y2="16.65" />
                </svg>
                <input
                  value={appSearch}
                  onChange={(e) => setAppSearch(e.target.value)}
                  type="text"
                  placeholder="Filter apps or packages..."
                  className="w-full bg-obsidian border-2 border-zinc-700 focus:border-acid rounded-xl pl-10 pr-4 py-2.5 text-xs font-bold text-stark placeholder-zinc-500 outline-none transition-colors"
                />
              </div>

              {/* Scrollable App Rows */}
              <div className="space-y-3 max-h-[470px] overflow-y-auto pr-1">
                {filteredApps.length === 0 ? (
                  <div className="text-center py-10 text-xs text-zinc-500 border-2 border-dashed border-zinc-800 rounded-xl">
                    No apps match this filter.
                  </div>
                ) : (
                  filteredApps.map((app) => {
                    const appLimit = appLimitsMap.get(app.package_name);
                    return (
                      <InstalledAppRow
                        key={app.package_name}
                        pkg={app.package_name}
                        appName={app.app_name}
                        isBlocked={app.is_blocked}
                        perms={app.granted_permissions || EMPTY_PERMS}
                        todayMs={todayUsageMap.get(app.package_name) || 0}
                        limitMinutes={appLimit?.daily_limit_minutes ?? null}
                        overrideDate={appLimit?.override_date ?? null}
                        todayStr={todayStr}
                        isOverriding={overridingPkg === app.package_name}
                        isShuttered={shutteredPkg === app.package_name}
                        onToggleBlock={toggleBlockPackage}
                        onOpenLimitModal={openLimitModal}
                        onUnblockForToday={unblockForToday}
                      />
                    );
                  })
                )}
              </div>
            </div>
          </TiltCard>
        </div>
      </div>

      {/* RUSTDESK CYBER-HUD MODAL */}
      {rustdeskOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-obsidian/95 p-4">
          <div className="w-full max-w-lg bg-surface border-2 border-violet rounded-2xl p-6 shadow-[8px_8px_0px_#8B5CF6] space-y-5 relative">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2.5">
                <span className="w-2.5 h-2.5 rounded-full bg-acid text-acid radar-ring inline-block" />
                <h3 className="font-display text-lg font-extrabold text-stark uppercase tracking-wide">
                  RUSTDESK REMOTE BRIDGE
                </h3>
              </div>
              <button
                onClick={() => setRustdeskOpen(false)}
                className="text-zinc-400 hover:text-coral font-extrabold text-lg px-2 cursor-pointer"
              >
                ✕
              </button>
            </div>

            <div className="bg-obsidian border-2 border-zinc-800 rounded-xl p-4 font-mono text-xs space-y-2 min-h-[165px]">
              {terminalLines.map((line, i) => (
                <p key={i} className={line.cls}>
                  {line.text}
                </p>
              ))}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
              <button
                onClick={copyRustDesk}
                className="brutal-btn bg-zinc-800 hover:bg-acid hover:text-obsidian text-stark px-3.5 py-2 rounded-lg text-xs font-extrabold uppercase"
              >
                Copy ID: {rustdeskId}
              </button>
              <div className="flex items-center gap-2">
                <a
                  href={cleanRustdeskHref}
                  onClick={() =>
                    pushToast(
                      "DEEP-LINK DISPATCHED",
                      "Opening native RustDesk client...",
                      "violet"
                    )
                  }
                  className="brutal-btn-acid px-4 py-2 rounded-lg text-xs font-extrabold uppercase inline-block"
                >
                  Open Client ↗
                </a>
                <button
                  onClick={() => setRustdeskOpen(false)}
                  className="brutal-btn bg-obsidian border-zinc-600 text-zinc-300 px-3.5 py-2 rounded-lg text-xs font-extrabold uppercase"
                >
                  Close
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* DAILY APP LIMIT MODAL */}
      {limitModalPkg && (() => {
        const modalLimit = appLimitsMap.get(limitModalPkg) ?? null;
        const modalName = cleanAppName(limitModalPkg, null, appNameMap);
        const modalTodayMin = Math.floor((todayUsageMap.get(limitModalPkg) || 0) / 60_000);
        const parsedMinutes = Number(limitInputMinutes);
        const isInputValid =
          Number.isFinite(parsedMinutes) &&
          Math.floor(parsedMinutes) >= 1 &&
          Math.floor(parsedMinutes) <= 1440;
        return (
          <div
            className="fixed inset-0 z-50 flex items-center justify-center bg-obsidian/95 p-4"
            onClick={(e) => {
              if (e.target === e.currentTarget && !savingLimit) {
                setLimitModalPkg(null);
              }
            }}
          >
            <div className="w-full max-w-md bg-surface border-2 border-acid rounded-2xl p-6 shadow-[8px_8px_0px_#CCFF00] space-y-5 relative">
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <span className="text-[10px] font-extrabold uppercase tracking-widest text-acid">
                    DAILY QUOTA // {modalLimit ? "EDIT LIMIT" : "SET LIMIT"}
                  </span>
                  <h3 className="font-display text-lg font-extrabold text-stark truncate mt-0.5">
                    {modalName}
                  </h3>
                  <p className="text-[11px] font-mono text-zinc-500 truncate">
                    {limitModalPkg}
                  </p>
                </div>
                <button
                  onClick={() => setLimitModalPkg(null)}
                  disabled={savingLimit}
                  className="text-zinc-400 hover:text-coral font-extrabold text-lg px-2 cursor-pointer disabled:opacity-50"
                >
                  ✕
                </button>
              </div>

              <div className="bg-obsidian border-2 border-zinc-800 rounded-xl p-3.5 flex items-center justify-between text-xs font-mono">
                <span className="text-zinc-400">Today&apos;s usage</span>
                <span className="font-bold text-stark">
                  {modalTodayMin}m
                  {modalLimit ? ` / ${modalLimit.daily_limit_minutes}m` : " • No limit"}
                </span>
              </div>

              <div className="space-y-2">
                <p className="text-[10px] font-extrabold uppercase tracking-widest text-zinc-400">
                  Quick Presets
                </p>
                <div className="grid grid-cols-4 gap-2">
                  {LIMIT_PRESETS.map((preset) => {
                    const active = Number(limitInputMinutes) === preset.minutes;
                    return (
                      <button
                        key={preset.minutes}
                        type="button"
                        onClick={() => setLimitInputMinutes(String(preset.minutes))}
                        disabled={savingLimit}
                        className={`py-2 rounded-lg text-xs font-extrabold uppercase border-2 transition-colors cursor-pointer disabled:opacity-50 ${
                          active
                            ? "border-acid bg-acid text-obsidian"
                            : "border-zinc-700 bg-obsidian text-zinc-300 hover:border-acid hover:text-acid"
                        }`}
                      >
                        {preset.label}
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="space-y-1.5">
                <label
                  htmlFor="puls3-limit-minutes"
                  className="text-[10px] font-extrabold uppercase tracking-widest text-zinc-400 block"
                >
                  Custom Minutes (1–1440)
                </label>
                <input
                  id="puls3-limit-minutes"
                  type="number"
                  min={1}
                  max={1440}
                  step={1}
                  value={limitInputMinutes}
                  onChange={(e) => setLimitInputMinutes(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" && isInputValid && !savingLimit) {
                      void saveAppLimit(limitModalPkg, parsedMinutes);
                    }
                  }}
                  disabled={savingLimit}
                  placeholder="e.g. 90"
                  className="w-full bg-obsidian border-2 border-zinc-700 focus:border-acid rounded-xl px-3.5 py-2.5 text-sm font-mono font-bold text-stark placeholder-zinc-600 outline-none transition-colors"
                />
                <p className="text-[10px] text-zinc-500">
                  Saving clears any active daily override so the new quota applies immediately.
                </p>
              </div>

              <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                {modalLimit ? (
                  <button
                    type="button"
                    onClick={() => void removeAppLimit(limitModalPkg)}
                    disabled={savingLimit}
                    className="px-3.5 py-2 rounded-lg text-xs font-extrabold uppercase border-2 border-coral/70 bg-coral/10 text-coral hover:bg-coral hover:text-white transition-colors cursor-pointer disabled:opacity-50"
                  >
                    Remove Limit
                  </button>
                ) : (
                  <span />
                )}
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setLimitModalPkg(null)}
                    disabled={savingLimit}
                    className="brutal-btn bg-obsidian border-zinc-600 text-zinc-300 px-3.5 py-2 rounded-lg text-xs font-extrabold uppercase disabled:opacity-50"
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    onClick={() => void saveAppLimit(limitModalPkg, parsedMinutes)}
                    disabled={!isInputValid || savingLimit}
                    className="brutal-btn-acid px-4 py-2 rounded-lg text-xs font-extrabold uppercase disabled:opacity-50"
                  >
                    {savingLimit ? "Saving..." : "Save Limit"}
                  </button>
                </div>
              </div>
            </div>
          </div>
        );
      })()}

      {/* KINETIC HUD TOASTS */}
      <div className="fixed bottom-5 right-5 z-50 flex flex-col gap-3 max-w-sm w-full pointer-events-none">
        {toasts.map((t) => {
          const cfg =
            t.accent === "coral"
              ? {
                  border: "border-coral shadow-[4px_4px_0px_#FF2A5F]",
                  bar: "bg-coral",
                  dot: "bg-coral",
                }
              : t.accent === "violet"
              ? {
                  border: "border-violet shadow-[4px_4px_0px_#8B5CF6]",
                  bar: "bg-violet",
                  dot: "bg-violet",
                }
              : {
                  border: "border-acid shadow-[4px_4px_0px_#CCFF00]",
                  bar: "bg-acid",
                  dot: "bg-acid",
                };
          return (
            <div
              key={t.id}
              className={`toast-enter pointer-events-auto bg-surface border-2 ${cfg.border} rounded-xl overflow-hidden`}
            >
              <div className="p-3.5 flex items-start gap-3">
                <span className={`w-2.5 h-2.5 rounded-full ${cfg.dot} mt-1 shrink-0`} />
                <div className="min-w-0">
                  <p className="text-xs font-extrabold text-stark uppercase tracking-wider">
                    {t.title}
                  </p>
                  <p className="text-[11px] text-zinc-400 mt-0.5">{t.subtitle}</p>
                </div>
              </div>
              <div className="h-1 w-full bg-obsidian">
                <div className={`h-full ${cfg.bar} toast-drain`} />
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
