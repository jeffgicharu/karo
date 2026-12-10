// The GraphQL explorer: loads examples, runs queries against the live demo as the signed-in reader, and
// filters the schema reference. Plain DOM and fetch, so it runs under the site's strict CSP.
import { onSessionChange, send, type Session } from "./demo-session";

let session: Session | undefined;
onSessionChange((next) => (session = next));

const MAX_LINES = 600;

function isoDay(offsetDays: number): string {
  const day = new Date(Date.now() + offsetDays * 86_400_000);
  // Nairobi is UTC+3 all year: shift before taking the date so late evenings count as the same day there.
  return new Date(day.getTime() + 3 * 3_600_000).toISOString().slice(0, 10);
}

/** Fills the placeholders the examples use for dates, so they always ask about recent days. */
function fillDates(variables: string): string {
  return variables.replace("{30 days ago}", isoDay(-30)).replace("{today}", isoDay(0));
}

function clip(text: string): string {
  const lines = text.split("\n");
  if (lines.length <= MAX_LINES) return text;
  return lines.slice(0, MAX_LINES).join("\n") + `\n… ${lines.length - MAX_LINES} more lines`;
}

export function mountExplorer(): void {
  const form = document.querySelector<HTMLFormElement>("form[data-explorer]");
  if (!form) return;
  const query = form.querySelector<HTMLTextAreaElement>("[data-query]")!;
  const variables = form.querySelector<HTMLTextAreaElement>("[data-variables]")!;
  const status = form.querySelector<HTMLElement>("[data-status]")!;
  const result = form.querySelector<HTMLElement>("[data-result]")!;
  const announce = form.querySelector<HTMLElement>("[data-announce]")!;
  const run = form.querySelector<HTMLButtonElement>("button[type=submit]")!;
  const examples = [...document.querySelectorAll<HTMLButtonElement>("[data-example]")];

  variables.value = fillDates(variables.value);

  for (const button of examples) {
    button.addEventListener("click", () => {
      query.value = button.dataset["query"] ?? "";
      variables.value = fillDates(button.dataset["variables"] ?? "");
      for (const other of examples) other.setAttribute("aria-pressed", String(other === button));
      announce.textContent = `Loaded the example: ${button.dataset["title"]}. Run it to see the answer.`;
    });
  }

  query.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
      event.preventDefault();
      form.requestSubmit();
    }
  });

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    status.removeAttribute("data-ok");

    let parsedVariables: Record<string, unknown> | undefined;
    if (variables.value.trim()) {
      try {
        parsedVariables = JSON.parse(variables.value) as Record<string, unknown>;
      } catch {
        status.dataset["ok"] = "false";
        status.textContent = "The variables are not valid JSON. Check the quotes and commas.";
        return;
      }
    }
    if (!session?.authenticated) {
      status.dataset["ok"] = "false";
      status.textContent = "Sign in above first: the ledger only answers people who are signed in.";
      return;
    }

    run.disabled = true;
    status.textContent = "Running…";
    const started = performance.now();
    try {
      const response = await send("/api/ledger/graphql", {
        method: "POST",
        body: { query: query.value, variables: parsedVariables },
      });
      const elapsed = Math.round(performance.now() - started);
      const text = await response.text();
      let body: { data?: unknown; errors?: { message: string; extensions?: { classification?: string } }[] } | undefined;
      try {
        body = JSON.parse(text);
      } catch {
        // Not JSON: shown as it came.
      }
      const errors = body?.errors ?? [];
      const ok = response.ok && errors.length === 0;
      const forbidden = errors.some((error) => error.extensions?.classification === "FORBIDDEN");
      const parent = session?.user?.role === "PARENT";
      status.dataset["ok"] = String(ok);
      status.textContent = ok
        ? `Answered in ${elapsed} ms.`
        : response.status === 401
          ? "Sign in above first: the ledger only answers people who are signed in."
          : forbidden
            ? parent
              ? "This asks about the whole school, which only staff may see. Sign out and sign in as Peter or Grace."
              : "This is for parents: it asks about the signed-in parent's own children. Sign in as James to try it."
            : errors.length > 0
              ? `${errors.length === 1 ? "One error" : `${errors.length} errors`} in ${elapsed} ms: ${errors[0]!.message}`
            : `The ledger answered ${response.status} in ${elapsed} ms.`;
      result.textContent = clip(body ? JSON.stringify(body, null, 2) : text);
    } catch {
      status.dataset["ok"] = "false";
      status.textContent = "The query did not reach Karo. Please check your connection and try again.";
    } finally {
      run.disabled = false;
    }
  });

  mountFilter();
}

function mountFilter(): void {
  const input = document.querySelector<HTMLInputElement>("[data-filter]");
  const count = document.querySelector<HTMLElement>("[data-filter-count]");
  if (!input || !count) return;
  const items = [...document.querySelectorAll<HTMLElement>("[data-filter-item]")];
  let timer: number | undefined;

  input.addEventListener("input", () => {
    window.clearTimeout(timer);
    timer = window.setTimeout(() => {
      const term = input.value.trim().toLowerCase();
      let shown = 0;
      for (const item of items) {
        const match = !term || (item.dataset["terms"] ?? "").includes(term);
        item.hidden = !match;
        if (match) shown++;
      }
      count.textContent = term ? (shown === 0 ? "Nothing matches." : `${shown} of ${items.length} match.`) : "";
    }, 150);
  });
}
