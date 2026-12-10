import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CircleAlert, MessageSquareText } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Link, useSearchParams } from "react-router";
import { date, kes, plural } from "../api/format";
import { graphql } from "../api/graphql";
import { http } from "../api/http";
import type { ArrearsRow, Page, SchoolClass } from "../api/types";
import { useAnnounce } from "../components/Announcer";
import { Dialog } from "../components/Dialog";
import { ExportLinks } from "../components/Exports";
import { SelectField, TextField } from "../components/Field";
import { LedgerTable } from "../components/LedgerTable";
import { Money } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { Empty, ErrorState, Loading } from "../components/States";
import { DaysOwing } from "../components/Tags";

const ARREARS = `query($classId: ID, $minimum: Long, $page: Int!) {
  classes { id name }
  arrears(classId: $classId, minimumBalanceMinor: $minimum, page: $page, size: 25) {
    page size total owedMinor
    items { studentId admissionNumber fullName className balanceMinor oldestUnpaidOn daysOwing guardianName guardianPhone }
  }
}`;

function shillingsToMinor(text: string | null): number | undefined {
  if (!text) return undefined;
  const value = Number(text.replace(/[,\s]/g, ""));
  return Number.isFinite(value) && value > 0 ? Math.round(value * 100) : undefined;
}

export function Arrears() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get("page") ?? 0) || 0);
  const classId = params.get("classId") || undefined;
  const minimumText = params.get("minimum");
  const minimum = shillingsToMinor(minimumText);
  const [draft, setDraft] = useState({ classId: classId ?? "", minimum: minimumText ?? "" });
  const [reminding, setReminding] = useState(false);
  const query = useQuery({
    queryKey: ["arrears", classId, minimum, page],
    queryFn: () => graphql<{ classes: SchoolClass[]; arrears: Page<ArrearsRow> & { owedMinor: number } }>(ARREARS, { classId, minimum, page }),
  });
  const apply = (event: FormEvent) => {
    event.preventDefault();
    const next = new URLSearchParams();
    if (draft.classId) next.set("classId", draft.classId);
    if (draft.minimum.trim()) next.set("minimum", draft.minimum.trim());
    setParams(next);
  };
  const data = query.data?.arrears;
  return (
    <>
      <PageHeader
        title="Arrears"
        description="Families with fees still owed, the most owed first, and how long the oldest unpaid fee has been due."
        actions={
          <>
            <button type="button" className="button" onClick={() => setReminding(true)}>
              <MessageSquareText size={18} aria-hidden="true" />
              Send reminders
            </button>
            <ExportLinks
              report="arrears"
              filters={{ classId, minimumBalanceMinor: minimum ? String(minimum) : undefined }}
              what="the arrears list"
            />
          </>
        }
      />
      <form className="filters" onSubmit={apply} aria-label="Filter arrears">
        <SelectField label="Class" value={draft.classId} onChange={(e) => setDraft({ ...draft, classId: e.target.value })}>
          <option value="">All classes</option>
          {query.data?.classes.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </SelectField>
        <TextField
          label="Owing at least (KES)"
          inputMode="decimal"
          value={draft.minimum}
          onChange={(e) => setDraft({ ...draft, minimum: e.target.value })}
        />
        <button type="submit" className="button">
          Show
        </button>
      </form>
      {query.isPending && <Loading what="arrears" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {data && data.total === 0 && <Empty title="No one owes money">Every family matching the filters is paid up.</Empty>}
      {data && data.total > 0 && (
        <section className="stack" aria-label="Students in arrears">
          <p role="status">
            {plural(data.total, "student")} owe <strong>{kes(data.owedMinor)}</strong> between them.
          </p>
          <LedgerTable
            caption="Students in arrears, most owed first"
            captionHidden
            rowKey={(r) => r.studentId}
            rows={data.items}
            columns={[
              {
                key: "student",
                header: "Student",
                rowHeader: true,
                cell: (r) => (
                  <Link to={"/students/" + r.studentId}>
                    {r.fullName} <span className="figures">({r.admissionNumber})</span>
                  </Link>
                ),
              },
              { key: "class", header: "Class", cell: (r) => r.className ?? <span className="muted">None</span> },
              { key: "owed", header: "Owed", numeric: true, cell: (r) => <Money minor={r.balanceMinor} className="owed" /> },
              {
                key: "since",
                header: "Unpaid since",
                cell: (r) => (
                  <span className="stack stack--s">
                    <span>{r.oldestUnpaidOn ? date(r.oldestUnpaidOn) : "Not invoiced"}</span>
                    <DaysOwing days={r.daysOwing} />
                  </span>
                ),
              },
              {
                key: "guardian",
                header: "Guardian",
                cell: (r) =>
                  r.guardianName ? (
                    <span className="stack stack--s">
                      <span>{r.guardianName}</span>
                      <a className="figures" href={"tel:+" + r.guardianPhone}>
                        {r.guardianPhone}
                        <span className="visually-hidden">, call</span>
                      </a>
                    </span>
                  ) : (
                    <span className="muted">None on record</span>
                  ),
              },
            ]}
          />
          <Pagination
            page={data.page}
            size={data.size}
            total={data.total}
            label="students"
            onPage={(next) => {
              const copy = new URLSearchParams(params);
              if (next === 0) copy.delete("page");
              else copy.set("page", String(next));
              setParams(copy);
            }}
          />
        </section>
      )}
      <RemindDialog open={reminding} onClose={() => setReminding(false)} />
    </>
  );
}

function RemindDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [amount, setAmount] = useState("1000");
  const [tried, setTried] = useState(false);
  const announce = useAnnounce();
  const client = useQueryClient();
  const minor = shillingsToMinor(amount);
  const remind = useMutation({
    mutationFn: () => http<{ students: number }>("/api/ledger/reminders", { method: "POST", body: { minimumBalanceMinor: minor } }),
    onSuccess: (run) => {
      client.invalidateQueries({ queryKey: ["audit"] });
      announce("Reminders queued for the families of " + plural(run.students, "student") + ".");
      onClose();
    },
  });
  return (
    <Dialog open={open} title="Send fee reminders" onClose={onClose}>
      <form
        className="stack"
        noValidate
        onSubmit={(event) => {
          event.preventDefault();
          setTried(true);
          if (minor && minor >= 100) remind.mutate();
        }}
      >
        <p>
          Every family owing at least this amount gets a text message with the balance and how to pay, in English or Kiswahili. Texts go
          out between 08:00 and 19:00, Monday to Saturday. A school can send one round a day.
        </p>
        <TextField
          label="Families owing at least (KES)"
          inputMode="decimal"
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
          error={tried && (!minor || minor < 100) ? "Enter an amount of at least KES 1" : undefined}
        />
        {remind.isError && (
          <div className="notice notice--danger" role="alert">
            <CircleAlert size={20} aria-hidden="true" />
            <div>{remind.error.message}</div>
          </div>
        )}
        <div className="cluster">
          <button type="submit" className="button" disabled={remind.isPending}>
            {remind.isPending ? "Sending…" : "Send reminders"}
          </button>
          <button type="button" className="button button--secondary" onClick={onClose}>
            Cancel
          </button>
        </div>
      </form>
    </Dialog>
  );
}
