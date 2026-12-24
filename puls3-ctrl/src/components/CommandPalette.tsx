"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import {
  Ban,
  Copy,
  Flame,
  Lock,
  MonitorSmartphone,
  Search,
  ShieldCheck,
  Tag,
} from "lucide-react";
import { AGENT_PACKAGE_NAME, type InstalledApp } from "@/lib/types";

interface CommandPaletteProps {
  open: boolean;
  onClose: () => void;
  apps: InstalledApp[];
  deviceId: string;
  rustdeskId: string | null;
  deepFocusActive: boolean;
  focusTags: Set<string>;
  onLockPhone: () => void;
  onToggleDeepFocus: () => void;
  onLaunchRustDesk: () => void;
  onCopyDeviceId: () => void;
  onToggleBlock: (app: InstalledApp, nextBlocked: boolean) => void;
  onToggleFocusTag: (app: InstalledApp) => void;
}

type PaletteItem =
  | {
      key: string;
      kind: "ACTION";
      label: string;
      meta: string;
      accent?: "crimson" | "emerald" | "neutral";
      run: () => void;
      icon: "lock" | "focus" | "rustdesk" | "copy";
    }
  | {
      key: string;
      kind: "APP";
      app: InstalledApp;
      run: () => void;
    };

export function CommandPalette({
  open,
  onClose,
  apps,
  deviceId,
  rustdeskId,
  deepFocusActive,
  focusTags,
  onLockPhone,
  onToggleDeepFocus,
  onLaunchRustDesk,
  onCopyDeviceId,
  onToggleBlock,
  onToggleFocusTag,
}: CommandPaletteProps) {
  const [query, setQuery] = useState("");
  const [selectedIndex, setSelectedIndex] = useState(0);
  const inputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (!open) return;
    const raf = window.requestAnimationFrame(() => {
      setQuery("");
      setSelectedIndex(0);
      inputRef.current?.focus();
    });
    return () => window.cancelAnimationFrame(raf);
  }, [open]);

  const items = useMemo<PaletteItem[]>(() => {
    const q = query.trim().toLowerCase();

    const quickActions: PaletteItem[] = [
      {
        key: "act-lock",
        kind: "ACTION",
        label: "Lock Phone Now",
        meta: "LOCK_SCREEN",
        accent: "crimson",
        icon: "lock",
        run: () => {
          onLockPhone();
          onClose();
        },
      },
      {
        key: "act-focus",
        kind: "ACTION",
        label: deepFocusActive ? "Exit Deep Focus Mode" : "Toggle Deep Focus Mode",
        meta: deepFocusActive ? "Restore apps" : "Batch block distractions",
        accent: deepFocusActive ? "crimson" : "emerald",
        icon: "focus",
        run: () => {
          onToggleDeepFocus();
          onClose();
        },
      },
      {
        key: "act-rustdesk",
        kind: "ACTION",
        label: "Launch RustDesk",
        meta: rustdeskId || "Not set",
        accent: "neutral",
        icon: "rustdesk",
        run: () => {
          onLaunchRustDesk();
          onClose();
        },
      },
      {
        key: "act-copy-id",
        kind: "ACTION",
        label: "Copy Device ID",
        meta: deviceId,
        accent: "neutral",
        icon: "copy",
        run: () => {
          onCopyDeviceId();
          onClose();
        },
      },
    ];

    const matchingActions = q
      ? quickActions.filter(
          (item) =>
            item.kind === "ACTION" &&
            (item.label.toLowerCase().includes(q) || item.meta.toLowerCase().includes(q)),
        )
      : quickActions;

    const matchingApps: PaletteItem[] = apps
      .filter((app) => {
        if (app.package_name === AGENT_PACKAGE_NAME) return false;
        if (!q) return true;
        return (
          app.app_name.toLowerCase().includes(q) ||
          app.package_name.toLowerCase().includes(q)
        );
      })
      .slice(0, q ? 12 : 8)
      .map((app) => ({
        key: `app-${app.package_name}`,
        kind: "APP",
        app,
        run: () => {
          onToggleBlock(app, !app.is_blocked);
          onClose();
        },
      }));

    return [...matchingActions, ...matchingApps];
  }, [
    apps,
    deepFocusActive,
    deviceId,
    onClose,
    onCopyDeviceId,
    onLaunchRustDesk,
    onLockPhone,
    onToggleBlock,
    onToggleDeepFocus,
    query,
    rustdeskId,
  ]);

  const clampedIndex = items.length === 0 ? 0 : Math.min(selectedIndex, items.length - 1);

  useEffect(() => {
    if (!open) return;

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onClose();
        return;
      }
      if (event.key === "ArrowDown") {
        event.preventDefault();
        setSelectedIndex((prev) =>
          items.length === 0 ? 0 : (prev + 1) % items.length,
        );
        return;
      }
      if (event.key === "ArrowUp") {
        event.preventDefault();
        setSelectedIndex((prev) =>
          items.length === 0 ? 0 : (prev - 1 + items.length) % items.length,
        );
        return;
      }
      if (event.key === "Enter" && items[clampedIndex]) {
        event.preventDefault();
        items[clampedIndex].run();
      }
    };

    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [clampedIndex, items, onClose, open]);

  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center bg-black/75 px-4 pt-[12vh] backdrop-blur-md"
      onClick={onClose}
      role="dialog"
      aria-modal="true"
      aria-label="Command palette"
    >
      <div
        className="w-full max-w-xl overflow-hidden rounded-2xl border border-white/[0.12] bg-[#0B0B0F]/95"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Search Header */}
        <div className="flex items-center gap-3 border-b border-white/[0.08] px-4 py-3.5">
          <Search className="h-4 w-4 shrink-0 text-[#52525B]" />
          <input
            ref={inputRef}
            type="text"
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              setSelectedIndex(0);
            }}
            placeholder="Search apps to block/unblock or run a command…"
            className="w-full bg-transparent text-sm text-[#FAFAFA] placeholder:text-[#52525B] focus:outline-none"
          />
          <kbd className="rounded border border-white/[0.1] bg-white/[0.04] px-1.5 py-0.5 font-mono text-[10px] text-[#A1A1AA]">
            ESC
          </kbd>
        </div>

        {/* Results */}
        <div className="deck-scroll max-h-[380px] overflow-y-auto p-2">
          {items.length === 0 ? (
            <p className="py-10 text-center font-mono text-xs text-[#52525B]">
              No matching commands or apps.
            </p>
          ) : (
            <ul className="space-y-0.5">
              {items.map((item, idx) => {
                const selected = idx === clampedIndex;
                if (item.kind === "ACTION") {
                  const Icon =
                    item.icon === "lock"
                      ? Lock
                      : item.icon === "focus"
                        ? Flame
                        : item.icon === "rustdesk"
                          ? MonitorSmartphone
                          : Copy;

                  const iconColor =
                    item.accent === "crimson"
                      ? "text-[#FF3B5C]"
                      : item.accent === "emerald"
                        ? "text-[#00FF9D]"
                        : "text-[#A1A1AA]";

                  return (
                    <li key={item.key}>
                      <button
                        type="button"
                        onMouseEnter={() => setSelectedIndex(idx)}
                        onClick={item.run}
                        className={`flex w-full cursor-pointer items-center justify-between gap-3 rounded-xl px-3 py-2.5 text-left transition ${
                          selected ? "bg-white/[0.08]" : "hover:bg-white/[0.04]"
                        }`}
                      >
                        <div className="flex items-center gap-3">
                          <Icon className={`h-4 w-4 shrink-0 ${iconColor}`} />
                          <span className="text-sm font-medium text-[#FAFAFA]">
                            {item.label}
                          </span>
                        </div>
                        <span className="truncate font-mono text-[11px] text-[#52525B]">
                          {item.meta}
                        </span>
                      </button>
                    </li>
                  );
                }

                const { app } = item;
                const isFocusTagged = focusTags.has(app.package_name);

                return (
                  <li key={item.key} className="flex items-center gap-1">
                    <button
                      type="button"
                      onMouseEnter={() => setSelectedIndex(idx)}
                      onClick={item.run}
                      className={`flex min-w-0 flex-1 cursor-pointer items-center justify-between gap-3 rounded-xl px-3 py-2.5 text-left transition ${
                        selected ? "bg-white/[0.08]" : "hover:bg-white/[0.04]"
                      }`}
                    >
                      <div className="flex min-w-0 items-center gap-3">
                        {app.is_blocked ? (
                          <Ban className="h-4 w-4 shrink-0 text-[#FF3B5C]" />
                        ) : (
                          <ShieldCheck className="h-4 w-4 shrink-0 text-[#00FF9D]" />
                        )}
                        <div className="min-w-0">
                          <p className="truncate text-sm font-medium text-[#FAFAFA]">
                            {app.app_name}
                          </p>
                          <p className="truncate font-mono text-[10px] text-[#52525B]">
                            {app.package_name}
                          </p>
                        </div>
                      </div>
                      <span
                        className={`shrink-0 rounded border px-2 py-0.5 font-mono text-[10px] font-semibold uppercase ${
                          app.is_blocked
                            ? "border-[#00FF9D]/30 bg-[#00FF9D]/[0.08] text-[#00FF9D]"
                            : "border-[#FF3B5C]/30 bg-[#FF3B5C]/10 text-[#FF3B5C]"
                        }`}
                      >
                        {app.is_blocked ? "Unblock" : "Block"}
                      </span>
                    </button>

                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onToggleFocusTag(app);
                      }}
                      title={
                        isFocusTagged
                          ? "Remove from Deep Focus list"
                          : "Add to Deep Focus list"
                      }
                      aria-label={
                        isFocusTagged
                          ? `Remove ${app.app_name} from Deep Focus`
                          : `Tag ${app.app_name} for Deep Focus`
                      }
                      className={`inline-flex h-8 w-8 shrink-0 cursor-pointer items-center justify-center rounded-lg border transition ${
                        isFocusTagged
                          ? "border-[#00FF9D]/40 bg-[#00FF9D]/[0.08] text-[#00FF9D]"
                          : "border-white/[0.06] text-[#52525B] hover:border-white/[0.16] hover:text-[#FAFAFA]"
                      }`}
                    >
                      <Tag className="h-3.5 w-3.5" />
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </div>

        {/* Footer Hints */}
        <div className="flex items-center justify-between border-t border-white/[0.08] px-4 py-2 font-mono text-[10px] text-[#52525B]">
          <span>↑↓ navigate · ↵ execute / toggle block</span>
          <span>tag icon = Deep Focus list</span>
        </div>
      </div>
    </div>
  );
}
