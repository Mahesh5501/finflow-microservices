export type Session = {
  accessToken: string;
  refreshToken: string;
  userId: number;
  email: string;
  permissions: string[];
  roles: string[];
  orgIds: number[];
  customerStatus?: string;
};

export type Page<T> = { items: T[]; nextCursor?: string | null; hasMore?: boolean };

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

const KEY = "finflow.session";

let session: Session | null = load();
const listeners = new Set<(s: Session | null) => void>();

function load(): Session | null {
  const raw = localStorage.getItem(KEY);
  return raw ? (JSON.parse(raw) as Session) : null;
}

export function currentSession() {
  return session;
}

export function setSession(next: Session | null) {
  session = next;
  if (next) localStorage.setItem(KEY, JSON.stringify(next));
  else localStorage.removeItem(KEY);
  listeners.forEach((l) => l(next));
}

export function onSession(listener: (s: Session | null) => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

type Options = {
  method?: string;
  body?: unknown;
  form?: FormData;
  idempotent?: boolean;
  raw?: boolean;
};

async function send(path: string, options: Options, token?: string): Promise<Response> {
  const headers: Record<string, string> = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (options.body !== undefined) headers["Content-Type"] = "application/json";
  if (options.idempotent) headers["Idempotency-Key"] = crypto.randomUUID();
  return fetch(path, {
    method: options.method ?? (options.body !== undefined || options.form ? "POST" : "GET"),
    headers,
    body: options.form ?? (options.body !== undefined ? JSON.stringify(options.body) : undefined),
  });
}

let refreshing: Promise<boolean> | null = null;

export async function refreshSession(): Promise<boolean> {
  if (!session) return false;
  refreshing ??= (async () => {
    const res = await send("/api/v1/auth/refresh", { body: { refreshToken: session!.refreshToken } });
    if (!res.ok) {
      setSession(null);
      return false;
    }
    setSession(toSession(await res.json()));
    return true;
  })().finally(() => (refreshing = null));
  return refreshing;
}

export async function api<T = unknown>(path: string, options: Options = {}): Promise<T> {
  let res = await send(path, options, session?.accessToken);
  if (res.status === 401 && session && !path.startsWith("/api/v1/auth/")) {
    if (await refreshSession()) res = await send(path, options, session?.accessToken);
  }
  if (!res.ok) throw await toError(res);
  if (options.raw) return res as unknown as T;
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

async function toError(res: Response): Promise<ApiError> {
  let code = `HTTP_${res.status}`;
  let message = res.statusText || "Request failed";
  try {
    const body = await res.json();
    code = body.code ?? body.title ?? code;
    message = body.message ?? body.detail ?? message;
    if (Array.isArray(body.errors) && body.errors.length) {
      message += ": " + body.errors.map((e: any) => `${e.field ?? ""} ${e.message ?? e}`.trim()).join(", ");
    }
  } catch {
    /* body was not JSON */
  }
  return new ApiError(res.status, code, message);
}

export function toSession(body: any): Session {
  return {
    accessToken: body.accessToken,
    refreshToken: body.refreshToken,
    userId: body.userId,
    email: body.email,
    permissions: body.permissions ?? [],
    roles: body.roles ?? [],
    orgIds: body.orgIds ?? [],
    customerStatus: body.customerStatus ?? undefined,
  };
}

export async function login(email: string, password: string) {
  const body = await api("/api/v1/auth/login", { body: { email, password } });
  setSession(toSession(body));
}

export async function logout() {
  const s = session;
  setSession(null);
  if (s) await api("/api/v1/auth/logout", { body: { refreshToken: s.refreshToken } }).catch(() => undefined);
}

export function can(permission: string) {
  return !!session && (session.permissions.includes(permission) || session.permissions.includes("admin:all"));
}

export function money(value: unknown, currency = "INR") {
  if (value === null || value === undefined || value === "") return "-";
  const n = Number(value);
  return `${currency} ${Number.isFinite(n) ? n.toFixed(2) : String(value)}`;
}

export function message(error: unknown) {
  if (error instanceof ApiError) return `${error.code}: ${error.message}`;
  return error instanceof Error ? error.message : String(error);
}
