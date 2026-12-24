"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { getSupabaseClient } from "@/lib/supabase";

interface DeviceStatusRow {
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

interface RemoteCommandRow {
  id: string;
  device_id: string;
  command: string;
  status: string;
  created_at: string | null;
}

interface AdminToast {
  id: number;
  text: string;
  tone: "acid" | "coral" | "violet";
}

function formatRelativeAgo(iso: string | null, nowMs: number): string {
  if (!iso) return "never";
  const ms = Date.parse(iso);
  if (Number.isNaN(ms)) return "unknown";
  const diffSec = Math.max(0, Math.floor((nowMs - ms) / 1000));
  if (diffSec < 5) return "just now";
  if (diffSec < 60) return `${diffSec}s ago`;
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  return `${Math.floor(diffHr / 24)}d ago`;
}

function formatTimestamp(iso: string | null): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "—";
  return d.toLocaleString();
}

export default function AdminClient() {
  const [devices, setDevices] = useState<DeviceStatusRow[]>([]);
  const [commands, setCommands] = useState<RemoteCommandRow[]>([]);
  const [userEmail, setUserEmail] = useState<string>("");
  const [loading, setLoading] = useState<boolean>(true);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());

  const [renameDrafts, setRenameDrafts] = useState<Record<string, string>>({});
  const [savingDeviceId, setSavingDeviceId] = useState<string | null>(null);
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);
  const [deletingDeviceId, setDeletingDeviceId] = useState<string | null>(null);

  const [confirmClearCommands, setConfirmClearCommands] = useState<boolean>(false);
  const [clearingCommands, setClearingCommands] = useState<boolean>(false);
  const [toasts, setToasts] = useState<AdminToast[]>([]);

  const pushToast = useCallback((text: string, tone: AdminToast["tone"]) => {
    const id = Date.now() + Math.floor(Math.random() * 1000);
    setToasts((prev) => [...prev.slice(-2), { id, text, tone }]);
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 3200);
  }, []);

  const loadAdminData = useCallback(async () => {
    const sb = getSupabaseClient();
    if (!sb) return;

    const [userRes, devRes, cmdRes] = await Promise.all([
      sb.auth.getUser(),
      sb
        .from("device_status")
        .select("*")
        .order("last_seen", { ascending: false })
        .limit(50),
      sb
        .from("remote_commands")
        .select("*")
        .order("created_at", { ascending: false })
        .limit(30),
    ]);

    if (userRes.data.user?.email) {
      setUserEmail(userRes.data.user.email);
    }

    if (devRes.error) {
      pushToast(`Devices load failed: ${devRes.error.message}`, "coral");
    } else if (devRes.data) {
      const rows = devRes.data as DeviceStatusRow[];
      setDevices(rows);
      setRenameDrafts((prev) => {
        const next = { ...prev };
        for (const d of rows) {
          if (next[d.device_id] === undefined) {
            next[d.device_id] = d.device_name ?? "";
          }
        }
        return next;
      });
    }

    if (cmdRes.error) {
      pushToast(`Commands load failed: ${cmdRes.error.message}`, "coral");
    } else if (cmdRes.data) {
      setCommands(cmdRes.data as RemoteCommandRow[]);
    }

    setLoading(false);
  }, [pushToast]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void loadAdminData();
    }, 0);
    const tick = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => {
      window.clearTimeout(timer);
      window.clearInterval(tick);
    };
  }, [loadAdminData]);

  const handleRenameDevice = async (deviceId: string) => {
    const sb = getSupabaseClient();
    if (!sb) return;

    const newName = (renameDrafts[deviceId] ?? "").trim();
    if (!newName) {
      pushToast("Device name cannot be empty", "coral");
      return;
    }

    setSavingDeviceId(deviceId);
    const { error } = await sb
      .from("device_status")
      .update({ device_name: newName })
      .eq("device_id", deviceId);
    setSavingDeviceId(null);

    if (error) {
      pushToast(`Rename failed: ${error.message}`, "coral");
      return;
    }

    setDevices((prev) =>
      prev.map((d) => (d.device_id === deviceId ? { ...d, device_name: newName } : d))
    );
    pushToast(`Renamed ${deviceId} → ${newName}`, "acid");
  };

  const handleDeleteDevice = async (deviceId: string) => {
    const sb = getSupabaseClient();
    if (!sb) return;

    setDeletingDeviceId(deviceId);
    const { error } = await sb.from("device_status").delete().eq("device_id", deviceId);
    setDeletingDeviceId(null);
    setConfirmDeleteId(null);

    if (error) {
      pushToast(`Delete failed: ${error.message}`, "coral");
      return;
    }

    setDevices((prev) => prev.filter((d) => d.device_id !== deviceId));
    pushToast(`Deleted device entry: ${deviceId}`, "coral");
  };

  const handleClearOldCommands = async () => {
    const sb = getSupabaseClient();
    if (!sb) return;

    setClearingCommands(true);
    const { error } = await sb
      .from("remote_commands")
      .delete()
      .neq("status", "PENDING");
    setClearingCommands(false);
    setConfirmClearCommands(false);

    if (error) {
      pushToast(`Clear failed: ${error.message}`, "coral");
      return;
    }

    setCommands((prev) => prev.filter((c) => c.status === "PENDING"));
    pushToast("Cleared completed / expired / failed commands", "acid");
  };

  const handleSignOut = async () => {
    const sb = getSupabaseClient();
    if (!sb) return;
    await sb.auth.signOut();
  };

  const copyText = async (label: string, value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      pushToast(`${label} copied`, "violet");
    } catch {
      pushToast("Clipboard unavailable", "coral");
    }
  };

  const activeDevice = devices[0] ?? null;

  return (
    <div className="min-h-screen bg-obsidian text-stark relative">
      <div className="aurora" aria-hidden="true" />

      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6 pb-20 space-y-6 relative z-10">
        {/* TOP ADMIN HEADER */}
        <header className="flex flex-col xl:flex-row xl:items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="w-12 h-12 rounded-xl bg-violet border-2 border-stark flex items-center justify-center shadow-[4px_4px_0px_#CCFF00] shrink-0">
              <svg
                className="w-6 h-6 text-stark"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.4"
                strokeLinecap="round"
                strokeLinejoin="round"
                aria-hidden="true"
              >
                <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
              </svg>
            </div>
            <div>
              <div className="flex items-center gap-2.5">
                <h1 className="font-display text-2xl sm:text-3xl font-extrabold tracking-tight text-stark leading-none">
                  PULS3 <span className="text-acid">{"//"}</span> ADMIN
                </h1>
                <span className="w-2.5 h-2.5 rounded-full bg-acid text-acid radar-ring inline-block" />
              </div>
              <p className="text-[11px] text-zinc-400 tracking-widest uppercase mt-1">
                DEVICE REGISTRY &amp; COMMAND AUDIT {userEmail ? `• ${userEmail}` : ""}
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 bg-surface/95 border-2 border-violet rounded-2xl p-2 shadow-[5px_5px_0px_#8B5CF6]">
            <Link
              href="/"
              className="brutal-btn bg-obsidian text-stark border-zinc-700 text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide whitespace-nowrap"
            >
              ← Dashboard
            </Link>
            <a
              href="/puls3-agent.apk"
              download="puls3-agent.apk"
              className="brutal-btn bg-acid text-obsidian text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide inline-flex items-center gap-1.5 whitespace-nowrap"
            >
              Download Agent APK
            </a>
            <button
              type="button"
              onClick={handleSignOut}
              className="brutal-btn bg-coral text-white text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase tracking-wide whitespace-nowrap"
            >
              Sign Out
            </button>
          </div>
        </header>

        {/* c) QUICK SYSTEM INFO */}
        <section className="grid grid-cols-1 md:grid-cols-3 gap-5">
          <div className="tilt-card tilt-card-acid rounded-2xl p-5 flex flex-col justify-between gap-3">
            <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-400">
              01 // ACTIVE DEVICE ID
            </span>
            <div className="flex items-center justify-between gap-2">
              <p className="font-mono text-sm font-extrabold text-acid truncate">
                {activeDevice?.device_id ?? "No device registered"}
              </p>
              {activeDevice && (
                <button
                  type="button"
                  onClick={() => void copyText("Device ID", activeDevice.device_id)}
                  className="brutal-btn bg-obsidian text-stark text-[10px] font-extrabold px-2.5 py-1 rounded uppercase shrink-0"
                >
                  Copy
                </button>
              )}
            </div>
            <p className="text-[11px] font-mono text-zinc-500 truncate">
              {activeDevice?.device_name || "Unnamed device"}
            </p>
          </div>

          <div className="tilt-card tilt-card-violet rounded-2xl p-5 flex flex-col justify-between gap-3">
            <div className="flex items-center justify-between">
              <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-400">
                02 // LAST SYNC TIMESTAMP
              </span>
              <span
                className={`px-2 py-0.5 rounded text-[10px] font-extrabold uppercase border ${
                  activeDevice?.is_screen_on
                    ? "border-acid text-acid bg-acid/10"
                    : "border-zinc-700 text-zinc-400 bg-obsidian"
                }`}
              >
                {activeDevice?.is_screen_on ? "SCREEN ON" : "SCREEN OFF"}
              </span>
            </div>
            <p className="font-display text-2xl font-extrabold text-stark">
              {formatRelativeAgo(activeDevice?.last_seen ?? null, nowMs)}
            </p>
            <p className="text-[11px] font-mono text-zinc-500 truncate">
              {formatTimestamp(activeDevice?.last_seen ?? null)}
            </p>
          </div>

          <div className="tilt-card rounded-2xl p-5 flex flex-col justify-between gap-3">
            <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-400">
              03 // AGENT BINARY
            </span>
            <p className="font-mono text-xs text-zinc-300 truncate">/puls3-agent.apk</p>
            <div className="flex items-center gap-2">
              <a
                href="/puls3-agent.apk"
                download="puls3-agent.apk"
                className="brutal-btn-acid px-3.5 py-2 rounded-lg text-xs font-extrabold uppercase tracking-wide inline-flex items-center gap-2"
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
                type="button"
                onClick={() => void loadAdminData()}
                className="brutal-btn bg-surface text-stark border-zinc-700 px-3 py-2 rounded-lg text-xs font-extrabold uppercase"
              >
                Refresh
              </button>
            </div>
          </div>
        </section>

        {/* a) DEVICE MANAGEMENT */}
        <section className="tilt-card rounded-2xl p-5 sm:p-6 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-500">
                04 // DEVICE_STATUS ({devices.length})
              </span>
              <h2 className="font-display text-xl font-extrabold text-stark">
                DEVICE MANAGEMENT
              </h2>
            </div>
          </div>

          {loading ? (
            <div className="py-8 text-center font-mono text-xs text-zinc-500">
              Loading connected devices...
            </div>
          ) : devices.length === 0 ? (
            <div className="py-8 text-center font-mono text-xs text-zinc-500 border-2 border-dashed border-zinc-800 rounded-xl">
              No device rows found in device_status.
            </div>
          ) : (
            <div className="space-y-3">
              {devices.map((device) => {
                const isConfirming = confirmDeleteId === device.device_id;
                const isSaving = savingDeviceId === device.device_id;
                const isDeleting = deletingDeviceId === device.device_id;

                return (
                  <div
                    key={device.device_id}
                    className="border-2 border-zinc-800 bg-obsidian rounded-xl p-4 flex flex-col lg:flex-row lg:items-center justify-between gap-4"
                  >
                    <div className="min-w-0 space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span
                          className={`w-2 h-2 rounded-full ${
                            device.is_screen_on ? "bg-acid status-pulse" : "bg-zinc-600"
                          }`}
                        />
                        <span className="font-display font-extrabold text-sm text-stark truncate">
                          {device.device_name || "Unnamed Device"}
                        </span>
                        <span className="font-mono text-[10px] px-2 py-0.5 rounded bg-surface border border-zinc-700 text-zinc-400">
                          {device.battery_level !== null ? `${device.battery_level}%` : "—"}
                          {device.is_charging ? " ⚡" : ""}
                        </span>
                        <span className="font-mono text-[10px] text-zinc-500">
                          {formatRelativeAgo(device.last_seen, nowMs)}
                        </span>
                      </div>
                      <p className="font-mono text-[11px] text-zinc-500 truncate">
                        ID: {device.device_id}
                        {device.rustdesk_id ? ` • RustDesk: ${device.rustdesk_id}` : ""}
                      </p>
                      <p className="font-mono text-[10px] text-zinc-600 truncate">
                        Last seen: {formatTimestamp(device.last_seen)}
                      </p>
                    </div>

                    <div className="flex flex-wrap items-center gap-2 shrink-0">
                      <input
                        type="text"
                        value={renameDrafts[device.device_id] ?? ""}
                        onChange={(e) =>
                          setRenameDrafts((prev) => ({
                            ...prev,
                            [device.device_id]: e.target.value,
                          }))
                        }
                        placeholder="Rename device..."
                        className="bg-surface border-2 border-zinc-700 focus:border-acid rounded-lg px-3 py-1.5 font-mono text-xs font-bold text-stark outline-none w-48"
                      />
                      <button
                        type="button"
                        disabled={isSaving}
                        onClick={() => void handleRenameDevice(device.device_id)}
                        className="brutal-btn bg-acid text-obsidian text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase disabled:opacity-60"
                      >
                        {isSaving ? "Saving..." : "Rename"}
                      </button>

                      {isConfirming ? (
                        <>
                          <button
                            type="button"
                            disabled={isDeleting}
                            onClick={() => void handleDeleteDevice(device.device_id)}
                            className="brutal-btn bg-coral text-white text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase disabled:opacity-60"
                          >
                            {isDeleting ? "Deleting..." : "Confirm"}
                          </button>
                          <button
                            type="button"
                            onClick={() => setConfirmDeleteId(null)}
                            className="brutal-btn bg-surface text-zinc-300 border-zinc-700 text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase"
                          >
                            Cancel
                          </button>
                        </>
                      ) : (
                        <button
                          type="button"
                          onClick={() => setConfirmDeleteId(device.device_id)}
                          className="brutal-btn bg-obsidian text-coral border-coral text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase"
                        >
                          Delete
                        </button>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>

        {/* b) COMMAND HISTORY */}
        <section className="tilt-card rounded-2xl p-5 sm:p-6 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <span className="text-[11px] font-bold uppercase tracking-widest text-zinc-500">
                05 // REMOTE_COMMANDS (LAST 30)
              </span>
              <h2 className="font-display text-xl font-extrabold text-stark">
                COMMAND HISTORY
              </h2>
            </div>

            <div className="flex items-center gap-2">
              {confirmClearCommands ? (
                <>
                  <button
                    type="button"
                    disabled={clearingCommands}
                    onClick={() => void handleClearOldCommands()}
                    className="brutal-btn bg-coral text-white text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase disabled:opacity-60"
                  >
                    {clearingCommands ? "Clearing..." : "Confirm Clear"}
                  </button>
                  <button
                    type="button"
                    onClick={() => setConfirmClearCommands(false)}
                    className="brutal-btn bg-surface text-zinc-300 border-zinc-700 text-xs font-extrabold px-3 py-1.5 rounded-lg uppercase"
                  >
                    Cancel
                  </button>
                </>
              ) : (
                <button
                  type="button"
                  disabled={commands.every((c) => c.status === "PENDING")}
                  onClick={() => setConfirmClearCommands(true)}
                  className="brutal-btn bg-obsidian text-coral border-coral text-xs font-extrabold px-3.5 py-1.5 rounded-lg uppercase disabled:opacity-40 disabled:cursor-not-allowed"
                >
                  Clear Old Commands
                </button>
              )}
            </div>
          </div>

          {loading ? (
            <div className="py-8 text-center font-mono text-xs text-zinc-500">
              Loading command log...
            </div>
          ) : commands.length === 0 ? (
            <div className="py-8 text-center font-mono text-xs text-zinc-500 border-2 border-dashed border-zinc-800 rounded-xl">
              No commands recorded yet.
            </div>
          ) : (
            <div className="overflow-x-auto border-2 border-zinc-800 rounded-xl bg-obsidian">
              <table className="w-full text-left border-collapse font-mono text-xs">
                <thead>
                  <tr className="border-b-2 border-zinc-800 text-[10px] uppercase tracking-widest text-zinc-500">
                    <th className="py-2.5 px-3">Command</th>
                    <th className="py-2.5 px-3">Status</th>
                    <th className="py-2.5 px-3">Device</th>
                    <th className="py-2.5 px-3">Created</th>
                    <th className="py-2.5 px-3 text-right">Age</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-800/80">
                  {commands.map((cmd) => {
                    const badgeClass =
                      cmd.status === "DONE"
                        ? "border-acid/50 bg-acid/12 text-acid"
                        : cmd.status === "PENDING"
                        ? "border-violet bg-violet/20 text-violet"
                        : "border-coral/50 bg-coral/15 text-coral";

                    return (
                      <tr key={cmd.id} className="hover:bg-surface/60 transition-colors">
                        <td className="py-2.5 px-3 font-extrabold text-stark whitespace-nowrap">
                          {cmd.command}
                        </td>
                        <td className="py-2.5 px-3 whitespace-nowrap">
                          <span
                            className={`inline-block px-2 py-0.5 rounded border text-[10px] font-extrabold uppercase ${badgeClass}`}
                          >
                            {cmd.status}
                          </span>
                        </td>
                        <td className="py-2.5 px-3 text-zinc-400 whitespace-nowrap">
                          {cmd.device_id}
                        </td>
                        <td className="py-2.5 px-3 text-zinc-400 whitespace-nowrap">
                          {formatTimestamp(cmd.created_at)}
                        </td>
                        <td className="py-2.5 px-3 text-zinc-500 text-right whitespace-nowrap">
                          {formatRelativeAgo(cmd.created_at, nowMs)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
      </div>

      {/* TOASTS */}
      {toasts.length > 0 && (
        <div className="fixed bottom-5 right-5 z-50 flex flex-col gap-2 max-w-sm">
          {toasts.map((toast) => (
            <div
              key={toast.id}
              className={`toast-enter rounded-xl border-2 bg-surface px-4 py-3 font-mono text-xs font-bold shadow-[4px_4px_0px_#060609] ${
                toast.tone === "acid"
                  ? "border-acid text-acid"
                  : toast.tone === "coral"
                  ? "border-coral text-coral"
                  : "border-violet text-violet"
              }`}
            >
              {toast.text}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
