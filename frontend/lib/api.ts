export const API_URL = (
  process.env.NEXT_PUBLIC_API_URL || "http://localhost:8080"
).replace(/\/+$/, "");

export const WS_URL = `${API_URL}/ws`;

const TOKEN_STORAGE_KEY = "krikbuzz_token";
const USER_STORAGE_KEY = "krikbuzz_user";

export type MatchStatus = "LIVE" | "UPCOMING" | "COMPLETED" | string;
export type UserRole = "FAN" | "ADMIN";
export type PredictionBucket = "0-5" | "6-10" | "11+";

export interface AuthUser {
  id: number;
  email: string;
  name: string;
  role: UserRole;
}

export interface AuthResponse {
  token: string;
  user: AuthUser;
}

export interface Match {
  id: number;
  slug?: string | null;
  title: string;
  status: MatchStatus;
  teamA: string;
  teamB: string;
  scoreA: string | null;
  scoreB: string | null;
  oversA: string | null;
  oversB: string | null;
  runs?: number | null;
  wickets?: number | null;
  legalBalls?: number | null;
  innings?: number | null;
  runRate?: number | null;
  currentSeq: number;
  createdAt?: string;
}

export interface BallEvent {
  id: number;
  matchId: number;
  seq: number;
  overNumber: string;
  runs: number;
  isWicket: boolean;
  extraType: string | null;
  commentary: string | null;
  aiCommentary?: string | null;
  createdAt?: string;
}

export interface BallEventBroadcast {
  ballEvent: BallEvent;
  match: Match;
}

export interface AiCommentaryEvent {
  type?: string;
  ballId?: number;
  seq: number;
  aiCommentary: string;
}

export interface SimulateStatus {
  matchId: number;
  simulating: boolean;
  status?: MatchStatus;
}

export interface CreateMatchInput {
  title: string;
  teamA: string;
  teamB: string;
  status?: MatchStatus;
  scoreA?: string;
  scoreB?: string;
  oversA?: string;
  oversB?: string;
}

export interface Prediction {
  id: number;
  matchId: number;
  userId: number;
  innings: number;
  overNumber: number;
  bucket: PredictionBucket;
  pointsAwarded: number;
  scored: boolean;
  createdAt?: string;
}

export interface LeaderboardEntry {
  userId: number;
  name: string;
  totalPoints: number;
  correctCount: number;
}

export interface ChatMessage {
  id: number;
  matchId: number;
  userId: number;
  userName: string;
  text: string;
  createdAt?: string;
}

export interface AskResponse {
  answer: string;
}

export class ApiError extends Error {
  status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

export function getStoredToken(): string | null {
  if (typeof window === "undefined") return null;
  try {
    return window.localStorage.getItem(TOKEN_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function getStoredUser(): AuthUser | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = window.localStorage.getItem(USER_STORAGE_KEY);
    if (!raw) return null;
    return JSON.parse(raw) as AuthUser;
  } catch {
    return null;
  }
}

export function setStoredAuth(token: string, user: AuthUser): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(TOKEN_STORAGE_KEY, token);
    window.localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(user));
  } catch {
    // ignore storage errors
  }
}

export function clearStoredAuth(): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.removeItem(TOKEN_STORAGE_KEY);
    window.localStorage.removeItem(USER_STORAGE_KEY);
  } catch {
    // ignore storage errors
  }
}

async function apiRequest<T>(path: string, init?: RequestInit): Promise<T> {
  const token = getStoredToken();
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    ...(init?.headers as Record<string, string> | undefined),
  };
  if (token && !headers.Authorization) {
    headers.Authorization = `Bearer ${token}`;
  }

  const response = await fetch(`${API_URL}${path}`, {
    ...init,
    cache: "no-store",
    headers,
  });

  if (!response.ok) {
    let message = `Request failed (${response.status} ${response.statusText})`;
    try {
      const text = await response.text();
      if (text) {
        try {
          const parsed = JSON.parse(text) as { message?: string; error?: string };
          if (parsed.message) {
            message = parsed.message;
          } else if (parsed.error) {
            message = parsed.error;
          } else {
            message = text;
          }
        } catch {
          message = text;
        }
      }
    } catch {
      // ignore read failure
    }
    throw new ApiError(response.status, message);
  }

  return (await response.json()) as T;
}

// --- Auth ---

export function signup(
  email: string,
  password: string,
  name: string
): Promise<AuthResponse> {
  return apiRequest<AuthResponse>("/api/auth/signup", {
    method: "POST",
    body: JSON.stringify({ email, password, name }),
  });
}

export function login(email: string, password: string): Promise<AuthResponse> {
  return apiRequest<AuthResponse>("/api/auth/login", {
    method: "POST",
    body: JSON.stringify({ email, password }),
  });
}

// --- Matches & Live Scoring ---

export function getMatches(): Promise<Match[]> {
  return apiRequest<Match[]>("/api/matches");
}

export function createMatch(payload: CreateMatchInput): Promise<Match> {
  return apiRequest<Match>("/api/matches", {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

export function getMatch(id: number | string): Promise<Match> {
  return apiRequest<Match>(`/api/matches/${id}`);
}

export async function getMatchBalls(
  id: number | string,
  since = 0
): Promise<BallEvent[]> {
  const data = await apiRequest<BallEvent[] | { balls?: BallEvent[] }>(
    `/api/matches/${id}/balls?since=${since}`
  );
  if (Array.isArray(data)) {
    return data;
  }
  return Array.isArray(data.balls) ? data.balls : [];
}

export function startSimulation(id: number | string): Promise<SimulateStatus> {
  return apiRequest<SimulateStatus>(`/api/matches/${id}/simulate/start`, {
    method: "POST",
  });
}

export function stopSimulation(id: number | string): Promise<SimulateStatus> {
  return apiRequest<SimulateStatus>(`/api/matches/${id}/simulate/stop`, {
    method: "POST",
  });
}

export function getSimulationStatus(
  id: number | string
): Promise<SimulateStatus> {
  return apiRequest<SimulateStatus>(`/api/matches/${id}/simulate/status`);
}

// --- Predictions & Leaderboard ---

export function submitPrediction(
  matchId: number | string,
  innings: number,
  over: number,
  bucket: PredictionBucket
): Promise<Prediction> {
  return apiRequest<Prediction>(`/api/matches/${matchId}/predictions`, {
    method: "POST",
    body: JSON.stringify({ innings, over, bucket }),
  });
}

export function getLeaderboard(
  matchId: number | string
): Promise<LeaderboardEntry[]> {
  return apiRequest<LeaderboardEntry[]>(`/api/matches/${matchId}/leaderboard`);
}

// --- Fan Chat ---

export function getChatMessages(
  matchId: number | string
): Promise<ChatMessage[]> {
  return apiRequest<ChatMessage[]>(`/api/matches/${matchId}/chat`);
}

export async function sendChatMessage(
  matchId: number | string,
  text: string
): Promise<ChatMessage> {
  try {
    return await apiRequest<ChatMessage>(`/api/matches/${matchId}/chat`, {
      method: "POST",
      body: JSON.stringify({ text }),
    });
  } catch (err) {
    if (err instanceof ApiError) {
      if (err.status === 401) {
        throw new ApiError(
          401,
          "Your session expired or you are not signed in. Please log in to chat."
        );
      }
      if (err.status === 429) {
        throw new ApiError(
          429,
          "Slow down! Rate limit reached (max 5 messages per 10 seconds)."
        );
      }
      if (err.status === 422) {
        throw new ApiError(
          422,
          "Message blocked by AI moderation. Please keep fan chat respectful."
        );
      }
      if (err.status >= 500) {
        throw new ApiError(
          err.status,
          `Server error (${err.status}): ${err.message}`
        );
      }
    }
    throw err;
  }
}

// --- Ask the Match ---

export function askTheMatch(
  matchId: number | string,
  question: string
): Promise<AskResponse> {
  return apiRequest<AskResponse>(`/api/matches/${matchId}/ask`, {
    method: "POST",
    body: JSON.stringify({ question }),
  });
}
