/** A failed request, with a message fit to show the person using Karo. */
export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

function cookie(name: string): string | undefined {
  return document.cookie
    .split("; ")
    .find((part) => part.startsWith(name + "="))
    ?.slice(name.length + 1);
}

function fallbackMessage(status: number): string {
  if (status === 401) return "Your session has ended. Please sign in again.";
  if (status === 403) return "You do not have access to this.";
  if (status === 404) return "That could not be found.";
  if (status === 429) return "Too many attempts. Please wait a few minutes and try again.";
  if (status >= 500) return "Karo could not complete that just now. Please try again in a moment.";
  return "That did not work. Please check and try again.";
}

function messageFrom(body: unknown): string | undefined {
  if (body && typeof body === "object") {
    const record = body as Record<string, unknown>;
    for (const key of ["message", "detail"]) {
      if (typeof record[key] === "string" && record[key]) return record[key] as string;
    }
  }
  return undefined;
}

/** The gateway sets its CSRF cookie on the first request; make sure there is one before changing anything. */
async function ensureCsrfCookie(): Promise<string | undefined> {
  let token = cookie("XSRF-TOKEN");
  if (!token) {
    await fetch("/api/session", { credentials: "same-origin", headers: { Accept: "application/json" } });
    token = cookie("XSRF-TOKEN");
  }
  return token;
}

export async function http<T>(path: string, options: { method?: string; body?: unknown } = {}): Promise<T> {
  const method = options.method ?? "GET";
  const headers: Record<string, string> = { Accept: "application/json" };
  if (method !== "GET") {
    headers["Content-Type"] = "application/json";
    const token = await ensureCsrfCookie();
    if (token) headers["X-XSRF-TOKEN"] = decodeURIComponent(token);
  }
  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      credentials: "same-origin",
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    });
  } catch {
    throw new ApiError(0, "Karo cannot be reached. Check your internet connection and try again.");
  }
  const text = await response.text();
  let body: unknown;
  try {
    body = text ? JSON.parse(text) : undefined;
  } catch {
    body = undefined;
  }
  if (!response.ok) {
    throw new ApiError(response.status, messageFrom(body) ?? fallbackMessage(response.status));
  }
  return body as T;
}
