import type { DailyUsage, DeviceStatus, InstalledApp } from "@/lib/types";

export const DEFAULT_DISTRACTION_PACKAGES = [
  "com.instagram.android",
  "com.google.android.youtube",
  "com.dts.freefiremax",
  "com.dts.freefireth",
];

const DEFAULT_DISTRACTION_NAMES = [
  "instagram",
  "youtube",
  "free fire max",
  "free fire",
];

export function isDefaultDistractionApp(app: InstalledApp): boolean {
  const pkg = app.package_name.toLowerCase();
  const name = app.app_name.toLowerCase();
  return (
    DEFAULT_DISTRACTION_PACKAGES.includes(pkg) ||
    DEFAULT_DISTRACTION_NAMES.some((match) => name === match || name.includes(match))
  );
}

export function getLocalTodayDate(date: Date = new Date()): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function formatDurationMs(rawMs: number | string | null | undefined): string {
  const ms = Math.max(0, Number(rawMs) || 0);
  if (ms === 0) return "0m";
  if (ms < 1000) return "<1s";

  const totalSeconds = Math.floor(ms / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;

  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m`;
  return `${seconds}s`;
}

export function formatClockTime(timestampMs: number): string {
  const date = new Date(timestampMs);
  const h = String(date.getHours()).padStart(2, "0");
  const m = String(date.getMinutes()).padStart(2, "0");
  const s = String(date.getSeconds()).padStart(2, "0");
  return `${h}:${m}:${s}`;
}

export function formatRelativeTime(
  isoTimestamp: string | null | undefined,
  nowMs: number | null,
): string {
  if (!isoTimestamp) return "never";
  const parsedMs = Date.parse(isoTimestamp);
  if (Number.isNaN(parsedMs)) return "unknown";
  if (nowMs === null) return "—";

  const diffSeconds = Math.max(0, Math.floor((nowMs - parsedMs) / 1000));
  if (diffSeconds < 2) return "0s ago";
  if (diffSeconds < 60) return `${diffSeconds}s ago`;

  const diffMinutes = Math.floor(diffSeconds / 60);
  if (diffMinutes < 60) return `${diffMinutes}m ago`;

  const diffHours = Math.floor(diffMinutes / 60);
  if (diffHours < 24) return `${diffHours}h ago`;

  const diffDays = Math.floor(diffHours / 24);
  return `${diffDays}d ago`;
}

export function normalizePermissions(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((item): item is string => typeof item === "string" && item.trim().length > 0);
}

export function formatPermissionChip(permission: string): {
  label: string;
  critical: boolean;
} {
  const lower = permission.toLowerCase();
  if (lower.includes("camera")) return { label: "CAM", critical: true };
  if (lower.includes("micro") || lower.includes("mic") || lower.includes("audio")) {
    return { label: "MIC", critical: true };
  }
  if (lower.includes("location")) return { label: "LOC", critical: true };
  if (lower.includes("sms")) return { label: "SMS", critical: false };
  if (lower.includes("contact")) return { label: "CONTACTS", critical: false };
  if (lower.includes("storage") || lower.includes("photo") || lower.includes("media")) {
    return { label: "STORAGE", critical: false };
  }
  if (lower.includes("phone") || lower.includes("call")) {
    return { label: "PHONE", critical: false };
  }
  return { label: permission.toUpperCase().slice(0, 10), critical: false };
}

export function isHighRiskApp(permissions: string[]): boolean {
  return permissions.length >= 3;
}

export function normalizeInstalledApp(row: Record<string, unknown>): InstalledApp {
  return {
    device_id: String(row.device_id ?? ""),
    package_name: String(row.package_name ?? ""),
    app_name: String(row.app_name ?? row.package_name ?? "Unknown App"),
    install_date: typeof row.install_date === "string" ? row.install_date : null,
    granted_permissions: normalizePermissions(row.granted_permissions),
    is_blocked: Boolean(row.is_blocked),
    updated_at: typeof row.updated_at === "string" ? row.updated_at : null,
  };
}

export function normalizeDailyUsage(row: Record<string, unknown>): DailyUsage {
  return {
    device_id: String(row.device_id ?? ""),
    usage_date: String(row.usage_date ?? getLocalTodayDate()),
    package_name: String(row.package_name ?? ""),
    app_name: String(row.app_name ?? row.package_name ?? "Unknown App"),
    usage_ms: Number(row.usage_ms) || 0,
    last_time_used: typeof row.last_time_used === "string" ? row.last_time_used : null,
    updated_at: typeof row.updated_at === "string" ? row.updated_at : null,
  };
}

export function normalizeDeviceStatus(row: Record<string, unknown>): DeviceStatus {
  const batteryRaw = row.battery_level;
  const battery =
    batteryRaw === null || batteryRaw === undefined || Number.isNaN(Number(batteryRaw))
      ? null
      : Number(batteryRaw);

  return {
    device_id: String(row.device_id ?? ""),
    device_name: typeof row.device_name === "string" ? row.device_name : null,
    is_screen_on: Boolean(row.is_screen_on),
    active_package: typeof row.active_package === "string" ? row.active_package : null,
    active_app_label: typeof row.active_app_label === "string" ? row.active_app_label : null,
    battery_level: battery,
    is_charging: Boolean(row.is_charging),
    rustdesk_id: typeof row.rustdesk_id === "string" ? row.rustdesk_id.trim() || null : null,
    last_seen: typeof row.last_seen === "string" ? row.last_seen : null,
  };
}

export function safeRustDeskHref(rustdeskId: string | null | undefined): string | null {
  if (!rustdeskId) return null;
  const cleaned = rustdeskId.replace(/\s+/g, "").trim();
  if (!cleaned || !/^[a-zA-Z0-9._-]+$/.test(cleaned)) return null;
  return `rustdesk://${cleaned}`;
}
