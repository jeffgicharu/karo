import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { channelPhrase, date, dateTime, kes, longDate, percent, plural, today } from "../api/format";
import { graphql } from "../api/graphql";
import type { DayCollection, Payment, TermSummary } from "../api/types";
import { Bars } from "../components/Charts";
import { Words } from "../components/Words";
import { LedgerTable } from "../components/LedgerTable";
import { Money } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Empty, ErrorState, Loading } from "../components/States";
import { PaymentStatus } from "../components/Tags";

const OVERVIEW = `{
  overview {
    today { date payments receivedMinor appliedMinor waitingMinor byChannel { channel payments receivedMinor } }
    term { term { name startsOn endsOn current } students billedMinor creditedMinor collectedMinor outstandingMinor rate
           classes { classId className students billedMinor collectedMinor outstandingMinor rate } }
    queue { payments waitingMinor }
    arrears { students owedMinor upcomingMinor upcomingDueOn }
    recentPayments { id channel externalReference accountReference amountMinor paidAt payerName status }
  }
}`;

interface OverviewData {
  overview: {
    today: DayCollection;
    term: TermSummary | null;
    queue: { payments: number; waitingMinor: number };
    arrears: { students: number; owedMinor: number; upcomingMinor: number; upcomingDueOn: string | null };
    recentPayments: Payment[];
  };
}

export function Overview() {
  const query = useQuery({
    queryKey: ["overview"],
    queryFn: () => graphql<OverviewData>(OVERVIEW),
    refetchInterval: 30_000,
  });
  return (
    <>
      <PageHeader title="Overview" eyebrow={longDate(today())} description="Money in today, this term's collections and what needs you." />
      {query.isPending && <Loading what="the overview" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.data && <OverviewBody data={query.data.overview} />}
    </>
  );
}

/** "No payments yet", "1 payment, by M-Pesa", or "5 payments: 4 by M-Pesa, 1 at the bank". */
function paymentsToday(day: DayCollection): string {
  if (day.payments === 0) return "No payments yet today";
  const phrase = (channel: string) => channelPhrase[channel] ?? "by " + channel.toLowerCase();
  if (day.byChannel.length === 1) return plural(day.payments, "payment") + ", " + phrase(day.byChannel[0]!.channel);
  return plural(day.payments, "payment") + ": " + day.byChannel.map((c) => c.payments + " " + phrase(c.channel)).join(", ");
}

function OverviewBody({ data }: { data: OverviewData["overview"] }) {
  const { today: day, term, queue, arrears } = data;
  return (
    <>
      <section aria-labelledby="totals-heading" className="stack">
        <h2 id="totals-heading" className="visually-hidden">
          Totals
        </h2>
        <div className="grid grid--totals">
          <div className="total">
            <span className="total__label">Received today</span>
            <span className="total__figure">{kes(day.receivedMinor)}</span>
            <span className="total__note">{paymentsToday(day)}</span>
          </div>
          <div className="total">
            <span className="total__label">{term ? "Collected for " + term.term.name : "Collected this term"}</span>
            <span className="total__figure">{term ? percent(term.rate) : "No term yet"}</span>
            <span className="total__note">
              {term ? kes(term.collectedMinor) + " of " + kes(term.billedMinor - term.creditedMinor) : "Add a term to see collections"}
            </span>
          </div>
          <Link to="/queue" className="total total--link">
            <span className="total__label">Waiting for review</span>
            <span className="total__figure">{plural(queue.payments, "payment")}</span>
            <span className="total__note">{kes(queue.waitingMinor)} not yet applied to a student</span>
          </Link>
          <Link to="/arrears" className="total total--link">
            <span className="total__label">Overdue</span>
            <span className="total__figure">{kes(arrears.owedMinor)}</span>
            <span className="total__note">
              {arrears.students === 0 ? "Nobody is past a due date" : plural(arrears.students, "student") + " past the due date"}
            </span>
            {arrears.upcomingMinor > 0 && arrears.upcomingDueOn && (
              <span className="total__note total__note--split">
                Due {date(arrears.upcomingDueOn)}: <span className="money">{kes(arrears.upcomingMinor)}</span>
              </span>
            )}
          </Link>
        </div>
      </section>

      {term && (
        <section className="panel" aria-labelledby="classes-heading">
          <div className="panel__head">
            <h2 id="classes-heading">{term.term.name} by class</h2>
            <p>Share of each class's fees collected so far.</p>
          </div>
          <Bars
            label={"Share of fees collected by class, " + term.term.name}
            data={term.classes.map((c) => ({
              key: c.classId ?? c.className,
              label: c.className,
              fraction: c.rate,
              value: percent(c.rate),
            }))}
          />
          <details className="data-table">
            <summary>Show the figures as a table</summary>
            <LedgerTable
              caption={term.term.name + " collections by class"}
              captionHidden
              rowKey={(c) => c.classId ?? c.className}
              rows={term.classes}
              columns={[
                { key: "class", header: "Class", rowHeader: true, cell: (c) => c.className },
                { key: "students", header: "Students", numeric: true, cell: (c) => c.students },
                { key: "billed", header: "Billed", numeric: true, cell: (c) => <Money minor={c.billedMinor} /> },
                { key: "collected", header: "Collected", numeric: true, cell: (c) => <Money minor={c.collectedMinor} /> },
                { key: "outstanding", header: "Outstanding", numeric: true, cell: (c) => <Money minor={c.outstandingMinor} /> },
                { key: "rate", header: "Collected", numeric: true, cell: (c) => percent(c.rate) },
              ]}
            />
          </details>
        </section>
      )}

      <section className="panel" aria-labelledby="recent-heading">
        <div className="panel__head">
          <h2 id="recent-heading">Latest payments</h2>
          <Link to="/payments">All payments</Link>
        </div>
        {data.recentPayments.length === 0 ? (
          <Empty title="No payments yet">Payments appear here the moment M-Pesa or the bank reports them.</Empty>
        ) : (
          <LedgerTable
            caption="The latest payments received"
            captionHidden
            rowKey={(p) => p.id}
            rows={data.recentPayments}
            columns={[
              { key: "when", header: "Paid", cell: (p) => dateTime(p.paidAt) },
              {
                key: "reference",
                header: "Reference",
                rowHeader: true,
                cell: (p) => (
                  <Link to={"/payments/" + p.id}>
                    <span className="figures">{p.externalReference}</span>
                    <span className="visually-hidden">, {kes(p.amountMinor)}</span>
                  </Link>
                ),
              },
              { key: "typed", header: "Account typed", cell: (p) => (p.accountReference ? <Words text={p.accountReference} /> : <span className="muted">None</span>) },
              { key: "payer", header: "Payer", cell: (p) => p.payerName || <span className="muted">Not given</span> },
              { key: "amount", header: "Amount", numeric: true, cell: (p) => <Money minor={p.amountMinor} /> },
              { key: "status", header: "Status", cell: (p) => <PaymentStatus status={p.status} /> },
            ]}
          />
        )}
      </section>
    </>
  );
}
