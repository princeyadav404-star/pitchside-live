"use client";

import { useAuth } from "@/components/AuthContext";

export function AuthControls() {
  const { user, isAdmin, openAuthModal, logout } = useAuth();

  if (!user) {
    return (
      <button
        type="button"
        onClick={openAuthModal}
        aria-label="Open login or sign up dialog"
        className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-slate-700 bg-slate-900/80 px-3 py-1.5 text-xs font-semibold text-slate-100 transition hover:border-emerald-500/60 hover:bg-slate-800 focus:outline-none focus:ring-2 focus:ring-emerald-500"
      >
        Login / Sign Up
      </button>
    );
  }

  return (
    <div className="flex items-center gap-2">
      <div className="hidden items-center gap-2 rounded-lg border border-slate-800 bg-slate-900/80 px-2.5 py-1 sm:flex">
        <span className="max-w-[110px] truncate text-xs font-semibold text-slate-100">
          {user.name}
        </span>
        <span
          className={`rounded-full px-1.5 py-0.5 text-[9px] font-extrabold uppercase tracking-wider ${
            isAdmin
              ? "bg-amber-500/20 text-amber-300 ring-1 ring-amber-500/40"
              : "bg-blue-500/20 text-blue-300 ring-1 ring-blue-500/40"
          }`}
        >
          {user.role}
        </span>
      </div>
      <button
        type="button"
        onClick={logout}
        aria-label="Log out"
        className="cursor-pointer rounded-lg border border-slate-800 bg-slate-900/70 px-2.5 py-1.5 text-xs font-medium text-slate-300 transition hover:border-red-500/40 hover:bg-red-500/10 hover:text-red-300 focus:outline-none focus:ring-2 focus:ring-red-500"
      >
        Logout
      </button>
    </div>
  );
}
