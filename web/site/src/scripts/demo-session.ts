// Signs a reader of the developer pages in to the live demo, so the examples run against real data. The
// site and the API share an origin: the gateway's session cookie and its CSRF cookie work here as in the app.

export interface Session {
  authenticated: boolean;
  demo: boolean;
  user: { displayName: string; role: string } | null;
}

export type Persona = "bursar" | "head" | "parent";

const ROLE_NAMES: Record<string, string> = {
  BURSAR: "bursar",
  SCHOOL_ADMIN: "head teacher",
  PARENT: "parent",
  PLATFORM_ADMIN: "platform admin",
};

function cookie(name: string): string | undefined {
  return document.cookie
    .split("; ")
    .find((part) => part.startsWith(name + "="))
    ?.slice(name.length + 1);
}

export async function currentSession(): Promise<Session> {
  const response = await fetch("/api/session", { headers: { Accept: "application/json" } });
  if (!response.ok) throw new Error(`The API answered ${response.status}`);
  return (await response.json()) as Session;
}

/** Sends a change through the gateway with the CSRF token it asks for. */
export async function send(path: string, init: { method: string; body?: unknown }): Promise<Response> {
  if (!cookie("XSRF-TOKEN")) await currentSession();
  const request: RequestInit = {
    method: init.method,
    headers: {
      Accept: "application/json",
      "Content-Type": "application/json",
      "X-XSRF-TOKEN": decodeURIComponent(cookie("XSRF-TOKEN") ?? ""),
    },
  };
  if (init.body !== undefined) request.body = JSON.stringify(init.body);
  return fetch(path, request);
}

export function describeSession(session: Session): string {
  if (!session.authenticated || !session.user) return "Not signed in.";
  const role = ROLE_NAMES[session.user.role] ?? session.user.role.toLowerCase();
  return `Signed in as ${session.user.displayName}, ${role}${session.demo ? ", on the demo" : ""}.`;
}

type Listener = (session: Session) => void;
const listeners: Listener[] = [];

/** Lets other scripts on the page react when the reader signs in or out. */
export function onSessionChange(listener: Listener): void {
  listeners.push(listener);
}

function announce(session: Session) {
  for (const listener of listeners) listener(session);
}

/** Wires every [data-demo-session] block on the page. */
export function mountDemoSession(): void {
  for (const root of document.querySelectorAll<HTMLElement>("[data-demo-session]")) {
    const status = root.querySelector<HTMLElement>("[data-session-status]")!;
    const signedOut = root.querySelector<HTMLElement>("[data-signed-out]")!;
    const signedIn = root.querySelector<HTMLElement>("[data-signed-in]")!;
    const error = root.querySelector<HTMLElement>("[data-session-error]")!;

    const show = (session: Session) => {
      status.textContent = describeSession(session);
      signedOut.hidden = session.authenticated;
      signedIn.hidden = !session.authenticated;
      root.dataset["state"] = session.authenticated ? "in" : "out";
      announce(session);
    };

    const fail = (message: string) => {
      error.textContent = message;
      error.hidden = false;
    };

    for (const button of root.querySelectorAll<HTMLButtonElement>("[data-persona]")) {
      button.addEventListener("click", async () => {
        error.hidden = true;
        button.disabled = true;
        try {
          const response = await send("/api/session/demo", {
            method: "POST",
            body: { persona: button.dataset["persona"] as Persona },
          });
          if (!response.ok) throw new Error();
          show((await response.json()) as Session);
        } catch {
          fail("Signing in did not work just now. Please try again in a moment.");
        } finally {
          button.disabled = false;
        }
      });
    }

    root.querySelector<HTMLButtonElement>("[data-sign-out]")?.addEventListener("click", async () => {
      error.hidden = true;
      try {
        await send("/api/session/logout", { method: "POST" });
        show(await currentSession());
      } catch {
        fail("Signing out did not work just now. Please try again.");
      }
    });

    currentSession()
      .then(show)
      .catch(() => {
        status.textContent = "The live API is not answering, so the examples cannot run.";
      });
  }
}
