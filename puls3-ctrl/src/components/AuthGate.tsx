"use client";

import { useEffect, useState } from "react";
import type { Session } from "@supabase/supabase-js";
import { getSupabaseClient, isSupabaseConfigured } from "@/lib/supabase";

interface AuthGateProps {
  children: React.ReactNode;
}

export function AuthGate({ children }: AuthGateProps) {
  const [session, setSession] = useState<Session | null>(null);
  const [checking, setChecking] = useState<boolean>(isSupabaseConfigured);
  const [email, setEmail] = useState<string>("");
  const [password, setPassword] = useState<string>("");
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(
    isSupabaseConfigured
      ? null
      : "Missing NEXT_PUBLIC_SUPABASE_URL or NEXT_PUBLIC_SUPABASE_ANON_KEY in .env.local."
  );

  useEffect(() => {
    const client = getSupabaseClient();
    if (!client) return;

    let active = true;

    void client.auth.getSession().then(({ data, error }) => {
      if (!active) return;
      if (error) {
        setErrorMsg(error.message);
      }
      setSession(data.session ?? null);
      setChecking(false);
    });

    const {
      data: { subscription },
    } = client.auth.onAuthStateChange((_event, nextSession) => {
      if (!active) return;
      setSession(nextSession);
      setChecking(false);
      if (nextSession) {
        setErrorMsg(null);
      }
    });

    return () => {
      active = false;
      subscription.unsubscribe();
    };
  }, []);

  const handleSignIn = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const client = getSupabaseClient();
    if (!client) {
      setErrorMsg("Supabase client is not configured.");
      return;
    }

    const trimmedEmail = email.trim();
    if (!trimmedEmail || !password) {
      setErrorMsg("Enter both email and password.");
      return;
    }

    setSubmitting(true);
    setErrorMsg(null);

    const { error } = await client.auth.signInWithPassword({
      email: trimmedEmail,
      password,
    });

    setSubmitting(false);

    if (error) {
      setErrorMsg(error.message);
      return;
    }

    setPassword("");
  };

  if (checking) {
    return (
      <div className="min-h-screen bg-obsidian flex items-center justify-center p-6 relative">
        <div className="aurora" aria-hidden="true" />
        <div className="relative z-10 tilt-card tilt-card-acid rounded-2xl px-8 py-6 flex items-center gap-3">
          <span className="w-2.5 h-2.5 rounded-full bg-acid status-pulse inline-block" />
          <span className="font-mono text-xs font-extrabold uppercase tracking-widest text-stark">
            AUTHENTICATING SESSION...
          </span>
        </div>
      </div>
    );
  }

  if (!session) {
    return (
      <div className="min-h-screen bg-obsidian flex items-center justify-center p-4 sm:p-6 relative">
        <div className="aurora" aria-hidden="true" />

        <div className="relative z-10 w-full max-w-md tilt-card tilt-card-violet rounded-2xl p-6 sm:p-8 space-y-6">
          <div className="flex items-center gap-3">
            <div className="w-12 h-12 rounded-xl bg-acid border-2 border-stark flex items-center justify-center shadow-[4px_4px_0px_#FF2A5F] shrink-0">
              <svg
                className="w-7 h-7 text-obsidian"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.6"
                strokeLinecap="round"
                strokeLinejoin="round"
                aria-hidden="true"
              >
                <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
              </svg>
            </div>
            <div>
              <div className="flex items-center gap-2.5">
                <h1 className="font-display text-2xl font-extrabold tracking-tight text-stark leading-none">
                  PULS3 <span className="text-acid">{"//"}</span> CTRL
                </h1>
                <span className="w-2.5 h-2.5 rounded-full bg-acid text-acid radar-ring inline-block" />
              </div>
              <p className="text-[11px] font-bold text-zinc-400 tracking-widest uppercase mt-1">
                OPERATOR AUTH REQUIRED
              </p>
            </div>
          </div>

          <form onSubmit={handleSignIn} className="space-y-4">
            <div className="space-y-1.5">
              <label
                htmlFor="puls3-auth-email"
                className="block text-[11px] font-extrabold uppercase tracking-widest text-zinc-400"
              >
                Email
              </label>
              <input
                id="puls3-auth-email"
                type="email"
                autoComplete="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="operator@domain.com"
                className="w-full bg-obsidian border-2 border-zinc-700 focus:border-acid rounded-xl px-3.5 py-2.5 text-sm font-mono font-bold text-stark placeholder-zinc-600 outline-none transition-colors"
              />
            </div>

            <div className="space-y-1.5">
              <label
                htmlFor="puls3-auth-password"
                className="block text-[11px] font-extrabold uppercase tracking-widest text-zinc-400"
              >
                Password
              </label>
              <input
                id="puls3-auth-password"
                type="password"
                autoComplete="current-password"
                required
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="••••••••••••"
                className="w-full bg-obsidian border-2 border-zinc-700 focus:border-acid rounded-xl px-3.5 py-2.5 text-sm font-mono font-bold text-stark placeholder-zinc-600 outline-none transition-colors"
              />
            </div>

            {errorMsg && (
              <div
                role="alert"
                className="rounded-xl border-2 border-coral bg-coral/10 px-3.5 py-2.5 font-mono text-xs font-bold text-coral"
              >
                {errorMsg}
              </div>
            )}

            <button
              type="submit"
              disabled={submitting || !isSupabaseConfigured}
              className="brutal-btn-acid w-full py-3 rounded-xl font-display text-sm font-extrabold uppercase tracking-wider disabled:opacity-60 disabled:cursor-not-allowed"
            >
              {submitting ? "VERIFYING..." : "SIGN IN"}
            </button>
          </form>

          <p className="text-[10px] font-mono text-zinc-500 text-center uppercase tracking-widest">
            PRIVATE CONSOLE {"//"} AUTHORIZED ACCOUNTS ONLY
          </p>
        </div>
      </div>
    );
  }

  return <>{children}</>;
}
