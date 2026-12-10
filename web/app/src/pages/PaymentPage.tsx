import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, Check, CircleAlert, FileText, Info, RotateCcw, UserSearch, X } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Link, useParams } from "react-router";
import { channelLabel, date, dateTime, decidedWords, kes, percent, phone, today } from "../api/format";
import { graphql } from "../api/graphql";
import { http } from "../api/http";
import { useSession } from "../api/session";
import type { MatchingThresholds, PaymentDetail, StudentRow, Suggestion } from "../api/types";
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
              payerName payerPhone narrative status refundedMinor refundedOn refundReference
              suggestions { id source confidence evidence createdAt
                            shares { studentId admissionNumber fullName amountMinor balanceMinor } } }
    allocations { id studentId admissionNumber fullName amountMinor method confidence reason decidedBy decidedByName
                  decidedAt reversedAt receiptNumber }
    decisions { action reason decidedBy decidedByName decidedAt }
    possibleDuplicateOf { paymentId externalReference paidAt minutesEarlier }
    payerIsGuardian
  }
  matchingThresholds { autoApplyConfidence autoApplyMargin }
}`;

const DECISION_LABEL: Record<string, string> = {
  REFUND_REQUESTED: "Refund requested",
  REFUND_PAID: "Refund paid",
  ALLOCATION_REVERSED: "Payment taken back",
  SUGGESTION_DISMISSED: "Suggestion dismissed",
};

type Action =
  | { kind: "accept"; suggestion: Suggestion }
  | { kind: "dismiss"; suggestion: Suggestion }
  | { kind: "choose" }
  | { kind: "refund" }
  | { kind: "refunded" }
  | { kind: "reverse"; allocationId: string; name: string; amountMinor: number };

/** "3 minutes", "2 hours", for how long before this payment an earlier one was made. */
function earlier(minutes: number): string {
  if (minutes < 1) return "moments";
  if (minutes < 90) return minutes === 1 ? "1 minute" : minutes + " minutes";
  const hours = Math.round(minutes / 60);
  return hours === 1 ? "1 hour" : hours + " hours";
}

/** What a suggested student owes, and what applying the suggestion would leave. */
function balanceNote(share: { fullName: string; amountMinor: number; balanceMinor?: number | undefined }): string | null {
  if (share.balanceMinor === undefined) return null;
  const first = share.fullName.split(" ")[0];
  const owes =
    share.balanceMinor > 0 ? first + " owes " + kes(share.balanceMinor) : share.balanceMinor < 0 ? first + " has " + kes(-share.balanceMinor) + " in credit" : first + " owes nothing";
  const after = share.balanceMinor - share.amountMinor;
  const leaves = after > 0 ? "this leaves " + kes(after) + " owed" : after < 0 ? "this leaves " + kes(-after) + " in credit" : "this clears the balance";
  return owes + "; " + leaves + ".";
}

export function PaymentPage({ from }: { from: "queue" | "payments" }) {
  const { paymentId = "" } = useParams();
  const [action, setAction] = useState<Action | null>(null);
  const query = useQuery({
    queryKey: ["payment", paymentId],
    queryFn: () => graphql<{ payment: PaymentDetail | null; matchingThresholds: MatchingThresholds }>(PAYMENT, { id: paymentId }),
  });
  const detail = query.data?.payment;
  const thresholds = query.data?.matchingThresholds;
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
      {detail && <PaymentBody detail={detail} thresholds={thresholds} onAction={setAction} />}
      {detail && action && <ActionDialog detail={detail} action={action} onClose={() => setAction(null)} />}
    </>
  );
}

function PaymentBody({
  detail,
  thresholds,
  onAction,
}: {
  detail: PaymentDetail;
  thresholds: MatchingThresholds | undefined;
  onAction: (action: Action) => void;
}) {
  const p = detail.payment;
  const session = useSession();
  // Head teachers see every decision; the bursar makes them (the server enforces this too).
  const canDecide = session.data?.user?.role === "BURSAR";
  const open = p.unallocatedMinor > 0 && p.status !== "REFUND_REQUESTED" && p.status !== "REFUNDED";
  const duplicate = detail.possibleDuplicateOf;
  const typed = p.accountReference || p.narrative;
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

      {duplicate && (
        <div className="notice notice--attention">
          <CircleAlert size={20} aria-hidden="true" />
          <div>
            <p>
              Possibly a duplicate of{" "}
              <Link to={"/payments/" + duplicate.paymentId}>
                <span className="figures nowrap">{duplicate.externalReference}</span>
              </Link>
              , paid {earlier(duplicate.minutesEarlier)} earlier: the same amount from the same payer.
            </p>
          </div>
        </div>
      )}

      {p.status === "REFUNDED" && (
        <div className="notice notice--info">
          <RotateCcw size={20} aria-hidden="true" />
          <div>
            <p>
              Refunded {p.refundedOn ? date(p.refundedOn) : ""}
              {p.refundReference && (
                <>
                  , {p.channel === "MPESA_C2B" ? "M-Pesa reversal" : "bank reference"}{" "}
                  <span className="figures nowrap">{p.refundReference}</span>
                </>
              )}
              . {kes(p.refundedMinor ?? 0)} went back to the payer and the payment is closed.
            </p>
          </div>
        </div>
      )}

      {p.status === "REFUND_REQUESTED" && (
        <section className="panel" aria-labelledby="refund-heading">
          <div className="panel__head">
            <h2 id="refund-heading">Waiting for the refund</h2>
            <p>{kes(p.unallocatedMinor)} is to go back to the payer.</p>
          </div>
          <p>
            Karo does not move money. Reverse the payment in M-Pesa, or pay it back from the bank, then record the reference here so the
            payment is closed.
          </p>
          {canDecide ? (
            <div className="cluster">
              <button type="button" className="button" onClick={() => onAction({ kind: "refunded" })}>
                <Check size={18} aria-hidden="true" />
                Record the refund paid
              </button>
            </div>
          ) : (
            <p className="muted">The bursar records the refund once it is paid.</p>
          )}
        </section>
      )}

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
          {p.suggestions.length === 0 && (
            <p>
              {typed ? (
                <>
                  No student matched “<Words text={typed} />”
                </>
              ) : (
                "Nothing was typed as the account"
              )}
              {detail.payerIsGuardian === false
                ? ", and the payer's phone is not a guardian's."
                : detail.payerIsGuardian === true
                  ? ". The payer's phone belongs to a guardian, but nothing settles which child."
                  : ", and a bank deposit carries no phone number to check."}{" "}
              Choose the student yourself, or request a refund if the payer is not a family at the school.
            </p>
          )}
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
                {s.source === "AI"
                  ? "The AI assistant only suggests; a person always decides."
                  : thresholds
                    ? "The rules apply a payment on their own only at " +
                      percent(thresholds.autoApplyConfidence) +
                      " or more, with no other student within " +
                      Math.round(thresholds.autoApplyMargin * 100) +
                      " points."
                    : ""}
              </p>
              <p>
                <Words
                  text={
                    s.shares.length > 1
                      ? "Split: " + s.shares.map((share) => share.fullName + " " + kes(share.amountMinor)).join(", ") + "."
                      : "All of " + kes(s.shares[0]?.amountMinor ?? 0) + " to " + s.shares[0]?.fullName + " (" + s.shares[0]?.admissionNumber + ")."
                  }
                />{" "}
                {s.shares.map((share) => balanceNote(share)).filter(Boolean).join(" ")}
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
          <p className="muted">
            {p.status === "REFUNDED"
              ? "Not applied to any student: the money went back to the payer."
              : p.status === "REFUND_REQUESTED"
                ? "Not applied to any student: it is to be refunded."
                : "Not applied to any student yet."}
          </p>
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
                    {a.fullName} <span className="figures nowrap">({a.admissionNumber})</span>
                  </Link>
                ),
              },
              { key: "amount", header: "Amount", numeric: true, cell: (a) => <Money minor={a.amountMinor} /> },
              {
                key: "how",
                header: "Decided",
                cell: (a) => (
                  <span className="stack stack--s">
                    <span>{decidedWords(a.method, a.decidedByName)}</span>
                    <span className="muted">{dateTime(a.decidedAt)}</span>
                    {(a.method === "MANUAL" || a.method === "AI_ASSISTED") && a.reason && (
                      <span className="note">
                        <Words text={a.reason} />
                      </span>
                    )}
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
                      <FileText size={16} aria-hidden="true" /> <span className="figures nowrap">{a.receiptNumber ?? "Receipt"}</span>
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
                <strong>{DECISION_LABEL[d.action] ?? d.action}</strong> by {d.decidedByName}, {dateTime(d.decidedAt)}: <Words text={d.reason} />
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
  const [reference, setReference] = useState("");
  const [paidOn, setPaidOn] = useState(today());
  const [note, setNote] = useState("");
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
        case "refunded":
          return http(`/api/ledger/payments/${p.id}/refund`, {
            method: "POST",
            body: { reference: reference.trim().toUpperCase(), paidOn, note: note.trim() || undefined },
          });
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
        refunded: "Refund recorded. The payment is closed.",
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
  const referenceError = touched && !reference.trim() ? "Enter the M-Pesa reversal code or the bank's reference" : undefined;
  const paidOnError =
    touched && (!paidOn || paidOn > today()) ? "Enter the day the money went back; it cannot be in the future" : undefined;
  const ready =
    action.kind === "refunded"
      ? reference.trim() && paidOn && paidOn <= today()
      : reason.trim() && (action.kind !== "choose" || (student && amountMinor && amountMinor <= p.unallocatedMinor));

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
    refunded: "Record the refund paid",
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
        {action.kind === "refunded" && (
          <>
            <p>
              Record that {kes(p.unallocatedMinor)} has gone back to {p.payerName ?? "the payer"}. This closes the payment and takes the money
              out of the school's books.
            </p>
            <TextField
              label={p.channel === "MPESA_C2B" ? "M-Pesa reversal code" : "Bank reference"}
              hint={p.channel === "MPESA_C2B" ? "From the reversal's confirmation message, such as TLR8XK21QZ" : "As it appears on the bank statement"}
              value={reference}
              onChange={(e) => setReference(e.target.value)}
              error={referenceError}
              maxLength={40}
              autoComplete="off"
              spellCheck={false}
              required
            />
            <TextField
              label="Paid back on"
              type="date"
              value={paidOn}
              max={today()}
              onChange={(e) => setPaidOn(e.target.value)}
              error={paidOnError}
              required
            />
            <TextAreaField label="Note (optional)" value={note} onChange={(e) => setNote(e.target.value)} maxLength={280} />
          </>
        )}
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
        {action.kind !== "refunded" && (
          <TextAreaField label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={280} error={reasonError} required />
        )}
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
