"use client";

import { AlertCircle, Check, Info, X } from "lucide-react";
import type { ToastItem } from "@/lib/types";

interface ToastStackProps {
  toasts: ToastItem[];
  onDismiss: (id: string) => void;
}

export function ToastStack({ toasts, onDismiss }: ToastStackProps) {
  if (toasts.length === 0) return null;

  return (
    <div
      className="pointer-events-none fixed right-5 bottom-5 left-5 z-50 flex flex-col gap-2 sm:left-auto sm:w-88"
      aria-live="polite"
      aria-atomic="false"
    >
      {toasts.map((toast) => {
        const accentColor =
          toast.tone === "emerald"
            ? "#00FF9D"
            : toast.tone === "crimson"
              ? "#FF3B5C"
              : "#A1A1AA";

        const Icon =
          toast.tone === "emerald"
            ? Check
            : toast.tone === "crimson"
              ? AlertCircle
              : Info;

        return (
          <div
            key={toast.id}
            className="animate-toast-slide pointer-events-auto relative flex items-start gap-3 overflow-hidden rounded-xl border border-white/[0.1] bg-[#0B0B0F] px-4 py-3"
          >
            <div
              className="absolute inset-y-0 left-0 w-[2px]"
              style={{ backgroundColor: accentColor }}
            />
            <Icon className="mt-0.5 h-4 w-4 shrink-0" style={{ color: accentColor }} />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-medium text-[#FAFAFA]">{toast.title}</p>
              {toast.detail && (
                <p className="mt-0.5 truncate font-mono text-[11px] text-[#A1A1AA]">
                  {toast.detail}
                </p>
              )}
            </div>
            <button
              type="button"
              onClick={() => onDismiss(toast.id)}
              className="cursor-pointer rounded-md p-0.5 text-[#52525B] transition hover:text-[#FAFAFA]"
              aria-label="Dismiss notification"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        );
      })}
    </div>
  );
}
