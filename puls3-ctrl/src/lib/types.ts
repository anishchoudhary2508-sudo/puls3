export const DEFAULT_DEVICE_ID = process.env.NEXT_PUBLIC_DEFAULT_DEVICE_ID?.trim() ?? "";
export const AGENT_PACKAGE_NAME = "com.puls3.agent";

export type CommandType = "LOCK_SCREEN" | "SYNC_NOW" | `UNBLOCK_APP:${string}`;
export type CommandStatus = "PENDING" | "DONE" | "EXPIRED" | "FAILED";

export interface DeviceStatus {
  device_id: string;
  device_name: string | null;
  is_screen_on: boolean;
  active_package: string | null;
  active_app_label: string | null;
  battery_level: number | null;
  is_charging: boolean;
  rustdesk_id: string | null;
  last_seen: string | null;
}

export interface InstalledApp {
  device_id: string;
  package_name: string;
  app_name: string;
  install_date: string | null;
  granted_permissions: string[];
  is_blocked: boolean;
  updated_at: string | null;
}

export interface DailyUsage {
  device_id: string;
  usage_date: string;
  package_name: string;
  app_name: string;
  usage_ms: number;
  last_time_used: string | null;
  updated_at: string | null;
}

export interface AppLimit {
  device_id: string;
  package_name: string;
  daily_limit_minutes: number;
  override_date: string | null;
  updated_at: string | null;
}

export interface RemoteCommand {
  id: string;
  device_id: string;
  command: CommandType;
  status: CommandStatus;
  created_at: string | null;
}

export type ActivityEventKind = "SWITCH" | "SCREEN" | "CMD" | "BLOCK" | "FOCUS";

export interface ActivityLogItem {
  id: string;
  timestampMs: number;
  kind: ActivityEventKind;
  message: string;
  accent: "emerald" | "crimson" | "neutral";
}

export type ToastTone = "emerald" | "crimson" | "neutral";

export interface ToastItem {
  id: string;
  title: string;
  detail?: string;
  tone: ToastTone;
}

export type RealtimeState = "CONNECTING" | "LIVE" | "OFFLINE";
