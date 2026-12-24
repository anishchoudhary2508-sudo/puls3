"use client";

import {
  Battery,
  BatteryCharging,
  ChevronDown,
  Lock,
  MonitorSmartphone,
  Search,
  Zap,
} from "lucide-react";
import { safeRustDeskHref } from "@/lib/format";
import type { DeviceStatus } from "@/lib/types";

interface TopCommandBarProps {
  devices: DeviceStatus[];
  activeDevice: DeviceStatus | null;
  selectedDeviceId: string;
  onSelectDevice: (deviceId: string) => void;
  onOpenPalette: () => void;
  onRustDeskClick: () => void;
  onLockPhone: () => void;
  lockingPhone: boolean;
}

export function TopCommandBar({
  devices,
  activeDevice,
  selectedDeviceId,
  onSelectDevice,
  onOpenPalette,
  onRustDeskClick,
  onLockPhone,
  lockingPhone,
}: TopCommandBarProps) {
  const isScreenOn = activeDevice?.is_screen_on ?? false;
  const batteryLevel = activeDevice?.battery_level;
  const isCharging = activeDevice?.is_charging ?? false;
  const rustdeskHref = safeRustDeskHref(activeDevice?.rustdesk_id);

  return (
    <header className="border-b border-white/[0.08] bg-[#050507]">
      <div className="mx-auto flex max-w-[1440px] flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6 lg:h-14 lg:flex-nowrap lg:py-0">
        {/* Left: Wordmark + Pulsing Dot + Device Selector Pill */}
        <div className="flex min-w-0 items-center gap-3">
          <div className="flex shrink-0 items-center gap-2.5">
            <span className="relative flex h-2 w-2">
              <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-[#00FF9D] opacity-60" />
              <span className="relative inline-flex h-2 w-2 rounded-full bg-[#00FF9D]" />
            </span>
            <span className="font-mono text-sm font-bold tracking-[0.14em] text-[#FAFAFA]">
              PULS3 <span className="text-[#52525B]">{"//"}</span> CTRL
            </span>
          </div>

          <div className="relative hidden sm:block">
            <select
              value={selectedDeviceId}
              onChange={(e) => onSelectDevice(e.target.value)}
              aria-label="Select device"
              className="h-8 max-w-[240px] cursor-pointer appearance-none rounded-full border border-white/[0.08] bg-[#0B0B0F] pr-7 pl-3 font-mono text-[11px] text-[#A1A1AA] transition hover:border-white/[0.16] hover:text-[#FAFAFA] focus:border-white/[0.24] focus:outline-none"
            >
              {devices.map((d) => (
                <option key={d.device_id} value={d.device_id} className="bg-[#0B0B0F] text-[#FAFAFA]">
                  {d.device_name || d.device_id}
                </option>
              ))}
            </select>
            <ChevronDown className="pointer-events-none absolute top-1/2 right-2.5 h-3 w-3 -translate-y-1/2 text-[#52525B]" />
          </div>
        </div>

        {/* Center: Command Palette Trigger Pill */}
        <button
          type="button"
          onClick={onOpenPalette}
          className="order-3 flex h-8 w-full cursor-pointer items-center justify-between gap-4 rounded-full border border-white/[0.08] bg-[#0B0B0F] px-3.5 text-xs text-[#A1A1AA] transition hover:border-white/[0.16] hover:text-[#FAFAFA] lg:order-2 lg:w-72 xl:w-88"
        >
          <span className="flex items-center gap-2 truncate">
            <Search className="h-3.5 w-3.5 shrink-0 text-[#52525B]" />
            <span className="truncate">Search or run command...</span>
          </span>
          <kbd className="shrink-0 rounded border border-white/[0.1] bg-white/[0.04] px-1.5 py-0.5 font-mono text-[10px] text-[#A1A1AA]">
            ⌘K
          </kbd>
        </button>

        {/* Right: Battery + Status + RustDesk + Lock Phone */}
        <div className="order-2 flex shrink-0 items-center gap-2 lg:order-3">
          {/* 1. Live Battery Pill */}
          <div className="hidden h-8 items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#0B0B0F] px-3 font-mono text-xs text-[#FAFAFA] sm:flex">
            {isCharging ? (
              <BatteryCharging className="h-3.5 w-3.5 text-[#00FF9D]" />
            ) : (
              <Battery
                className={`h-3.5 w-3.5 ${
                  batteryLevel !== null && batteryLevel !== undefined && batteryLevel <= 20
                    ? "text-[#FF3B5C]"
                    : "text-[#A1A1AA]"
                }`}
              />
            )}
            <span>
              {batteryLevel !== null && batteryLevel !== undefined ? `${batteryLevel}%` : "—"}
            </span>
            {isCharging && <Zap className="h-3 w-3 fill-[#00FF9D] text-[#00FF9D]" />}
          </div>

          {/* 2. Live Status Pill */}
          <div
            className={`hidden h-8 items-center gap-1.5 rounded-full border px-3 font-mono text-[11px] font-semibold tracking-wider uppercase md:flex ${
              isScreenOn
                ? "border-[#00FF9D]/30 bg-[#00FF9D]/[0.08] text-[#00FF9D]"
                : "border-white/[0.08] bg-[#0B0B0F] text-[#52525B]"
            }`}
          >
            <span
              className={`h-1.5 w-1.5 rounded-full ${
                isScreenOn ? "bg-[#00FF9D]" : "bg-[#52525B]"
              }`}
            />
            {isScreenOn ? "SCREEN ON" : "SCREEN OFF"}
          </div>

          {/* 3. RustDesk Button */}
          <button
            type="button"
            onClick={onRustDeskClick}
            disabled={!rustdeskHref}
            title={
              activeDevice?.rustdesk_id
                ? `Copy & open rustdesk://${activeDevice.rustdesk_id}`
                : "No RustDesk ID configured"
            }
            className="inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#0B0B0F] px-3 text-xs font-medium text-[#FAFAFA] transition hover:border-white/[0.16] hover:bg-white/[0.04] disabled:cursor-not-allowed disabled:text-[#52525B]"
          >
            <MonitorSmartphone className="h-3.5 w-3.5 text-[#A1A1AA]" />
            <span className="hidden sm:inline">RustDesk</span>
          </button>

          {/* 4. Solid Crimson Lock Phone Button */}
          <button
            type="button"
            onClick={onLockPhone}
            disabled={!selectedDeviceId || lockingPhone}
            className="inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-full bg-[#FF3B5C] px-3.5 text-xs font-semibold text-[#FAFAFA] transition hover:bg-[#ff5270] disabled:cursor-not-allowed disabled:opacity-60"
          >
            <Lock className="h-3.5 w-3.5" />
            <span>{lockingPhone ? "Locking…" : "Lock Phone"}</span>
          </button>
        </div>
      </div>

      {/* Compact mobile device selector */}
      <div className="border-t border-white/[0.06] px-4 py-2 sm:hidden">
        <div className="flex items-center justify-between gap-2">
          <div className="relative flex-1">
            <select
              value={selectedDeviceId}
              onChange={(e) => onSelectDevice(e.target.value)}
              aria-label="Select device"
              className="h-8 w-full cursor-pointer appearance-none rounded-lg border border-white/[0.08] bg-[#0B0B0F] pr-7 pl-2.5 font-mono text-[11px] text-[#FAFAFA] focus:outline-none"
            >
              {devices.map((d) => (
                <option key={d.device_id} value={d.device_id} className="bg-[#0B0B0F]">
                  {d.device_name || d.device_id}
                </option>
              ))}
            </select>
            <ChevronDown className="pointer-events-none absolute top-1/2 right-2 h-3 w-3 -translate-y-1/2 text-[#52525B]" />
          </div>
          <span
            className={`inline-flex h-8 shrink-0 items-center gap-1.5 rounded-lg border px-2.5 font-mono text-[10px] font-semibold uppercase ${
              isScreenOn
                ? "border-[#00FF9D]/30 bg-[#00FF9D]/[0.08] text-[#00FF9D]"
                : "border-white/[0.08] bg-[#0B0B0F] text-[#52525B]"
            }`}
          >
            {isScreenOn ? "ON" : "OFF"} ·{" "}
            {batteryLevel !== null && batteryLevel !== undefined ? `${batteryLevel}%` : "—"}
          </span>
        </div>
      </div>
    </header>
  );
}
