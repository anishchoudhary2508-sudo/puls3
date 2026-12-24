"use client";

import { Terminal } from "lucide-react";
import { formatClockTime } from "@/lib/format";
import type { ActivityLogItem } from "@/lib/types";

interface ActivityStreamCardProps {
  events: ActivityLogItem[];
}

export function ActivityStreamCard({ events }: ActivityStreamCardProps) {
  return (
    <section className="deck-card p-5 sm:p-6">
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Terminal className="h-3.5 w-3.5 text-[#00FF9D]" />
          <h2 className="text-sm font-semibold text-[#FAFAFA]">Live Activity Stream</h2>
        </div>
        <span className="font-mono text-[10px] text-[#52525B] uppercase">
          {events.length} events
        </span>
      </div>

      <div className="deck-scroll mt-4 max-h-[240px] overflow-y-auto rounded-xl border border-white/[0.06] bg-[#050507] p-3">
        {events.length === 0 ? (
          <p className="py-6 text-center font-mono text-[11px] text-[#52525B]">
            Waiting for real-time Supabase events…
          </p>
        ) : (
          <ul className="space-y-1.5 font-mono text-[11px] leading-relaxed">
            {events.map((event) => {
              const kindColor =
                event.accent === "emerald"
                  ? "text-[#00FF9D]"
                  : event.accent === "crimson"
                    ? "text-[#FF3B5C]"
                    : "text-[#A1A1AA]";

              return (
                <li key={event.id} className="flex items-baseline gap-2 break-words">
                  <span className="shrink-0 text-[#52525B]">
                    [{formatClockTime(event.timestampMs)}]
                  </span>
                  <span className={`shrink-0 font-semibold ${kindColor}`}>
                    {event.kind} →
                  </span>
                  <span className="min-w-0 flex-1 text-[#FAFAFA]/90">
                    {event.message}
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </section>
  );
}
