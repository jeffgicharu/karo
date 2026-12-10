import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, Check, CircleAlert, FileText, Info, RotateCcw, UserSearch, X } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Link, useParams } from "react-router";
import { channelLabel, dateTime, kes, methodLabel, percent, phone } from "../api/format";
import { graphql } from "../api/graphql";
import { http } from "../api/http";
import { useSession } from "../api/session";
import type { PaymentDetail, StudentRow, Suggestion } from "../api/types";
import { useAnnounce } from "../components/Announcer";
import { Dialog } from "../components/Dialog";
import { TextAreaField, TextField } from "../components/Field";
import { Words } from "../components/Words";
import { LedgerTable } from "../components/LedgerTable";
import { Money } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { ErrorState, Loading } from "../components/States";
import { PaymentStatus, ReversedTag, SourceTag } from "../components/Tags";

const PAYMENT = `query($id: ID!) {
  payment(id: $id) {
    payment { id channel collectionAccount externalReference accountReference amountMinor unallocatedMinor paidAt
              payerName payerPhone narrative status
              suggestions { id source confidence evidence createdAt shares { studentId admissionNumber fullName amountMinor } } }
    allocations { id studentId admissionNumber fullName amountMinor method confidence reason decidedBy decidedAt reversedAt receiptNumber }
    decisions { action reason decidedBy decidedAt }
  }
}`;

const DECISION_LABEL: Record<string, string> = {
  REFUND_REQUESTED: "Refund requested",
  ALLOCATION_REVERSED: "Payment taken back",
  SUGGESTION_DISMISSED: "Suggestion dismissed",
};

type Action =
  | { kind: "accept"; suggestion: Suggestion }
  | { kind: "dismiss"; suggestion: Suggestion }
  | { kind: "choose" }
  | { kind: "refund" }
  | { kind: "reverse"; allocationId: string; name: string; amountMinor: number };

export function PaymentPage({ from }: { from: "queue" | "payments" }) {
  const { paymentId = "" } = useParams();
  const [action, setAction] = useState<Action | null>(null);
  const query = useQuery({
    queryKey: ["payment", paymentId],
    queryFn: () => graphql<{ payment: PaymentDetail | null }>(PAYMENT, { id: paymentId }),
  });
  const detail = query.data?.payment;
  const back = from === "queue" ? { to: "/queue", label: "Back to the review queue" } : { to: "/payments", label: "Back to payments" };

  return (
    <>
      <Link to={back.to} className="cluster">
        <ArrowLeft size={18} aria-hidden="true" />
        {back.label}
      </Link>
      {query.isPending && <Loading what="the payment" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.data && !detail && (
        <>
          <PageHeader title="Payment not found" />
          <p>It may belong to another school, or the link may be wrong.</p>
        </>
      )}
      {detail && <PaymentBody detail={detail} onAction={setAction} />}
      {detail && action && <ActionDialog detail={detail} action={action} onClose={() => setAction(null)} />}
    </>
  );
}

function PaymentBody({ detail, onAction }: { detail: PaymentDetail; onAction: (action: Action) => void }) {
  const p = detail.payment;
  const session = useSession();
  // Head teachers see every decision; the bursar makes them (the server enforces this too).
  const canDecide = session.data?.user?.role === "BURSAR";
  const open = p.unallocatedMinor > 0 && p.status !== "REFUND_REQUESTED";
  return (
    <>
      <PageHeader
        title={"Payment " + p.externalReference}
        eyebrow={(channelLabel[p.channel] ?? p.channel) + " · " + dateTime(p.paidAt)}
        description={
          <>
            <Money minor={p.amountMinor} /> {p.unallocatedMinor > 0 && p.unallocatedMinor < p.amountMinor && <>({kes(p.unallocatedMinor)} still to apply)</>}
          </>
        }
        actions={<PaymentStatus status={p.status} />}
      />

      <section className="panel" aria-labelledby="facts-heading">
        <h2 id="facts-heading">What arrived</h2>
        <dl className="definition-list">
          <dt>Account typed</dt>
          <dd>{p.accountReference || "Nothing"}</dd>
          {p.narrative && (
            <>
              <dt>Bank narrative</dt>
              <dd>{p.narrative}</dd>
            </>
          )}
          <dt>Payer</dt>
          <dd>{p.payerName || "Not given"}</dd>
          <dt>Payer's phone</dt>
          <dd className="figures">{p.payerPhone ? phone(p.payerPhone) : "Not given"}</dd>
          <dt>Paid into</dt>
          <dd>
            {channelLabel[p.channel] ?? p.channel} <span className="figures">{p.collectionAccount}</span>
          </dd>
          <dt>Amount</dt>
          <dd>
            <Money minor={p.amountMinor} />
          </dd>
        </dl>
      </section>

      {open && !canDecide && (
        <div className="notice notice--info">
          <Info size={20} aria-hidden="true" />
          <div>{kes(p.unallocatedMinor)} is waiting for the bursar to decide who it is for.</div>
        </div>
      )}
      {open && canDecide && (
        <section className="panel" aria-labelledby="decide-heading">
          <div className="panel__head">
            <h2 id="decide-heading">Decide who this is for</h2>
            <p>{kes(p.unallocatedMinor)} to apply.</p>
          </div>
          {p.suggestions.length === 0 && <p>Karo has no suggestion for this payment. Choose the student yourself.</p>}
          {p.suggestions.map((s, index) => (
            <article key={s.id} className={"suggestion" + (s.source === "AI" ? " suggestion--ai" : "")} aria-labelledby={"suggestion-" + s.id}>
              <div className="cluster">
                <h3 id={"suggestion-" + s.id}>
                  {index === 0 ? "Best suggestion: " : "Suggestion: "}
                  {s.shares.map((share) => share.fullName).join(" and ")}
                </h3>
                <SourceTag source={s.source} />
              </div>
              <p>
                <strong>{percent(s.confidence)} sure.</strong>{" "}
                {s.shares.length > 1
                  ? "Split: " + s.shares.map((share) => share.fullName + " " + kes(share.amountMinor)).join(", ") + "."
                  : "All of " + kes(s.shares[0]?.amountMinor ?? 0) + " to " + s.shares[0]?.fullName + " (" + s.shares[0]?.admissionNumber + ")."}
              </p>
              <div>
                <p className="muted">Why:</p>
                <ul>
                  {s.evidence.map((reason) => (
                    <li key={reason}>
                      <Words text={reason} />
                    </li>
                  ))}
                </ul>
              </div>
              <div className="cluster">
                <button type="button" className="button" onClick={() => onAction({ kind: "accept", suggestion: s })}>
                  <Check size={18} aria-hidden="true" />
                  Apply this
                </button>
                <button type="button" className="button button--secondary" onClick={() => onAction({ kind: "dismiss", suggestion: s })}>
                  <X size={18} aria-hidden="true" />
                  Not right
                </button>
              </div>
            </article>
          ))}
          <div className="cluster">
            <button type="button" className="button button--secondary" onClick={() => onAction({ kind: "choose" })}>
              <UserSearch size={18} aria-hidden="true" />
              Choose a student
            </button>
            <button type="button" className="button button--danger" onClick={() => onAction({ kind: "refund" })}>
              <RotateCcw size={18} aria-hidden="true" />
              Request a refund
            </button>
          </div>
        </section>
      )}

      <section className="panel" aria-labelledby="applied-heading">
        <h2 id="applied-heading">Applied to</h2>
        {detail.allocations.length === 0 ? (
          <p className="muted">Not applied to any student yet.</p>
        ) : (
          <LedgerTable
            caption="Students this payment was applied to"
            captionHidden
            rowKey={(a) => a.id}
            rows={detail.allocations}
            columns={[
              {
                key: "student",
                header: "Student",
                rowHeader: true,
                cell: (a) => (
                  <Link to={"/students/" + a.studentId}>
                    {a.fullName} ({a.admissionNumber})
                  </Link>
                ),
              },
              { key: "amount", header: "Amount", numeric: true, cell: (a) => <Money minor={a.amountMinor} /> },
              {
                key: "how",
                header: "Decided",
                cell: (a) => (
                  <span className="stack stack--s">
                    <span>{methodLabel[a.method] ?? a.method}</span>
                    <span className="muted">{dateTime(a.decidedAt)}</span>
                  </span>
                ),
              },
              {
                key: "receipt",
                header: "Receipt",
                cell: (a) =>
                  a.reversedAt ? (
                    <ReversedTag />
                  ) : (
                    <a href={"/api/ledger/receipts/" + a.id} target="_blank" rel="noopener">
                      <FileText size={16} aria-hidden="true" /> {a.receiptNumber ?? "Receipt"}
                      <span className="visually-hidden"> (PDF, opens in a new tab)</span>
                    </a>
                  ),
              },
              {
                key: "actions",
                header: "Action",
                cell: (a) =>
                  !canDecide ? (
                    a.reversedAt ? <span className="muted">Taken back {dateTime(a.reversedAt)}</span> : ""
                  ) : a.reversedAt ? (
                    <span className="muted">Taken back {dateTime(a.reversedAt)}</span>
                  ) : (
                    <button
                      type="button"
                      className="button button--danger button--small"
                      onClick={() => onAction({ kind: "reverse", allocationId: a.id, name: a.fullName, amountMinor: a.amountMinor })}
                    >
                      Take back<span className="visually-hidden"> {kes(a.amountMinor)} from {a.fullName}</span>
                    </button>
                  ),
              },
            ]}
          />
        )}
      </section>

      {detail.decisions.length > 0 && (
        <section className="panel" aria-labelledby="history-heading">
          <h2 id="history-heading">Other decisions</h2>
          <ul className="stack">
            {detail.decisions.map((d) => (
              <li key={d.decidedAt + d.action}>
                <strong>{DECISION_LABEL[d.action] ?? d.action}</strong>, {dateTime(d.decidedAt)}: <Words text={d.reason} />
              </li>
            ))}
          </ul>
        </section>
      )}
    </>
  );
}

const STUDENT_SEARCH = `query($search: String) { students(search: $search, size: 8) { items { id admissionNumber fullName className balanceMinor } } }`;

/** Shillings typed by a person, as cents; null if it is not a positive amount with at most two decimals. */
function toMinor(text: string): number | null {
  const cleaned = text.replace(/[,\s]/g, "");
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return null;
  const minor = Math.round(Number(cleaned) * 100);
  return minor > 0 ? minor : null;
}

function ActionDialog({ detail, action, onClose }: { detail: PaymentDetail; action: Action; onClose: () => void }) {
  const p = detail.payment;
  const client = useQueryClient();
  const announce = useAnnounce();
  const [reason, setReason] = useState(action.kind === "accept" ? "Accepted the suggestion" : "");
  const [search, setSearch] = useState("");
  const [student, setStudent] = useState<StudentRow | null>(null);
  const [amount, setAmount] = useState(String(p.unallocatedMinor / 100));
  const [touched, setTouched] = useState(false);

  const students = useQuery({
    queryKey: ["student-search", search],
    queryFn: () => graphql<{ students: { items: StudentRow[] } }>(STUDENT_SEARCH, { search }),
    enabled: action.kind === "choose" && search.trim().length >= 2,
  });

  const mutation = useMutation({
    mutationFn: async () => {
      const body = { reason: reason.trim() };
      switch (action.kind) {
        case "accept":
          return http(`/api/ledger/payments/${p.id}/allocations`, {
            method: "POST",
            body: {
              ...body,
              suggestionId: action.suggestion.id,
              shares: action.suggestion.shares.map((s) => ({ studentId: s.studentId, amountMinor: s.amountMinor })),
            },
          });
        case "choose":
          return http(`/api/ledger/payments/${p.id}/allocations`, {
            method: "POST",
            body: { ...body, shares: [{ studentId: student?.id, amountMinor: toMinor(amount) }] },
          });
        case "dismiss":
          return http(`/api/ledger/payments/${p.id}/suggestions/${action.suggestion.id}/dismissal`, { method: "POST", body });
        case "refund":
          return http(`/api/ledger/payments/${p.id}/refund-request`, { method: "POST", body });
        case "reverse":
          return http(`/api/ledger/allocations/${action.allocationId}/reversal`, { method: "POST", body });
      }
    },
    onSuccess: () => {
      for (const key of [["payment", p.id], ["queue"], ["overview"], ["staff-header"], ["payments"], ["students"], ["arrears"]]) {
        client.invalidateQueries({ queryKey: key });
      }
      const done: Record<Action["kind"], string> = {
        accept: "Payment applied.",
        choose: "Payment applied to " + (student?.fullName ?? "the student") + ".",
        dismiss: "Suggestion dismissed.",
        refund: "Refund requested. The payment has left the review queue.",
        reverse: "Payment taken back. It is in the review queue again.",
      };
      announce(done[action.kind]);
      onClose();
    },
  });

  const amountMinor = toMinor(amount);
  const amountError =
    action.kind === "choose" && touched
      ? amountMinor === null
        ? "Enter an amount in shillings, such as 15000 or 15000.50"
        : amountMinor > p.unallocatedMinor
          ? "Only " + kes(p.unallocatedMinor) + " is left to apply"
          : undefined
      : undefined;
  const reasonError = touched && !reason.trim() ? "Say why, for the audit log" : undefined;
  const ready = reason.trim() && (action.kind !== "choose" || (student && amountMinor && amountMinor <= p.unallocatedMinor));

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setTouched(true);
    if (ready) mutation.mutate();
  };

  const title: Record<Action["kind"], string> = {
    accept: "Apply as suggested",
    dismiss: "Dismiss this suggestion",
    choose: "Choose a student",
    refund: "Request a refund",
    reverse: "Take this payment back",
  };

  return (
    <Dialog open title={title[action.kind]} onClose={onClose}>
      <form className="stack" onSubmit={submit} noValidate>
        {action.kind === "accept" && (
          <p>
            {action.suggestion.shares.map((s) => kes(s.amountMinor) + " to " + s.fullName + " (" + s.admissionNumber + ")").join("; ")}.
            Each student's family gets a receipt by text message.
          </p>
        )}
        {action.kind === "dismiss" && <p>The suggestion of {action.suggestion.shares.map((s) => s.fullName).join(" and ")} will no longer be offered.</p>}
        {action.kind === "refund" && <p>{kes(p.unallocatedMinor)} will be marked for the school to refund outside Karo.</p>}
        {action.kind === "reverse" && (
          <p>
            {kes(action.amountMinor)} comes off {action.name}'s account and the payment returns to the review queue. The family gets a
            correction by text message.
          </p>
        )}
        {action.kind === "choose" && (
          <>
            <TextField
              label="Find a student"
              hint="Type at least two letters of a name or admission number"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setStudent(null);
              }}
              autoComplete="off"
            />
            {students.isFetching && <p role="status">Searching…</p>}
            {students.data && (
              <fieldset className="field">
                <legend>Students found</legend>
                {students.data.students.items.length === 0 && <p className="muted">No student matches.</p>}
                <div className="stack stack--s">
                  {students.data.students.items.map((s) => (
                    <label key={s.id} className="cluster">
                      <input type="radio" name="student" checked={student?.id === s.id} onChange={() => setStudent(s)} />
                      {s.fullName} ({s.admissionNumber}){s.className ? ", " + s.className : ""}
                    </label>
                  ))}
                </div>
              </fieldset>
            )}
            {touched && !student && (
              <p className="field__error">
                <CircleAlert size={16} aria-hidden="true" />
                Choose a student
              </p>
            )}
            <TextField
              label="Amount in shillings"
              inputMode="decimal"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              error={amountError}
              hint={"Up to " + kes(p.unallocatedMinor)}
            />
          </>
        )}
        <TextAreaField label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={280} error={reasonError} required />
        {mutation.isError && (
          <div className="notice notice--danger" role="alert">
            <CircleAlert size={20} aria-hidden="true" />
            <div>{mutation.error.message}</div>
          </div>
        )}
        <div className="cluster">
          <button type="submit" className={action.kind === "reverse" || action.kind === "refund" ? "button button--danger" : "button"} disabled={mutation.isPending}>
            {mutation.isPending ? "Saving…" : title[action.kind]}
          </button>
          <button type="button" className="button button--secondary" onClick={onClose}>
            Cancel
          </button>
        </div>
      </form>
    </Dialog>
  );
}
