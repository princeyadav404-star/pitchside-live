"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { AuthControls } from "@/components/AuthControls";
import { StatusBadge } from "@/components/StatusBadge";
import { createMatch, getMatches, type Match } from "@/lib/api";

const DEMO_MATCH_TEMPLATE = {
  title: "IND vs AUS - 3rd T20I",
  teamA: "IND",
  teamB: "AUS",
  status: "UPCOMING",
};

function formatScore(score: string | null) {
  return score && score.trim().length > 0 ? score : "0/0";
}

function formatOvers(overs: string | null) {
  return overs && overs.trim().length > 0 ? `${overs} ov` : "0.0 ov";
}

function sortMatches(data: Match[]): Match[] {
  return [...data].sort((a, b) => {
    const aDemo = a.slug === "demo" ? -1 : 0;
    const bDemo = b.slug === "demo" ? -1 : 0;
    if (aDemo !== bDemo) return aDemo - bDemo;
    const rank = (s: string) =>
      s === "LIVE" ? 0 : s === "UPCOMING" ? 1 : 2;
    const diff = rank(a.status) - rank(b.status);
    return diff !== 0 ? diff : b.id - a.id;
  });
}

export default function HomePage() {
  const [matches, setMatches] = useState<Match[]>([]);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadMatches = useCallback(async () => {
    try {
      setError(null);
      const data = await getMatches();
      setMatches(sortMatches(data));
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to load matches from the backend."
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const data = await getMatches();
        if (!active) return;
        setMatches(sortMatches(data));
        setError(null);
      } catch (err) {
        if (!active) return;
        setError(
          err instanceof Error
            ? err.message
            : "Unable to load matches from the backend."
        );
      } finally {
        if (active) setLoading(false);
      }
    })();

    return () => {
      active = false;
    };
  }, []);

  async function handleCreateDemoMatch() {
    setCreating(true);
    setError(null);
    try {
      await createMatch(DEMO_MATCH_TEMPLATE);
      await loadMatches();
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "Failed to create demo match."
      );
    } finally {
      setCreating(false);
    }
  }

  const demoMatch = matches.find((m) => m.slug === "demo") ?? null;
  const otherMatches = matches.filter((m) => m.slug !== "demo");
  const liveCount = matches.filter((m) => m.status === "LIVE").length;

  return (
    <div className="min-h-screen flex flex-col">
      {/* Top Navbar */}
      <header className="sticky top-0 z-20 border-b border-slate-800/80 bg-[#060a13]/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-3 px-4 py-3.5 sm:px-6">
          <Link href="/" className="flex items-center gap-2.5 sm:gap-3">
            <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-emerald-500 to-teal-600 shadow-lg shadow-emerald-500/20">
              <span className="text-lg font-black text-slate-950">K</span>
            </div>
            <div className="flex flex-col">
              <div className="flex items-center gap-2">
                <span className="text-base font-extrabold tracking-tight text-white sm:text-lg">
                  Krikbuzz Live
                </span>
                <span className="inline-flex items-center gap-1.5 rounded-full border border-slate-700/80 bg-slate-900/80 px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wider text-slate-300">
                  <span className="relative flex h-2 w-2">
                    <span
                      className={`absolute inline-flex h-full w-full animate-ping rounded-full opacity-75 ${
                        liveCount > 0 ? "bg-red-400" : "bg-emerald-400"
                      }`}
                    />
                    <span
                      className={`relative inline-flex h-2 w-2 rounded-full ${
                        liveCount > 0 ? "bg-red-500" : "bg-emerald-500"
                      }`}
                    />
                  </span>
                  {liveCount > 0 ? `${liveCount} Live` : "Online"}
                </span>
              </div>
              <span className="hidden text-[11px] font-medium text-slate-400 sm:block">
                Real-Time Ball-by-Ball Match Centre
              </span>
            </div>
          </Link>

          <div className="flex items-center gap-2 sm:gap-3">
            <AuthControls />
            <button
              type="button"
              onClick={handleCreateDemoMatch}
              disabled={creating}
              aria-label="Create a new match"
              className="hidden cursor-pointer items-center gap-1.5 rounded-lg bg-emerald-500 px-3.5 py-1.5 text-xs font-semibold text-slate-950 shadow-lg shadow-emerald-500/20 transition hover:bg-emerald-400 focus:outline-none focus:ring-2 focus:ring-emerald-400 disabled:cursor-not-allowed disabled:opacity-60 sm:inline-flex"
            >
              {creating ? "Creating..." : "+ New Match"}
            </button>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-6 sm:py-8">
        <div className="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-white sm:text-3xl">
              Match Schedule &amp; Live Scores
            </h1>
            <p className="mt-1 text-sm text-slate-400">
              Jump into the always-live demo match or browse every fixture.
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={handleCreateDemoMatch}
              disabled={creating}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg bg-emerald-500 px-3.5 py-1.5 text-xs font-semibold text-slate-950 sm:hidden"
            >
              {creating ? "Creating..." : "+ New Match"}
            </button>
            {!loading && matches.length > 0 && (
              <button
                type="button"
                onClick={loadMatches}
                aria-label="Refresh match list"
                className="rounded-lg border border-slate-800 bg-slate-900/70 px-3 py-1.5 text-xs font-medium text-slate-300 transition hover:border-slate-700 hover:bg-slate-800 hover:text-white focus:outline-none focus:ring-2 focus:ring-emerald-500"
              >
                Refresh
              </button>
            )}
          </div>
        </div>

        {error && (
          <div
            role="alert"
            className="mb-6 rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-3 text-sm text-red-300"
          >
            <span className="font-semibold text-red-200">Error:</span> {error}
          </div>
        )}

        {/* Loading Skeleton */}
        {loading ? (
          <div className="space-y-5">
            <div className="h-36 animate-pulse rounded-2xl border border-slate-800 bg-[#0e1627]" />
            <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
              {Array.from({ length: 3 }).map((_, idx) => (
                <div
                  key={idx}
                  className="h-44 animate-pulse rounded-2xl border border-slate-800/80 bg-[#0e1627]"
                />
              ))}
            </div>
          </div>
        ) : matches.length === 0 ? (
          <div className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-slate-800 bg-[#0e1627]/60 px-6 py-16 text-center">
            <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-slate-800/80 text-2xl">
              🏏
            </div>
            <h2 className="mt-4 text-lg font-semibold text-white">
              No matches yet
            </h2>
            <p className="mt-1 max-w-sm text-sm text-slate-400">
              Create your first fixture to launch the real-time scoreboard and
              ball-by-ball simulator.
            </p>
            <button
              type="button"
              onClick={handleCreateDemoMatch}
              disabled={creating}
              className="mt-6 inline-flex cursor-pointer items-center gap-2 rounded-lg bg-emerald-500 px-5 py-2.5 text-sm font-semibold text-slate-950 transition hover:bg-emerald-400 disabled:opacity-60"
            >
              {creating ? "Creating..." : "+ Create Demo Match"}
            </button>
          </div>
        ) : (
          <div className="space-y-6">
            {/* Highlighted Always-Live Demo Match */}
            {demoMatch && (
              <Link
                href="/matches/demo"
                aria-label={`Open Live Demo Match: ${demoMatch.title}`}
                className="group relative block overflow-hidden rounded-2xl border border-emerald-500/40 bg-gradient-to-br from-[#0f2224] via-[#0e1729] to-[#0a101d] p-5 shadow-xl shadow-emerald-950/30 transition duration-200 hover:-translate-y-0.5 hover:border-emerald-400/70 sm:p-6"
              >
                <div className="pointer-events-none absolute -right-16 -top-16 h-48 w-48 rounded-full bg-emerald-500/15 blur-3xl" />
                <div className="relative flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-500/20 px-2.5 py-0.5 text-[11px] font-bold uppercase tracking-wider text-emerald-300 ring-1 ring-emerald-500/40">
                        Live Demo Match
                      </span>
                      <StatusBadge status={demoMatch.status} />
                      <span className="font-mono text-xs text-slate-400">
                        /matches/demo
                      </span>
                    </div>
                    <h2 className="mt-2.5 text-xl font-extrabold text-white transition group-hover:text-emerald-300 sm:text-2xl">
                      {demoMatch.title}
                    </h2>
                    <p className="mt-1 text-xs text-slate-400">
                      Always-live auto-simulated T20 feed with predictions, fan
                      chat, and Ask the Match AI.
                    </p>
                  </div>

                  <div className="flex items-center justify-between gap-6 border-t border-slate-800/80 pt-3 sm:border-t-0 sm:pt-0">
                    <div className="text-left font-mono sm:text-right">
                      <div className="text-xs font-semibold uppercase tracking-wider text-blue-300">
                        {demoMatch.teamA} vs {demoMatch.teamB}
                      </div>
                      <div className="text-3xl font-black tracking-tight text-white">
                        {formatScore(demoMatch.scoreA)}
                      </div>
                      <div className="text-xs font-medium text-emerald-400">
                        {formatOvers(demoMatch.oversA)}
                        {demoMatch.runRate != null
                          ? ` • RR ${demoMatch.runRate.toFixed(2)}`
                          : ""}
                      </div>
                    </div>
                    <span className="shrink-0 rounded-lg bg-emerald-500 px-3.5 py-2 text-xs font-bold text-slate-950 transition group-hover:bg-emerald-400">
                      Watch Live &rarr;
                    </span>
                  </div>
                </div>
              </Link>
            )}

            {/* Other Matches Grid */}
            {otherMatches.length > 0 && (
              <div>
                <h2 className="mb-3 text-sm font-bold uppercase tracking-wider text-slate-400">
                  All Fixtures
                </h2>
                <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
                  {otherMatches.map((match) => (
                    <Link
                      key={match.id}
                      href={`/matches/${match.id}`}
                      className="group relative flex flex-col justify-between overflow-hidden rounded-2xl border border-slate-800/90 bg-[#0e1627] p-5 transition duration-200 hover:-translate-y-0.5 hover:border-emerald-500/50 hover:bg-[#111b30] hover:shadow-xl hover:shadow-emerald-950/30"
                    >
                      <div>
                        <div className="flex items-center justify-between gap-2">
                          <StatusBadge status={match.status} />
                          <span className="font-mono text-[11px] text-slate-500">
                            Match #{match.id}
                          </span>
                        </div>

                        <h3 className="mt-3 text-base font-bold text-white transition group-hover:text-emerald-300">
                          {match.title}
                        </h3>

                        <div className="mt-4 space-y-2.5 border-t border-slate-800/80 pt-4">
                          <div className="flex items-center justify-between">
                            <div className="flex items-center gap-2.5">
                              <span className="flex h-7 w-7 items-center justify-center rounded-md bg-blue-500/15 font-mono text-[11px] font-bold text-blue-300 ring-1 ring-blue-500/30">
                                {match.teamA.slice(0, 3).toUpperCase()}
                              </span>
                              <span className="text-sm font-semibold text-slate-100">
                                {match.teamA}
                              </span>
                            </div>
                            <div className="text-right font-mono">
                              <span className="text-sm font-bold text-white">
                                {formatScore(match.scoreA)}
                              </span>
                              <span className="ml-1.5 text-xs text-slate-400">
                                ({formatOvers(match.oversA)})
                              </span>
                            </div>
                          </div>

                          <div className="flex items-center justify-between">
                            <div className="flex items-center gap-2.5">
                              <span className="flex h-7 w-7 items-center justify-center rounded-md bg-amber-500/15 font-mono text-[11px] font-bold text-amber-300 ring-1 ring-amber-500/30">
                                {match.teamB.slice(0, 3).toUpperCase()}
                              </span>
                              <span className="text-sm font-semibold text-slate-100">
                                {match.teamB}
                              </span>
                            </div>
                            <div className="text-right font-mono">
                              <span className="text-sm font-bold text-slate-300">
                                {match.scoreB ? match.scoreB : "Yet to bat"}
                              </span>
                              {match.oversB && (
                                <span className="ml-1.5 text-xs text-slate-400">
                                  ({formatOvers(match.oversB)})
                                </span>
                              )}
                            </div>
                          </div>
                        </div>
                      </div>

                      <div className="mt-5 flex items-center justify-between border-t border-slate-800/60 pt-3 text-xs font-medium text-slate-400">
                        <span>Ball seq: {match.currentSeq ?? 0}</span>
                        <span className="text-emerald-400 transition group-hover:translate-x-0.5">
                          Open Match Centre &rarr;
                        </span>
                      </div>
                    </Link>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}
      </main>
    </div>
  );
}
