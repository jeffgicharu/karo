import { useQuery } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { useSearchParams } from "react-router";
import { dateTime } from "../api/format";
import { graphql } from "../api/graphql";
import type { AuditEntry, Page } from "../api/types";
import { ExportLinks } from "../components/Exports";
import { SelectField, TextField } from "../components/Field";
import { LedgerTable } from "../components/LedgerTable";
import { PageHeader } from "../components/PageHeader";
import { Words } from "../components/Words";
import { Pagination } from "../components/Pagination";
import { Empty, ErrorState, Loading } from "../components/States";

const AUDIT = `query($filter: AuditFilter, $page: Int!) {
  auditLog(filter: $filter, page: $page, size: 30) {
    page size total
    items { id occurredAt actorName action actionLabel subjectType subjectId summary }
  }
}`;

const ACTIONS: [string, string][] = [
  ["PAYMENT_ALLOCATED", "Payment applied"],
  ["ALLOCATION_REVERSED", "Payment taken back"],
  ["REFUND_REQUESTED", "Refund requested"],
  ["REFUND_PAID", "Refund paid"],
  ["SUGGESTION_DISMISSED", "Suggestion dismissed"],
  ["REMINDERS_REQUESTED", "Reminders sent"],
  ["INVOICES_ISSUED", "Term invoices issued"],
  ["CHARGE_ADDED", "Charge added"],
  ["CREDIT_GRANTED", "Credit granted"],
  ["STUDENT_ENROLLED", "Student enrolled"],
  ["STUDENT_UPDATED", "Student updated"],
  ["STUDENTS_IMPORTED", "Students imported"],
  ["TERM_CREATED", "Term created"],
  ["FEE_STRUCTURE_SET", "Fees set"],
  ["DATA_EXPORTED", "Data exported"],
];

/** The page an entry is about, when it has one. */
function subjectPage(type: string, id: string | null): string | undefined {
  if (!id) return undefined;
  if (type === "PAYMENT") return "/payments/" + id;
  if (type === "STUDENT") return "/students/" + id;
  return undefined;
}

/** A Nairobi calendar day as the moment it starts, for filtering. */
function startOfDay(day: string): string {
  return new Date(day + "T00:00:00+03:00").toISOString();
}

function nextDay(day: string): string {
  const d = new Date(day + "T00:00:00+03:00");
  d.setUTCDate(d.getUTCDate() + 1);
  return d.toISOString();
}

export function Audit() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get("page") ?? 0) || 0);
  const current = {
    action: params.get("action") ?? "",
    search: params.get("search") ?? "",
    from: params.get("from") ?? "",
    to: params.get("to") ?? "",
  };
  const [draft, setDraft] = useState(current);
  const filter = {
    action: current.action || undefined,
    search: current.search || undefined,
    from: current.from ? startOfDay(current.from) : undefined,
    until: current.to ? nextDay(current.to) : undefined,
  };
  const query = useQuery({
    queryKey: ["audit", filter, page],
    queryFn: () => graphql<{ auditLog: Page<AuditEntry> }>(AUDIT, { filter, page }),
  });
  const apply = (event: FormEvent) => {
    event.preventDefault();
    const next = new URLSearchParams();
    for (const [key, value] of Object.entries(draft)) if (value.trim()) next.set(key, value.trim());
    setParams(next);
  };
  const data = query.data?.auditLog;
  return (
    <>
      <PageHeader
        title="Audit log"
        description="Every decision about money and every change to the school's set-up: who, what and when. Nothing here can be edited."
        actions={<ExportLinks report="audit-log" what="the whole audit log" />}
      />
      <div className="filters-box">
      <form className="filters" onSubmit={apply} aria-label="Filter the audit log">
        <SelectField label="What happened" value={draft.action} onChange={(e) => setDraft({ ...draft, action: e.target.value })}>
          <option value="">Anything</option>
          {ACTIONS.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </SelectField>
        <TextField
          className="field--wide"
          label="Search"
          hint="A name, reference or word in the details"
          type="search"
          value={draft.search}
          onChange={(e) => setDraft({ ...draft, search: e.target.value })}
        />
        <fieldset className="field field--wide date-range">
          <legend>Dates</legend>
          <div className="date-range__fields">
            <TextField label="From" type="date" value={draft.from} onChange={(e) => setDraft({ ...draft, from: e.target.value })} />
            <TextField label="To" type="date" value={draft.to} onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
          </div>
        </fieldset>
        <button type="submit" className="button filters__submit">
          Show
        </button>
      </form>
      </div>
      {query.isPending && <Loading what="the audit log" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {data && data.total === 0 &&
        (Object.values(current).some(Boolean) ? (
          <Empty title="Nothing matches">No entries match these filters.</Empty>
        ) : (
          <Empty title="Nothing recorded yet">Decisions about money and changes to the school's set-up will appear here.</Empty>
        ))}
      {data && data.total > 0 && (
        <section className="stack" aria-label="Entries">
          <LedgerTable
            caption="Audit log entries, newest first"
            captionHidden
            rowKey={(e) => e.id}
            rows={data.items}
            compact={(e) => ({
              to: subjectPage(e.subjectType, e.subjectId),
              title: e.actionLabel,
              figure: <span className="muted">{dateTime(e.occurredAt)}</span>,
              detail: e.summary,
              meta: "By " + e.actorName,
            })}
            columns={[
              { key: "when", header: "When", cell: (e) => dateTime(e.occurredAt) },
              { key: "who", header: "Who", cell: (e) => e.actorName },
              { key: "what", header: "What", rowHeader: true, cell: (e) => e.actionLabel },
              { key: "details", header: "Details", cell: (e) => <Words text={e.summary} /> },
            ]}
          />
          <Pagination
            page={data.page}
            size={data.size}
            total={data.total}
            label="entries"
            onPage={(next) => {
              const copy = new URLSearchParams(params);
              if (next === 0) copy.delete("page");
              else copy.set("page", String(next));
              setParams(copy);
            }}
          />
        </section>
      )}
    </>
  );
}
