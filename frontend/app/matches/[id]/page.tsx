"use client";

import { Client, type IMessage } from "@stomp/stompjs";
import Link from "next/link";
import { useParams } from "next/navigation";
import {
  Suspense,
  useCallback,
  useEffect,
  useRef,
  useState,
  type FormEvent,
} from "react";
import SockJS from "sockjs-client";
import { AuthControls } from "@/components/AuthControls";
import { useAuth } from "@/components/AuthContext";
import { StatusBadge } from "@/components/StatusBadge";
import {
  API_URL,
  ApiError,
  askTheMatch,
  getChatMessages,
  getLeaderboard,
  getMatch,
  getMatchBalls,
  getSimulationStatus,
  sendChatMessage,
  startSimulation,
  stopSimulation,
  submitPrediction,
  type AiCommentaryEvent,
  type BallEvent,
  type BallEventBroadcast,
  type ChatMessage,
  type LeaderboardEntry,
  type Match,
  type PredictionBucket,
} from "@/lib/api";

type TabId = "commentary" | "predictions" | "chat" | "ask";

const PREDICTION_BUCKETS: { value: PredictionBucket; label: string; desc: string }[] = [
  { value: "0-5", label: "0–5 Runs", desc: "Tight over" },
  { value: "6-10", label: "6–10 Runs", desc: "Balanced over" },
  { value: "11+", label: "11+ Runs", desc: "Big hitting" },
];

const QUICK_QUESTIONS = [
  "What is the current score?",
  "How many fours and sixes?",
  "What is the current run rate?",
  "Who is the top scorer?",
];

function mergeBalls(existing: BallEvent[], incoming: BallEvent[]): BallEvent[] {
  if (incoming.length === 0) return existing;
  const bySeq = new Map<number, BallEvent>();
  for (const ball of existing) {
    bySeq.set(ball.seq, ball);
  }
  let changed = false;
  for (const ball of incoming) {
    const prev = bySeq.get(ball.seq);
    if (!prev) {
      bySeq.set(ball.seq, ball);
      changed = true;
    } else if (ball.aiCommentary && !prev.aiCommentary) {
      bySeq.set(ball.seq, { ...prev, aiCommentary: ball.aiCommentary });
      changed = true;
    }
  }
  if (!changed && existing.length === bySeq.size) {
    return existing;
  }
  return Array.from(bySeq.values()).sort((a, b) => b.seq - a.seq);
}

function mergeChat(
  existing: ChatMessage[],
  incoming: ChatMessage[]
): ChatMessage[] {
  if (incoming.length === 0) return existing;
  const byId = new Map<number, ChatMessage>();
  for (const msg of existing) byId.set(msg.id, msg);
  let changed = false;
  for (const msg of incoming) {
    if (!byId.has(msg.id)) {
      byId.set(msg.id, msg);
      changed = true;
    }
  }
  if (!changed) return existing;
  return Array.from(byId.values()).sort((a, b) => a.id - b.id);
}

function getBallBadge(ball: BallEvent): { label: string; className: string } {
  if (ball.isWicket) {
    return {
      label: "W",
      className:
        "bg-red-500/20 text-red-400 border-red-500/50 shadow-sm shadow-red-500/20",
    };
  }
  const extra = ball.extraType?.toUpperCase();
  if (extra === "WIDE") {
    return {
      label: "WD",
      className: "bg-amber-500/20 text-amber-300 border-amber-500/50",
    };
  }
  if (extra === "NO_BALL") {
    return {
      label: "NB",
      className: "bg-amber-500/20 text-amber-300 border-amber-500/50",
    };
  }
  if (ball.runs === 6) {
    return {
      label: "6",
      className:
        "bg-emerald-500/20 text-emerald-300 border-emerald-500/50 shadow-sm shadow-emerald-500/20",
    };
  }
  if (ball.runs === 4) {
    return {
      label: "4",
      className:
        "bg-blue-500/20 text-blue-300 border-blue-500/50 shadow-sm shadow-blue-500/20",
    };
  }
  return {
    label: String(ball.runs),
    className: "bg-slate-800/90 text-slate-200 border-slate-700",
  };
}

function formatScore(score: string | null | undefined) {
  return score && score.trim().length > 0 ? score : "0/0";
}

function formatOvers(overs: string | null | undefined) {
  return overs && overs.trim().length > 0 ? `${overs} ov` : "0.0 ov";
}

function computeNextPredictableOver(match: Match | null): number {
  const legalBalls = match?.legalBalls ?? 0;
  return Math.floor(legalBalls / 6) + 1 + (legalBalls % 6 === 0 ? 0 : 1);
}

function MatchCentreFallback() {
  return (
    <div className="min-h-screen flex flex-col">
      <header className="sticky top-0 z-20 border-b border-slate-800/80 bg-[#060a13]/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between px-4 py-3.5 sm:px-6">
          <Link
            href="/"
            className="inline-flex items-center gap-2 rounded-lg border border-slate-800 bg-slate-900/70 px-3 py-1.5 text-sm font-medium text-slate-200"
          >
            <span>&larr;</span>
            Back
          </Link>
        </div>
      </header>
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-6">
        <div className="space-y-5">
          <div className="h-44 animate-pulse rounded-2xl border border-slate-800 bg-[#0e1627]" />
          <div className="h-14 animate-pulse rounded-xl border border-slate-800 bg-[#0e1627]" />
          <div className="h-72 animate-pulse rounded-2xl border border-slate-800 bg-[#0e1627]" />
        </div>
      </main>
    </div>
  );
}

export default function LiveMatchCentrePage() {
  return (
    <Suspense fallback={<MatchCentreFallback />}>
      <LiveMatchCentreContent />
    </Suspense>
  );
}

function LiveMatchCentreContent() {
  const params = useParams<{ id: string }>();
  const matchId = params?.id;
  const { user, isAdmin, openAuthModal, logout } = useAuth();

  const [match, setMatch] = useState<Match | null>(null);
  const [balls, setBalls] = useState<BallEvent[]>([]);
  const [chatMessages, setChatMessages] = useState<ChatMessage[]>([]);
  const [leaderboard, setLeaderboard] = useState<LeaderboardEntry[]>([]);
  const [simulating, setSimulating] = useState(false);
  const [wsConnected, setWsConnected] = useState(false);
  const [loading, setLoading] = useState(true);
  const [actionBusy, setActionBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Mobile/side panel tab state
  const [activeTab, setActiveTab] = useState<TabId>("commentary");
  const [sideTab, setSideTab] = useState<"predictions" | "chat" | "ask">(
    "predictions"
  );

  // Predictions state
  const [selectedBucket, setSelectedBucket] =
    useState<PredictionBucket>("6-10");
  const [submittedOvers, setSubmittedOvers] = useState<Record<string, PredictionBucket>>({});
  const [predBusy, setPredBusy] = useState(false);
  const [predFeedback, setPredFeedback] = useState<{
    type: "success" | "error";
    text: string;
  } | null>(null);

  // Chat state
  const [chatInput, setChatInput] = useState("");
  const [chatBusy, setChatBusy] = useState(false);
  const [chatAlert, setChatAlert] = useState<{
    type: "rate" | "moderation" | "error";
    text: string;
  } | null>(null);

  // Ask the Match state
  const [question, setQuestion] = useState("");
  const [askBusy, setAskBusy] = useState(false);
  const [askError, setAskError] = useState<string | null>(null);
  const [askHistory, setAskHistory] = useState<
    { question: string; answer: string }[]
  >([]);

  const lastSeqRef = useRef(0);
  const resolvedIdRef = useRef<number | null>(null);
  const chatEndRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    chatEndRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
  }, [chatMessages.length]);

  const refreshLeaderboard = useCallback(async () => {
    if (!matchId) return;
    try {
      const board = await getLeaderboard(matchId);
      setLeaderboard(board);
    } catch {
      // non-fatal
    }
  }, [matchId]);

  useEffect(() => {
    if (!matchId) return;

    let active = true;
    let client: Client | null = null;
    lastSeqRef.current = 0;
    resolvedIdRef.current = null;

    async function syncFromRest(sinceSeq: number) {
      const [matchData, ballHistory, simStatus] = await Promise.all([
        getMatch(matchId),
        getMatchBalls(matchId, sinceSeq),
        getSimulationStatus(matchId),
      ]);

      if (!active) return matchData;

      resolvedIdRef.current = matchData.id;
      setMatch(matchData);
      if (ballHistory.length > 0) {
        for (const ball of ballHistory) {
          if (ball.seq > lastSeqRef.current) {
            lastSeqRef.current = ball.seq;
          }
        }
        setBalls((prev) => mergeBalls(prev, ballHistory));
      }
      setSimulating(Boolean(simStatus.simulating));
      setError(null);
      return matchData;
    }

    (async () => {
      let initialMatch: Match | null = null;
      try {
        initialMatch = await syncFromRest(0);
        const [chats, board] = await Promise.all([
          getChatMessages(matchId),
          getLeaderboard(matchId),
        ]);
        if (!active) return;
        setChatMessages((prev) => mergeChat(prev, chats));
        setLeaderboard(board);
      } catch (err) {
        if (!active) return;
        setError(
          err instanceof Error ? err.message : "Failed to load match data."
        );
      } finally {
        if (active) setLoading(false);
      }

      if (!active || !initialMatch) return;

      const numericMatchId = initialMatch.id;
      client = new Client({
        webSocketFactory: () => new SockJS(`${API_URL}/ws`),
        reconnectDelay: 3000,
        heartbeatIncoming: 10000,
        heartbeatOutgoing: 10000,
        onConnect: () => {
          if (!active) return;
          setWsConnected(true);

          client?.subscribe(
            `/topic/matches/${numericMatchId}`,
            (message: IMessage) => {
              if (!active) return;
              try {
                const payload = JSON.parse(message.body) as BallEventBroadcast;
                if (payload.match) {
                  setMatch(payload.match);
                }
                if (payload.ballEvent) {
                  const incoming = payload.ballEvent;
                  if (incoming.seq > lastSeqRef.current) {
                    lastSeqRef.current = incoming.seq;
                  }
                  setBalls((prev) => mergeBalls(prev, [incoming]));
                  // Refresh leaderboard whenever an over finishes.
                  if (incoming.overNumber?.endsWith(".6")) {
                    void getLeaderboard(numericMatchId)
                      .then((b) => {
                        if (active) setLeaderboard(b);
                      })
                      .catch(() => {});
                  }
                }
              } catch (parseErr) {
                console.error("Failed to parse ball payload:", parseErr);
              }
            }
          );

          client?.subscribe(
            `/topic/matches/${numericMatchId}/chat`,
            (message: IMessage) => {
              if (!active) return;
              try {
                const chat = JSON.parse(message.body) as ChatMessage;
                setChatMessages((prev) => mergeChat(prev, [chat]));
              } catch (parseErr) {
                console.error("Failed to parse chat payload:", parseErr);
              }
            }
          );

          client?.subscribe(
            `/topic/matches/${numericMatchId}/commentary`,
            (message: IMessage) => {
              if (!active) return;
              try {
                const ai = JSON.parse(message.body) as AiCommentaryEvent;
                if (ai.aiCommentary) {
                  setBalls((prev) =>
                    prev.map((b) =>
                      b.seq === ai.seq
                        ? { ...b, aiCommentary: ai.aiCommentary }
                        : b
                    )
                  );
                }
              } catch (parseErr) {
                console.error("Failed to parse AI commentary:", parseErr);
              }
            }
          );

          // Catch up any deliveries & chat missed while reconnecting (deduped by seq/id).
          void syncFromRest(lastSeqRef.current).catch(() => {});
          void getChatMessages(numericMatchId)
            .then((chats) => {
              if (active) setChatMessages((prev) => mergeChat(prev, chats));
            })
            .catch(() => {});
        },
        onDisconnect: () => {
          if (active) setWsConnected(false);
        },
        onWebSocketClose: () => {
          if (active) setWsConnected(false);
        },
        onWebSocketError: (event) => {
          console.warn("WebSocket error:", event);
          if (active) setWsConnected(false);
        },
        onStompError: (frame) => {
          console.error("STOMP error:", frame.headers["message"], frame.body);
          if (active) setWsConnected(false);
        },
      });

      client.activate();
    })();

    return () => {
      active = false;
      if (client) {
        void client.deactivate();
      }
    };
  }, [matchId]);

  // Fallback REST polling only while WebSocket is disconnected (deduped by seq).
  useEffect(() => {
    if (!matchId || wsConnected) return;

    let active = true;
    const intervalId = window.setInterval(async () => {
      try {
        const [matchData, newBalls, simStatus, chats] = await Promise.all([
          getMatch(matchId),
          getMatchBalls(matchId, lastSeqRef.current),
          getSimulationStatus(matchId),
          getChatMessages(matchId),
        ]);
        if (!active) return;
        setMatch(matchData);
        if (newBalls.length > 0) {
          for (const ball of newBalls) {
            if (ball.seq > lastSeqRef.current) {
              lastSeqRef.current = ball.seq;
            }
          }
          setBalls((prev) => mergeBalls(prev, newBalls));
        }
        setChatMessages((prev) => mergeChat(prev, chats));
        setSimulating(Boolean(simStatus.simulating));
      } catch {
        // Silent retry during fallback.
      }
    }, 3000);

    return () => {
      active = false;
      window.clearInterval(intervalId);
    };
  }, [matchId, wsConnected]);

  async function handleStartSimulation() {
    if (!matchId) return;
    setActionBusy(true);
    setError(null);
    try {
      const res = await startSimulation(matchId);
      setSimulating(Boolean(res.simulating));
      setMatch((prev) =>
        prev ? { ...prev, status: res.status || "LIVE" } : prev
      );
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "Failed to start simulation."
      );
    } finally {
      setActionBusy(false);
    }
  }

  async function handleStopSimulation() {
    if (!matchId) return;
    setActionBusy(true);
    setError(null);
    try {
      const res = await stopSimulation(matchId);
      setSimulating(Boolean(res.simulating));
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "Failed to stop simulation."
      );
    } finally {
      setActionBusy(false);
    }
  }

  async function handleSubmitPrediction(e: FormEvent) {
    e.preventDefault();
    if (!match) return;
    if (!user) {
      openAuthModal();
      return;
    }
    const targetInnings = match.innings ?? 1;
    const targetOver = computeNextPredictableOver(match);
    const key = `${targetInnings}:${targetOver}`;

    setPredBusy(true);
    setPredFeedback(null);
    try {
      await submitPrediction(
        match.id,
        targetInnings,
        targetOver,
        selectedBucket
      );
      setSubmittedOvers((prev) => ({ ...prev, [key]: selectedBucket }));
      setPredFeedback({
        type: "success",
        text: `Locked in "${selectedBucket}" runs for Over ${targetOver} (Innings ${targetInnings})!`,
      });
      await refreshLeaderboard();
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        openAuthModal();
        return;
      }
      setPredFeedback({
        type: "error",
        text:
          err instanceof Error ? err.message : "Could not submit prediction.",
      });
    } finally {
      setPredBusy(false);
    }
  }

  async function handleSendChat(e: FormEvent) {
    e.preventDefault();
    if (!match) return;
    if (!user) {
      openAuthModal();
      return;
    }
    const text = chatInput.trim();
    if (!text) return;

    setChatBusy(true);
    setChatAlert(null);
    try {
      const saved = await sendChatMessage(match.id, text);
      setChatMessages((prev) => mergeChat(prev, [saved]));
      setChatInput("");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 401) {
          logout();
          setChatAlert({ type: "error", text: err.message });
          openAuthModal();
          return;
        }
        if (err.status === 429) {
          setChatAlert({ type: "rate", text: err.message });
          return;
        }
        if (err.status === 422) {
          setChatAlert({ type: "moderation", text: err.message });
          return;
        }
      }
      setChatAlert({
        type: "error",
        text: err instanceof Error ? err.message : "Failed to send message.",
      });
    } finally {
      setChatBusy(false);
    }
  }

  async function handleAsk(e: FormEvent, preset?: string) {
    e.preventDefault();
    if (!match) return;
    if (!user) {
      openAuthModal();
      return;
    }
    const q = (preset ?? question).trim();
    if (!q) return;

    setAskBusy(true);
    setAskError(null);
    try {
      const res = await askTheMatch(match.id, q);
      setAskHistory((prev) => [{ question: q, answer: res.answer }, ...prev]);
      if (!preset) setQuestion("");
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        openAuthModal();
        return;
      }
      setAskError(
        err instanceof Error ? err.message : "Failed to ask the match AI."
      );
    } finally {
      setAskBusy(false);
    }
  }

  const nextInnings = match?.innings ?? 1;
  const nextOver = computeNextPredictableOver(match);
  const currentPredKey = `${nextInnings}:${nextOver}`;
  const lockedBucket = submittedOvers[currentPredKey];

  const renderCommentaryPanel = () => (
    <div className="space-y-4">
      {balls.length > 0 && (
        <div
          className="flex items-center gap-2 overflow-x-auto rounded-xl border border-slate-800/80 bg-[#0b1220] px-4 py-3"
          aria-label="Recent deliveries"
        >
          <span className="shrink-0 pr-1 text-[11px] font-semibold uppercase tracking-wider text-slate-400">
            Recent
          </span>
          {balls.slice(0, 12).map((ball) => {
            const badge = getBallBadge(ball);
            return (
              <div
                key={ball.seq}
                title={`${ball.overNumber} — ${ball.commentary ?? ""}`}
                className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-full border font-mono text-xs font-extrabold ${badge.className}`}
              >
                {badge.label}
              </div>
            );
          })}
        </div>
      )}

      <section className="overflow-hidden rounded-2xl border border-slate-800 bg-[#0e1627]">
        <div className="flex items-center justify-between border-b border-slate-800/80 px-5 py-3.5">
          <h2 className="text-sm font-bold uppercase tracking-wider text-white">
            Ball-by-Ball Commentary
          </h2>
          <span className="font-mono text-xs text-slate-400">
            {balls.length} {balls.length === 1 ? "delivery" : "deliveries"}
          </span>
        </div>

        {balls.length === 0 ? (
          <div className="px-6 py-14 text-center">
            <p className="text-sm font-medium text-slate-300">
              Waiting for the first delivery...
            </p>
            <p className="mt-1 text-xs text-slate-500">
              Live ball events stream automatically when simulation is active.
            </p>
          </div>
        ) : (
          <ul className="max-h-[620px] divide-y divide-slate-800/70 overflow-y-auto">
            {balls.map((ball, index) => {
              const badge = getBallBadge(ball);
              return (
                <li
                  key={ball.seq}
                  className={`flex items-start gap-3.5 px-4 py-3.5 transition sm:px-5 ${
                    index === 0
                      ? "bg-emerald-500/[0.05]"
                      : "hover:bg-slate-900/40"
                  }`}
                >
                  <div className="flex w-11 shrink-0 flex-col items-end pt-1">
                    <span className="font-mono text-sm font-bold text-slate-200">
                      {ball.overNumber}
                    </span>
                    <span className="font-mono text-[10px] text-slate-500">
                      #{ball.seq}
                    </span>
                  </div>

                  <div
                    className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-full border font-mono text-xs font-extrabold ${badge.className}`}
                  >
                    {badge.label}
                  </div>

                  <div className="min-w-0 flex-1 pt-0.5">
                    <p className="text-sm leading-relaxed text-slate-100">
                      {ball.commentary || "Delivery bowled."}
                    </p>
                    {ball.aiCommentary && (
                      <p className="mt-1.5 rounded-lg border border-emerald-500/20 bg-emerald-500/5 px-2.5 py-1 text-xs italic text-emerald-300/90">
                        AI: {ball.aiCommentary}
                      </p>
                    )}
                    <div className="mt-1 flex items-center gap-2 font-mono text-[11px] text-slate-500">
                      <span>
                        {ball.runs} {ball.runs === 1 ? "run" : "runs"}
                      </span>
                      {ball.extraType && (
                        <span className="rounded bg-amber-500/15 px-1.5 py-0.5 text-[10px] font-semibold text-amber-300">
                          {ball.extraType}
                        </span>
                      )}
                      {ball.isWicket && (
                        <span className="rounded bg-red-500/15 px-1.5 py-0.5 text-[10px] font-semibold text-red-400">
                          WICKET
                        </span>
                      )}
                    </div>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </div>
  );

  const renderPredictionsPanel = () => (
    <div className="space-y-4">
      <section className="rounded-2xl border border-slate-800 bg-[#0e1627] p-5">
        <div className="flex items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-bold uppercase tracking-wider text-white">
              Over Prediction
            </h2>
            <p className="mt-0.5 text-xs text-slate-400">
              Exact = 10 pts &bull; Adjacent = 3 pts &bull; Miss = 0 pts
            </p>
          </div>
          <span className="rounded-full border border-blue-500/30 bg-blue-500/15 px-2.5 py-0.5 font-mono text-xs font-bold text-blue-300">
            Inn {nextInnings} &bull; Ov {nextOver}
          </span>
        </div>

        <form onSubmit={handleSubmitPrediction} className="mt-4 space-y-3">
          <div className="grid grid-cols-3 gap-2">
            {PREDICTION_BUCKETS.map((b) => {
              const selected = selectedBucket === b.value;
              return (
                <button
                  key={b.value}
                  type="button"
                  onClick={() => setSelectedBucket(b.value)}
                  disabled={Boolean(lockedBucket) || predBusy}
                  aria-label={`Select bucket ${b.label}`}
                  className={`cursor-pointer rounded-xl border px-2 py-3 text-center transition focus:outline-none focus:ring-2 focus:ring-emerald-500 disabled:cursor-not-allowed disabled:opacity-60 ${
                    selected
                      ? "border-emerald-500 bg-emerald-500/15 text-emerald-300"
                      : "border-slate-800 bg-slate-900/60 text-slate-300 hover:border-slate-700 hover:text-white"
                  }`}
                >
                  <div className="font-mono text-sm font-extrabold">
                    {b.value}
                  </div>
                  <div className="mt-0.5 text-[10px] text-slate-400">
                    {b.desc}
                  </div>
                </button>
              );
            })}
          </div>

          {predFeedback && (
            <div
              role="alert"
              className={`rounded-lg border px-3 py-2 text-xs ${
                predFeedback.type === "success"
                  ? "border-emerald-500/40 bg-emerald-500/10 text-emerald-300"
                  : "border-red-500/40 bg-red-500/10 text-red-300"
              }`}
            >
              {predFeedback.text}
            </div>
          )}

          {lockedBucket ? (
            <div className="rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-3 py-2 text-center text-xs font-semibold text-emerald-300">
              Locked: {lockedBucket} runs for Over {nextOver}
            </div>
          ) : (
            <button
              type="submit"
              disabled={predBusy}
              className="w-full cursor-pointer rounded-lg bg-emerald-500 py-2.5 text-xs font-bold text-slate-950 transition hover:bg-emerald-400 focus:outline-none focus:ring-2 focus:ring-emerald-400 disabled:opacity-60"
            >
              {!user
                ? "Sign in to Predict"
                : predBusy
                  ? "Submitting..."
                  : `Lock Prediction (${selectedBucket}) for Over ${nextOver}`}
            </button>
          )}
        </form>
      </section>

      <section className="overflow-hidden rounded-2xl border border-slate-800 bg-[#0e1627]">
        <div className="flex items-center justify-between border-b border-slate-800/80 px-5 py-3">
          <h3 className="text-xs font-bold uppercase tracking-wider text-white">
            Leaderboard
          </h3>
          <button
            type="button"
            onClick={refreshLeaderboard}
            aria-label="Refresh leaderboard"
            className="cursor-pointer text-[11px] font-medium text-emerald-400 hover:text-emerald-300"
          >
            Refresh
          </button>
        </div>

        {leaderboard.length === 0 ? (
          <p className="px-5 py-8 text-center text-xs text-slate-500">
            No predictions scored yet. Lock a call for Over {nextOver}!
          </p>
        ) : (
          <ul className="divide-y divide-slate-800/70">
            {leaderboard.map((entry, idx) => (
              <li
                key={entry.userId}
                className="flex items-center justify-between px-5 py-2.5 text-xs"
              >
                <div className="flex items-center gap-2.5">
                  <span
                    className={`flex h-6 w-6 items-center justify-center rounded-full font-mono text-[11px] font-bold ${
                      idx === 0
                        ? "bg-amber-500/20 text-amber-300 ring-1 ring-amber-500/40"
                        : "bg-slate-800 text-slate-400"
                    }`}
                  >
                    {idx + 1}
                  </span>
                  <span className="font-semibold text-slate-100">
                    {entry.name}
                  </span>
                </div>
                <div className="flex items-center gap-3 font-mono">
                  <span className="text-[10px] text-slate-500">
                    {entry.correctCount} exact
                  </span>
                  <span className="font-bold text-emerald-400">
                    {entry.totalPoints} pts
                  </span>
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );

  const renderChatPanel = () => (
    <section className="flex h-[520px] flex-col overflow-hidden rounded-2xl border border-slate-800 bg-[#0e1627]">
      <div className="flex items-center justify-between border-b border-slate-800/80 px-5 py-3">
        <div>
          <h2 className="text-sm font-bold uppercase tracking-wider text-white">
            Fan Chat
          </h2>
          <p className="text-[10px] text-slate-400">
            AI-moderated &bull; Max 5 messages / 10s
          </p>
        </div>
        <span className="font-mono text-[11px] text-slate-500">
          {chatMessages.length} msgs
        </span>
      </div>

      <div className="flex-1 space-y-2.5 overflow-y-auto px-4 py-3">
        {chatMessages.length === 0 ? (
          <p className="py-16 text-center text-xs text-slate-500">
            No messages yet. Kick off the match banter!
          </p>
        ) : (
          chatMessages.map((msg) => (
            <div
              key={msg.id}
              className="rounded-xl border border-slate-800/80 bg-slate-900/60 px-3 py-2"
            >
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-bold text-emerald-300">
                  {msg.userName}
                </span>
                {msg.createdAt && (
                  <span className="font-mono text-[10px] text-slate-500">
                    {new Date(msg.createdAt).toLocaleTimeString([], {
                      hour: "2-digit",
                      minute: "2-digit",
                    })}
                  </span>
                )}
              </div>
              <p className="mt-0.5 text-xs leading-relaxed text-slate-200">
                {msg.text}
              </p>
            </div>
          ))
        )}
        <div ref={chatEndRef} />
      </div>

      {chatAlert && (
        <div
          role="alert"
          className={`mx-3 mb-2 rounded-lg border px-3 py-2 text-xs font-medium ${
            chatAlert.type === "rate"
              ? "border-amber-500/40 bg-amber-500/15 text-amber-300"
              : "border-red-500/40 bg-red-500/15 text-red-300"
          }`}
        >
          {chatAlert.text}
        </div>
      )}

      <form
        onSubmit={handleSendChat}
        className="flex items-center gap-2 border-t border-slate-800/80 p-3"
      >
        <input
          type="text"
          value={chatInput}
          onChange={(e) => setChatInput(e.target.value)}
          maxLength={500}
          aria-label="Fan chat message"
          placeholder={user ? "Say something..." : "Sign in to chat..."}
          className="min-w-0 flex-1 rounded-lg border border-slate-700 bg-slate-950/80 px-3 py-2 text-xs text-white placeholder-slate-500 focus:border-emerald-500 focus:outline-none focus:ring-2 focus:ring-emerald-500/40"
        />
        <button
          type="submit"
          disabled={chatBusy}
          aria-label="Send chat message"
          className="shrink-0 cursor-pointer rounded-lg bg-emerald-500 px-3.5 py-2 text-xs font-bold text-slate-950 transition hover:bg-emerald-400 focus:outline-none focus:ring-2 focus:ring-emerald-400 disabled:opacity-60"
        >
          {user ? (chatBusy ? "..." : "Send") : "Login"}
        </button>
      </form>
    </section>
  );

  const renderAskPanel = () => (
    <section className="flex h-[520px] flex-col overflow-hidden rounded-2xl border border-slate-800 bg-[#0e1627]">
      <div className="border-b border-slate-800/80 px-5 py-3">
        <h2 className="text-sm font-bold uppercase tracking-wider text-white">
          Ask the Match AI
        </h2>
        <p className="text-[10px] text-slate-400">
          Strictly grounded in stored PostgreSQL match facts — never invents
          stats.
        </p>
      </div>

      <div className="flex flex-wrap gap-1.5 border-b border-slate-800/60 px-4 py-2.5">
        {QUICK_QUESTIONS.map((q) => (
          <button
            key={q}
            type="button"
            disabled={askBusy}
            onClick={(e) => handleAsk(e, q)}
            className="cursor-pointer rounded-full border border-slate-700 bg-slate-900/70 px-2.5 py-1 text-[10px] font-medium text-slate-300 transition hover:border-emerald-500/50 hover:text-emerald-300 focus:outline-none focus:ring-2 focus:ring-emerald-500"
          >
            {q}
          </button>
        ))}
      </div>

      <div className="flex-1 space-y-3 overflow-y-auto px-4 py-3">
        {askError && (
          <div
            role="alert"
            className="rounded-lg border border-red-500/40 bg-red-500/10 px-3 py-2 text-xs text-red-300"
          >
            {askError}
          </div>
        )}
        {askHistory.length === 0 ? (
          <p className="py-14 text-center text-xs text-slate-500">
            Ask about the score, overs, run rate, boundaries, extras, or test a
            question the data cannot answer (like &ldquo;Who is the top
            scorer?&rdquo;).
          </p>
        ) : (
          askHistory.map((item, idx) => (
            <div key={idx} className="space-y-1.5">
              <div className="rounded-lg border border-blue-500/20 bg-blue-500/10 px-3 py-2 text-xs font-medium text-blue-200">
                Q: {item.question}
              </div>
              <div className="rounded-lg border border-emerald-500/25 bg-emerald-500/10 px-3 py-2 text-xs leading-relaxed text-slate-100">
                {item.answer}
              </div>
            </div>
          ))
        )}
      </div>

      <form
        onSubmit={(e) => handleAsk(e)}
        className="flex items-center gap-2 border-t border-slate-800/80 p-3"
      >
        <input
          type="text"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          aria-label="Ask a question about this match"
          placeholder={
            user ? "What is the current score?" : "Sign in to ask..."
          }
          className="min-w-0 flex-1 rounded-lg border border-slate-700 bg-slate-950/80 px-3 py-2 text-xs text-white placeholder-slate-500 focus:border-emerald-500 focus:outline-none focus:ring-2 focus:ring-emerald-500/40"
        />
        <button
          type="submit"
          disabled={askBusy}
          aria-label="Submit question"
          className="shrink-0 cursor-pointer rounded-lg bg-emerald-500 px-3.5 py-2 text-xs font-bold text-slate-950 transition hover:bg-emerald-400 focus:outline-none focus:ring-2 focus:ring-emerald-400 disabled:opacity-60"
        >
          {user ? (askBusy ? "..." : "Ask") : "Login"}
        </button>
      </form>
    </section>
  );

  return (
    <div className="min-h-screen flex flex-col">
      {/* Sticky Navbar */}
      <header className="sticky top-0 z-20 border-b border-slate-800/80 bg-[#060a13]/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-2 px-4 py-3 sm:px-6">
          <Link
            href="/"
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-800 bg-slate-900/70 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-700 hover:bg-slate-800 hover:text-white focus:outline-none focus:ring-2 focus:ring-emerald-500 sm:text-sm"
          >
            <span>&larr;</span>
            <span className="hidden sm:inline">Back to Matches</span>
            <span className="sm:hidden">Matches</span>
          </Link>

          <div className="flex items-center gap-2 sm:gap-3">
            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold sm:text-[11px] ${
                wsConnected
                  ? "border-emerald-500/40 bg-emerald-500/15 text-emerald-300"
                  : "border-amber-500/40 bg-amber-500/15 text-amber-300"
              }`}
              aria-live="polite"
            >
              <span
                className={`h-2 w-2 rounded-full ${
                  wsConnected
                    ? "bg-emerald-400 shadow-[0_0_8px_rgba(52,211,153,0.8)]"
                    : "animate-pulse bg-amber-400"
                }`}
              />
              {wsConnected ? "Live Connected" : "Reconnecting..."}
            </span>
            <AuthControls />
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-5 sm:px-6 sm:py-7">
        {error && (
          <div
            role="alert"
            className="mb-5 rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-3 text-sm text-red-300"
          >
            <span className="font-semibold text-red-200">Error:</span> {error}
          </div>
        )}

        {loading ? (
          <div className="space-y-5">
            <div className="h-44 animate-pulse rounded-2xl border border-slate-800 bg-[#0e1627]" />
            <div className="h-14 animate-pulse rounded-xl border border-slate-800 bg-[#0e1627]" />
            <div className="h-72 animate-pulse rounded-2xl border border-slate-800 bg-[#0e1627]" />
          </div>
        ) : !match ? (
          <div className="rounded-2xl border border-slate-800 bg-[#0e1627] px-6 py-16 text-center">
            <h1 className="text-lg font-semibold text-white">
              Match not found
            </h1>
            <p className="mt-1 text-sm text-slate-400">
              We could not locate match &ldquo;{matchId}&rdquo;.
            </p>
            <Link
              href="/"
              className="mt-5 inline-block rounded-lg bg-emerald-500 px-4 py-2 text-sm font-semibold text-slate-950 transition hover:bg-emerald-400"
            >
              Return Home
            </Link>
          </div>
        ) : (
          <div className="space-y-5">
            {/* Prominent Scoreboard Card */}
            <section className="relative overflow-hidden rounded-2xl border border-slate-800 bg-gradient-to-br from-[#0f192d] via-[#0d1525] to-[#0a101d] p-5 shadow-2xl shadow-black/40 sm:p-6">
              <div className="pointer-events-none absolute -right-24 -top-24 h-64 w-64 rounded-full bg-emerald-500/10 blur-3xl" />

              <div className="relative flex flex-wrap items-center justify-between gap-3">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <StatusBadge status={match.status} />
                    <span className="font-mono text-xs text-slate-400">
                      {match.slug === "demo" ? "DEMO" : `Match #${match.id}`}
                    </span>
                    <span className="rounded bg-slate-800/80 px-2 py-0.5 font-mono text-[10px] font-semibold text-slate-300">
                      Innings {match.innings ?? 1}
                    </span>
                  </div>
                  <h1 className="mt-2 text-xl font-extrabold tracking-tight text-white sm:text-3xl">
                    {match.title}
                  </h1>
                </div>

                <div className="flex items-center gap-2.5">
                  <div className="rounded-xl border border-slate-800/90 bg-slate-900/70 px-3 py-1.5 text-right font-mono">
                    <div className="text-[10px] font-semibold uppercase tracking-wider text-slate-400">
                      Run Rate
                    </div>
                    <div className="text-base font-bold text-blue-300 sm:text-lg">
                      {(match.runRate ?? 0).toFixed(2)}
                    </div>
                  </div>
                  <div className="rounded-xl border border-slate-800/90 bg-slate-900/70 px-3 py-1.5 text-right font-mono">
                    <div className="text-[10px] font-semibold uppercase tracking-wider text-slate-400">
                      Seq
                    </div>
                    <div className="text-base font-bold text-emerald-400 sm:text-lg">
                      #{match.currentSeq ?? 0}
                    </div>
                  </div>
                </div>
              </div>

              <div className="relative mt-5 grid gap-3 sm:grid-cols-2 sm:gap-4">
                <div className="flex items-center justify-between rounded-xl border border-blue-500/20 bg-slate-900/60 px-4 py-3.5 sm:px-5">
                  <div className="flex items-center gap-3">
                    <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-blue-500/15 font-mono text-sm font-black text-blue-300 ring-1 ring-blue-500/40">
                      {match.teamA.slice(0, 3).toUpperCase()}
                    </div>
                    <div>
                      <div className="text-[10px] font-medium uppercase tracking-wider text-slate-400">
                        Batting
                      </div>
                      <div className="text-base font-bold text-white sm:text-lg">
                        {match.teamA}
                      </div>
                    </div>
                  </div>
                  <div className="text-right font-mono">
                    <div className="text-2xl font-black tracking-tight text-white sm:text-3xl">
                      {formatScore(match.scoreA)}
                    </div>
                    <div className="text-xs font-semibold text-emerald-400">
                      {formatOvers(match.oversA)}
                    </div>
                  </div>
                </div>

                <div className="flex items-center justify-between rounded-xl border border-slate-800 bg-slate-900/40 px-4 py-3.5 sm:px-5">
                  <div className="flex items-center gap-3">
                    <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-amber-500/15 font-mono text-sm font-black text-amber-300 ring-1 ring-amber-500/40">
                      {match.teamB.slice(0, 3).toUpperCase()}
                    </div>
                    <div>
                      <div className="text-[10px] font-medium uppercase tracking-wider text-slate-400">
                        Bowling
                      </div>
                      <div className="text-base font-bold text-white sm:text-lg">
                        {match.teamB}
                      </div>
                    </div>
                  </div>
                  <div className="text-right font-mono">
                    <div className="text-xl font-bold text-slate-300 sm:text-2xl">
                      {match.scoreB ? match.scoreB : "Yet to bat"}
                    </div>
                    {match.oversB && (
                      <div className="text-xs text-slate-400">
                        {formatOvers(match.oversB)}
                      </div>
                    )}
                  </div>
                </div>
              </div>
            </section>

            {/* Simulator Control Bar (Admin-gated) */}
            <section className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-800 bg-[#0e1627] px-4 py-3 sm:px-5">
              <div className="flex items-center gap-3">
                <span className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                  Simulator
                </span>
                <span
                  className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${
                    simulating
                      ? "border-emerald-500/40 bg-emerald-500/15 text-emerald-300"
                      : "border-slate-700 bg-slate-800/80 text-slate-300"
                  }`}
                >
                  <span
                    className={`h-2 w-2 rounded-full ${
                      simulating
                        ? "animate-pulse bg-emerald-400"
                        : "bg-slate-500"
                    }`}
                  />
                  {simulating ? "Simulating" : "Paused"}
                </span>
              </div>

              {isAdmin ? (
                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    onClick={handleStartSimulation}
                    disabled={actionBusy || simulating}
                    className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg bg-emerald-500 px-3.5 py-1.5 text-xs font-bold text-slate-950 transition hover:bg-emerald-400 focus:outline-none focus:ring-2 focus:ring-emerald-400 disabled:cursor-not-allowed disabled:opacity-45"
                  >
                    <span>&#9654;</span>
                    Start Live Simulation
                  </button>
                  <button
                    type="button"
                    onClick={handleStopSimulation}
                    disabled={actionBusy || !simulating}
                    className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-red-500/40 bg-red-500/15 px-3.5 py-1.5 text-xs font-bold text-red-300 transition hover:bg-red-500/25 focus:outline-none focus:ring-2 focus:ring-red-400 disabled:cursor-not-allowed disabled:opacity-45"
                  >
                    <span>&#9632;</span>
                    Stop Simulation
                  </button>
                </div>
              ) : (
                <span className="text-xs text-slate-400">
                  Admin only —{" "}
                  <button
                    type="button"
                    onClick={openAuthModal}
                    className="cursor-pointer font-semibold text-emerald-400 underline-offset-2 hover:underline"
                  >
                    sign in as ADMIN
                  </button>{" "}
                  to control simulation.
                </span>
              )}
            </section>

            {/* Mobile 4-Tab Bar */}
            <div
              className="grid grid-cols-4 gap-1 rounded-xl border border-slate-800 bg-[#0b1220] p-1 lg:hidden"
              role="tablist"
              aria-label="Match centre sections"
            >
              {(
                [
                  { id: "commentary", label: "Feed" },
                  { id: "predictions", label: "Predict" },
                  { id: "chat", label: "Chat" },
                  { id: "ask", label: "Ask AI" },
                ] as { id: TabId; label: string }[]
              ).map((tab) => (
                <button
                  key={tab.id}
                  type="button"
                  role="tab"
                  aria-selected={activeTab === tab.id}
                  onClick={() => setActiveTab(tab.id)}
                  className={`cursor-pointer rounded-lg py-2 text-xs font-bold transition focus:outline-none focus:ring-2 focus:ring-emerald-500 ${
                    activeTab === tab.id
                      ? "bg-emerald-500 text-slate-950"
                      : "text-slate-400 hover:text-white"
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>

            {/* Mobile Single-Panel View */}
            <div className="lg:hidden">
              {activeTab === "commentary" && renderCommentaryPanel()}
              {activeTab === "predictions" && renderPredictionsPanel()}
              {activeTab === "chat" && renderChatPanel()}
              {activeTab === "ask" && renderAskPanel()}
            </div>

            {/* Desktop Split View */}
            <div className="hidden lg:grid lg:grid-cols-12 lg:gap-5">
              <div className="lg:col-span-7">{renderCommentaryPanel()}</div>
              <div className="space-y-4 lg:col-span-5">
                <div
                  className="grid grid-cols-3 gap-1 rounded-xl border border-slate-800 bg-[#0b1220] p-1"
                  role="tablist"
                  aria-label="Interactive panels"
                >
                  {(
                    [
                      { id: "predictions", label: "Predictions" },
                      { id: "chat", label: "Fan Chat" },
                      { id: "ask", label: "Ask Match" },
                    ] as const
                  ).map((tab) => (
                    <button
                      key={tab.id}
                      type="button"
                      role="tab"
                      aria-selected={sideTab === tab.id}
                      onClick={() => setSideTab(tab.id)}
                      className={`cursor-pointer rounded-lg py-2 text-xs font-bold transition focus:outline-none focus:ring-2 focus:ring-emerald-500 ${
                        sideTab === tab.id
                          ? "bg-emerald-500 text-slate-950"
                          : "text-slate-400 hover:text-white"
                      }`}
                    >
                      {tab.label}
                    </button>
                  ))}
                </div>

                {sideTab === "predictions" && renderPredictionsPanel()}
                {sideTab === "chat" && renderChatPanel()}
                {sideTab === "ask" && renderAskPanel()}
              </div>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
