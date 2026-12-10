// Runs the reference's examples against the live demo: read-only requests only, as the signed-in reader.
import { onSessionChange, type Session } from "./demo-session";

const BASE = "/api/ledger";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const LABEL_KEYS = ["fullName", "displayName", "name", "admissionNumber", "accountReference", "externalReference"];
const MAX_LINES = 400;

let session: Session | undefined;
onSessionChange((next) => (session = next));

/** IDs seen in earlier answers, offered in every ID field so the reader can follow one record to the next. */
const seen = new Map<string, string>();

function remember(value: unknown) {
  if (Array.isArray(value)) {
    value.forEach(remember);
    return;
  }
  if (!value || typeof value !== "object") return;
  const record = value as Record<string, unknown>;
  for (const [key, item] of Object.entries(record)) {
    if (typeof item === "string" && UUID.test(item) && (key === "id" || key.endsWith("Id")) && !seen.has(item)) {
      const label = LABEL_KEYS.map((name) => record[name]).find((text) => typeof text === "string" && text);
      seen.set(item, label ? `${String(label)} (${key})` : key);
    } else {
      remember(item);
    }
  }
  const list = document.getElementById("seen-ids");
  if (!list) return;
  list.replaceChildren(
    ...[...seen].slice(-200).map(([id, label]) => {
      const option = document.createElement("option");
      option.value = id;
      option.label = label;
      return option;
    }),
  );
}

function url(form: HTMLFormElement): string {
  let path = form.dataset["path"]!;
  const query = new URLSearchParams();
  for (const field of form.querySelectorAll<HTMLInputElement | HTMLSelectElement>("[data-in]")) {
    const value = field.value.trim();
    if (field.dataset["in"] === "path") {
      path = path.replace(`{${field.name}}`, encodeURIComponent(value));
    } else if (value) {
      query.set(field.name, value);
    }
  }
  const search = query.toString();
  return BASE + path + (search ? `?${search}` : "");
}

function clip(text: string): string {
  const lines = text.split("\n");
  if (lines.length <= MAX_LINES) return text;
  return lines.slice(0, MAX_LINES).join("\n") + `\n… ${lines.length - MAX_LINES} more lines`;
}

function messageFor(status: number, body: unknown): string {
  const detail =
    body && typeof body === "object" ? ((body as Record<string, unknown>)["detail"] as string | undefined) : undefined;
  if (status === 401) return "Sign in above first: the API only answers people who are signed in.";
  if (status === 403) return detail ?? "This role may not do that. Try signing in as someone else.";
  return detail ?? "";
}

export function mountTryForms(): void {
  for (const form of document.querySelectorAll<HTMLFormElement>("form[data-try]")) {
    const result = form.querySelector<HTMLElement>("[data-result]")!;
    const status = form.querySelector<HTMLElement>("[data-status]")!;
    const body = form.querySelector<HTMLElement>("[data-body]")!;
    const button = form.querySelector<HTMLButtonElement>("button[type=submit]")!;

    form.addEventListener("submit", async (event) => {
      event.preventDefault();
      const target = url(form);

      if (form.dataset["file"]) {
        if (!session?.authenticated) {
          result.hidden = false;
          status.dataset["ok"] = "false";
          status.textContent = "Sign in above first: the file is only for people who are signed in.";
          body.hidden = true;
          return;
        }
        window.open(target, "_blank", "noopener");
        return;
      }

      button.disabled = true;
      result.hidden = false;
      body.hidden = true;
      status.removeAttribute("data-ok");
      status.textContent = `Sending GET ${target}…`;
      const started = performance.now();
      try {
        const response = await fetch(target, { headers: { Accept: "application/json" } });
        const elapsed = Math.round(performance.now() - started);
        const text = await response.text();
        let parsed: unknown = undefined;
        try {
          parsed = text ? JSON.parse(text) : undefined;
        } catch {
          // Not JSON: shown as it came.
        }
        status.dataset["ok"] = String(response.ok);
        const note = response.ok ? "" : messageFor(response.status, parsed);
        status.textContent =
          `${response.status} ${response.statusText || (response.ok ? "OK" : "")} in ${elapsed} ms`.trim() +
          (note ? `. ${note}` : "");
        if (parsed !== undefined || text) {
          body.textContent = clip(parsed !== undefined ? JSON.stringify(parsed, null, 2) : text);
          body.hidden = false;
        }
        if (response.ok) remember(parsed);
      } catch {
        status.dataset["ok"] = "false";
        status.textContent = "The request did not reach Karo. Please check your connection and try again.";
      } finally {
        button.disabled = false;
      }
    });
  }
}
