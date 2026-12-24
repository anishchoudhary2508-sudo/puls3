"use client";

import { useMemo, useState } from "react";
import { Search, X } from "lucide-react";
import { formatPermissionChip, isHighRiskApp } from "@/lib/format";
import { AGENT_PACKAGE_NAME, type InstalledApp } from "@/lib/types";

type AuditorFilter = "ALL" | "BLOCKED" | "HIGH_RISK" | "SENSITIVE";

interface AppsAuditorListProps {
  apps: InstalledApp[];
  loading: boolean;
  togglingPackages: Set<string>;
  focusTags: Set<string>;
  onToggleBlock: (app: InstalledApp, nextBlocked: boolean) => void;
}

export function AppsAuditorList({
  apps,
  loading,
  togglingPackages,
  focusTags,
  onToggleBlock,
}: AppsAuditorListProps) {
  const [searchQuery, setSearchQuery] = useState("");
  const [activeFilter, setActiveFilter] = useState<AuditorFilter>("ALL");

  const counts = useMemo(
    () => ({
      all: apps.length,
      blocked: apps.filter((a) => a.is_blocked).length,
      highRisk: apps.filter((a) => isHighRiskApp(a.granted_permissions)).length,
      sensitive: apps.filter((a) => a.granted_permissions.length > 0).length,
    }),
    [apps],
  );

  const filteredApps = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return apps.filter((app) => {
      if (activeFilter === "BLOCKED" && !app.is_blocked) return false;
      if (activeFilter === "HIGH_RISK" && !isHighRiskApp(app.granted_permissions)) {
        return false;
      }
      if (activeFilter === "SENSITIVE" && app.granted_permissions.length === 0) {
        return false;
      }
      if (!q) return true;
      return (
        app.app_name.toLowerCase().includes(q) ||
        app.package_name.toLowerCase().includes(q)
      );
    });
  }, [activeFilter, apps, searchQuery]);

  const tabs: Array<{ id: AuditorFilter; label: string; count: number }> = [
    { id: "ALL", label: "All", count: counts.all },
    { id: "BLOCKED", label: "Blocked", count: counts.blocked },
    { id: "HIGH_RISK", label: "High Risk", count: counts.highRisk },
    { id: "SENSITIVE", label: "Sensitive", count: counts.sensitive },
  ];

  return (
    <section className="deck-card flex h-full flex-col overflow-hidden">
      {/* Header + Toolbar */}
      <div className="border-b border-white/[0.08] p-5 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-semibold text-[#FAFAFA]">
              Apps &amp; Permissions Auditor
            </h2>
            <p className="mt-0.5 font-mono text-[11px] text-[#52525B]">
              installed_apps · {counts.all} total · {counts.blocked} blocked
            </p>
          </div>
          <span className="font-mono text-[11px] text-[#52525B]">
            {filteredApps.length} shown
          </span>
        </div>

        <div className="mt-4 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          {/* Compact Search Input */}
          <div className="relative flex-1 sm:max-w-xs">
            <Search className="pointer-events-none absolute top-1/2 left-3 h-3.5 w-3.5 -translate-y-1/2 text-[#52525B]" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Filter apps or packages…"
              className="h-9 w-full rounded-xl border border-white/[0.08] bg-[#050507] pr-8 pl-8.5 font-mono text-xs text-[#FAFAFA] placeholder:text-[#52525B] focus:border-white/[0.2] focus:outline-none"
            />
            {searchQuery && (
              <button
                type="button"
                onClick={() => setSearchQuery("")}
                className="absolute top-1/2 right-2 -translate-y-1/2 cursor-pointer rounded p-1 text-[#52525B] transition hover:text-[#FAFAFA]"
                aria-label="Clear filter"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            )}
          </div>

          {/* 4 Clean Segmented Filter Tabs */}
          <div className="inline-flex w-full overflow-x-auto rounded-xl border border-white/[0.08] bg-[#050507] p-1 sm:w-auto">
            {tabs.map((tab) => {
              const active = activeFilter === tab.id;
              const isDangerTab = tab.id === "BLOCKED" || tab.id === "HIGH_RISK";
              return (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setActiveFilter(tab.id)}
                  className={`inline-flex flex-1 cursor-pointer items-center justify-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-medium whitespace-nowrap transition sm:flex-none ${
                    active
                      ? isDangerTab
                        ? "bg-[#FF3B5C]/15 text-[#FF3B5C]"
                        : "bg-white/[0.08] text-[#FAFAFA]"
                      : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                  }`}
                >
                  <span>{tab.label}</span>
                  <span
                    className={`font-mono text-[10px] ${
                      active
                        ? isDangerTab
                          ? "text-[#FF3B5C]/80"
                          : "text-[#A1A1AA]"
                        : "text-[#52525B]"
                    }`}
                  >
                    {tab.count}
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      </div>

      {/* Hairline-Divided Scrollable List */}
      <div className="deck-scroll max-h-[620px] flex-1 overflow-y-auto">
        {loading ? (
          <div className="divide-y divide-white/[0.06]">
            {Array.from({ length: 7 }).map((_, i) => (
              <div key={i} className="flex animate-pulse items-center justify-between px-5 py-3.5">
                <div className="space-y-1.5">
                  <div className="h-3.5 w-36 rounded bg-white/[0.06]" />
                  <div className="h-3 w-48 rounded bg-white/[0.04]" />
                </div>
                <div className="h-6 w-11 rounded-full bg-white/[0.06]" />
              </div>
            ))}
          </div>
        ) : filteredApps.length === 0 ? (
          <div className="flex h-48 items-center justify-center px-5 text-center font-mono text-xs text-[#52525B]">
            {apps.length === 0
              ? "Waiting for installed_apps sync from Puls3Agent…"
              : "No apps match the current filter."}
          </div>
        ) : (
          <ul className="divide-y divide-white/[0.06]">
            {filteredApps.map((app) => {
              const isCore = app.package_name === AGENT_PACKAGE_NAME;
              const isToggling = togglingPackages.has(app.package_name);
              const highRisk = isHighRiskApp(app.granted_permissions);
              const isFocusTarget = focusTags.has(app.package_name);

              return (
                <li
                  key={app.package_name}
                  className={`flex flex-col gap-2.5 px-5 py-3.5 transition sm:flex-row sm:items-center sm:justify-between sm:gap-4 ${
                    app.is_blocked
                      ? "bg-[#FF3B5C]/[0.04]"
                      : highRisk && activeFilter === "HIGH_RISK"
                        ? "bg-[#FF3B5C]/[0.025]"
                        : "hover:bg-white/[0.02]"
                  }`}
                >
                  {/* Left: App Name + Package Name */}
                  <div className="min-w-0 sm:flex-1">
                    <div className="flex items-center gap-2">
                      <span className="truncate text-sm font-medium text-[#FAFAFA]">
                        {app.app_name}
                      </span>
                      {highRisk && (
                        <span className="shrink-0 rounded bg-[#FF3B5C]/12 px-1.5 py-0.5 font-mono text-[9px] font-semibold tracking-wider text-[#FF3B5C] uppercase">
                          High Risk
                        </span>
                      )}
                      {isFocusTarget && (
                        <span className="shrink-0 rounded border border-white/[0.1] bg-white/[0.04] px-1.5 py-0.5 font-mono text-[9px] font-medium tracking-wider text-[#A1A1AA] uppercase">
                          Focus
                        </span>
                      )}
                    </div>
                    <p className="mt-0.5 truncate font-mono text-[11px] text-[#52525B]">
                      {app.package_name}
                    </p>
                  </div>

                  {/* Middle: Ultra-Compact Permission Pills */}
                  <div className="flex flex-wrap items-center gap-1 sm:max-w-[300px] sm:justify-end">
                    {app.granted_permissions.length === 0 ? (
                      <span className="font-mono text-[10px] text-[#52525B]">—</span>
                    ) : (
                      app.granted_permissions.map((perm) => {
                        const chip = formatPermissionChip(perm);
                        const tintCrimson = chip.critical || highRisk;
                        return (
                          <span
                            key={perm}
                            className={`rounded border px-1.5 py-0.5 font-mono text-[9px] font-semibold tracking-wider uppercase ${
                              tintCrimson
                                ? "border-[#FF3B5C]/30 bg-[#FF3B5C]/10 text-[#FF3B5C]"
                                : "border-white/[0.1] bg-white/[0.04] text-[#A1A1AA]"
                            }`}
                          >
                            {chip.label}
                          </span>
                        );
                      })
                    )}
                  </div>

                  {/* Right: Smooth iOS-Style Toggle Switch (or CORE badge) */}
                  <div className="flex shrink-0 items-center justify-end sm:w-16">
                    {isCore ? (
                      <span className="rounded border border-[#00FF9D]/30 bg-[#00FF9D]/[0.08] px-2 py-0.5 font-mono text-[10px] font-semibold tracking-wider text-[#00FF9D] uppercase">
                        CORE
                      </span>
                    ) : (
                      <button
                        type="button"
                        role="switch"
                        aria-checked={app.is_blocked}
                        aria-label={`${app.is_blocked ? "Unblock" : "Block"} ${app.app_name}`}
                        disabled={isToggling}
                        onClick={() => onToggleBlock(app, !app.is_blocked)}
                        className={`relative inline-flex h-[24px] w-[42px] shrink-0 cursor-pointer items-center rounded-full border transition-colors duration-200 focus:ring-2 focus:ring-white/20 focus:outline-none disabled:cursor-wait disabled:opacity-60 ${
                          app.is_blocked
                            ? "border-[#FF3B5C] bg-[#FF3B5C]"
                            : "border-white/[0.14] bg-white/[0.1] hover:bg-white/[0.15]"
                        }`}
                      >
                        <span
                          className={`inline-block h-[18px] w-[18px] transform rounded-full bg-[#FAFAFA] transition-transform duration-200 ${
                            app.is_blocked ? "translate-x-[20px]" : "translate-x-[2px]"
                          }`}
                        />
                      </button>
                    )}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </section>
  );
}
