"use client";

import { formatDurationMs } from "@/lib/format";
import type { DailyUsage } from "@/lib/types";

interface UsageBreakdownCardProps {
  usageRows: DailyUsage[];
  todayDate: string;
  loading: boolean;
}

export function UsageBreakdownCard({
  usageRows,
  todayDate,
  loading,
}: UsageBreakdownCardProps) {
  const top8 = [...usageRows]
    .sort((a, b) => b.usage_ms - a.usage_ms)
    .slice(0, 8);
  const maxMs = Math.max(top8[0]?.usage_ms ?? 0, 1);

  return (
    <section className="deck-card p-5 sm:p-6">
      <div className="flex items-center justify-between gap-2">
        <div>
          <h2 className="text-sm font-semibold text-[#FAFAFA]">
            Today&apos;s Usage Breakdown
          </h2>
          <p className="mt-0.5 font-mono text-[11px] text-[#52525B]">
            {todayDate} · top 8 apps
          </p>
        </div>
        <span className="rounded-full border border-white/[0.08] bg-white/[0.03] px-2.5 py-0.5 font-mono text-[10px] text-[#A1A1AA] uppercase">
          Live
        </span>
      </div>

      <div className="mt-5">
        {loading ? (
          <div className="space-y-4">
            {Array.from({ length: 5 }).map((_, i) => (
              <div key={i} className="animate-pulse space-y-2">
                <div className="flex justify-between">
                  <div className="h-3.5 w-32 rounded bg-white/[0.06]" />
                  <div className="h-3.5 w-12 rounded bg-white/[0.06]" />
                </div>
                <div className="h-[5px] w-full rounded-full bg-white/[0.05]" />
              </div>
            ))}
          </div>
        ) : top8.length === 0 ? (
          <div className="flex h-40 items-center justify-center rounded-xl border border-dashed border-white/[0.08] font-mono text-xs text-[#52525B]">
            No foreground usage synced yet for {todayDate}.
          </div>
        ) : (
          <ul className="space-y-4">
            {top8.map((row, index) => {
              const pct = Math.max(3, Math.round((row.usage_ms / maxMs) * 100));
              return (
                <li key={`${row.package_name}-${row.usage_date}`}>
                  <div className="flex items-baseline justify-between gap-3">
                    <span className="truncate text-sm font-medium text-[#FAFAFA]">
                      {row.app_name}
                    </span>
                    <span className="shrink-0 font-mono text-xs text-[#A1A1AA]">
                      {formatDurationMs(row.usage_ms)}
                    </span>
                  </div>
                  <div className="mt-2 h-[5px] w-full overflow-hidden rounded-full bg-white/[0.06]">
                    <div
                      className="animate-bar-reveal h-full rounded-full bg-[#00FF9D]"
                      style={{
                        width: `${pct}%`,
                        animationDelay: `${index * 40}ms`,
                      }}
                    />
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
