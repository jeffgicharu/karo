import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { date, daysBefore, duration, kes, percent, plural, today } from "../api/format";
import { graphql } from "../api/graphql";
import type { AgeingBucket, DayCollection, MatchingStatistics, Term, TermSummary } from "../api/types";
import { Bars, ColumnChart } from "../components/Charts";
import { ExportLinks } from "../components/Exports";
import { SelectField } from "../components/Field";
import { LedgerTable } from "../components/LedgerTable";
import { Money } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Empty, ErrorState, Loading } from "../components/States";

const REPORTS = `query($termId: ID, $from: Date!, $to: Date!) {
  terms { id name startsOn endsOn current }
  termSummary(termId: $termId) {
    term { id name startsOn endsOn current } students billedMinor creditedMinor collectedMinor outstandingMinor rate
    classes { classId className students billedMinor creditedMinor collectedMinor outstandingMinor rate }
  }
  arrearsAgeing { label fromDays toDays students owedMinor }
  dailyCollections(from: $from, to: $to) { date payments receivedMinor appliedMinor waitingMinor }
  matchingStatistics(from: $from, to: $to) { payments automatic byBursar aiAssisted waiting refundRequested aiSuggested automaticRate medianMinutesToDecision }
}`;

interface ReportData {
  terms: Term[];
  termSummary: TermSummary | null;
  arrearsAgeing: AgeingBucket[];
  dailyCollections: DayCollection[];
  matchingStatistics: MatchingStatistics;
}

export function Reports() {
  const [termId, setTermId] = useState<string | undefined>(undefined);
  const to = today();
  const from = daysBefore(to, 29);
  const query = useQuery({
    queryKey: ["reports", termId, from],
    queryFn: () => graphql<ReportData>(REPORTS, { termId, from, to }),
  });
  return (
    <>
      <PageHeader title="Reports" description="Collections for a term, how old the arrears are, daily takings and how matching is doing." />
      {query.isPending && <Loading what="reports" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.data && <ReportBody data={query.data} termId={termId} onTerm={setTermId} from={from} to={to} />}
    </>
  );
}

function ReportBody({
  data,
  termId,
  onTerm,
  from,
  to,
}: {
  data: ReportData;
  termId?: string;
  onTerm: (id: string | undefined) => void;
  from: string;
  to: string;
}) {
  const summary = data.termSummary;
  const days = data.dailyCollections;
  const received = days.reduce((sum, d) => sum + d.receivedMinor, 0);
  const best = days.reduce<DayCollection | undefined>((top, d) => (!top || d.receivedMinor > top.receivedMinor ? d : top), undefined);
  const owed = data.arrearsAgeing.reduce((sum, b) => sum + b.owedMinor, 0);
  const m = data.matchingStatistics;
  return (
    <>
      <section className="panel" aria-labelledby="term-heading">
        <div className="panel__head">
          <h2 id="term-heading">Term collection summary</h2>
          {summary && (
            <ExportLinks report="term-summary" filters={{ termId: summary.term.id }} what={"the " + summary.term.name + " summary"} />
          )}
        </div>
        {data.terms.length > 0 && (
          <SelectField label="Term" value={termId ?? ""} onChange={(e) => onTerm(e.target.value || undefined)}>
            <option value="">Current term</option>
            {data.terms.map((t) => (
              <option key={t.id} value={t.id}>
                {t.name}
              </option>
            ))}
          </SelectField>
        )}
        {!summary ? (
          <Empty title="No term to report on">Add a term and issue its invoices to see collections.</Empty>
        ) : (
          <>
            <p>
              {summary.term.name}, {date(summary.term.startsOn)} to {date(summary.term.endsOn)}:{" "}
              <strong>{percent(summary.rate)} collected</strong>, {kes(summary.collectedMinor)} of{" "}
              {kes(summary.billedMinor - summary.creditedMinor)} due from {plural(summary.students, "student")}.
            </p>
            <Bars
              label={"Share of fees collected by class, " + summary.term.name}
              data={summary.classes.map((c) => ({
                key: c.classId ?? c.className,
                label: c.className,
                fraction: c.rate,
                value: percent(c.rate),
              }))}
            />
            <LedgerTable
              caption={summary.term.name + " by class"}
              rowKey={(c) => c.classId ?? c.className}
              rows={summary.classes}
              columns={[
                { key: "class", header: "Class", rowHeader: true, cell: (c) => c.className },
                { key: "students", header: "Students", numeric: true, cell: (c) => c.students },
                { key: "billed", header: "Billed", numeric: true, cell: (c) => <Money minor={c.billedMinor} /> },
                { key: "credits", header: "Credits", numeric: true, cell: (c) => <Money minor={c.creditedMinor} /> },
                { key: "collected", header: "Collected", numeric: true, cell: (c) => <Money minor={c.collectedMinor} /> },
                { key: "outstanding", header: "Outstanding", numeric: true, cell: (c) => <Money minor={c.outstandingMinor} /> },
                { key: "rate", header: "Rate", numeric: true, cell: (c) => percent(c.rate) },
              ]}
              footer={
                <tr>
                  <th scope="row" data-label="Class">
                    All classes
                  </th>
                  <td className="is-number" data-label="Students">
                    {summary.students}
                  </td>
                  <td className="is-number" data-label="Billed">
                    <Money minor={summary.billedMinor} />
                  </td>
                  <td className="is-number" data-label="Credits">
                    <Money minor={summary.creditedMinor} />
                  </td>
                  <td className="is-number" data-label="Collected">
                    <Money minor={summary.collectedMinor} />
                  </td>
                  <td className="is-number" data-label="Outstanding">
                    <Money minor={summary.outstandingMinor} />
                  </td>
                  <td className="is-number" data-label="Rate">
                    {percent(summary.rate)}
                  </td>
                </tr>
              }
            />
          </>
        )}
      </section>

      <section className="panel" aria-labelledby="ageing-heading">
        <div className="panel__head">
          <h2 id="ageing-heading">Arrears by age</h2>
          <ExportLinks report="arrears" what="the arrears list" />
        </div>
        <p>How long each family's oldest overdue fee has been past its due date. {kes(owed)} is overdue in all.</p>
        <Bars
          label="Overdue fees by how long they have been overdue"
          data={data.arrearsAgeing.map((b) => ({
            key: b.label,
            label: b.label,
            fraction: owed === 0 ? 0 : b.owedMinor / owed,
            value: kes(b.owedMinor) + ", " + plural(b.students, "student"),
          }))}
        />
      </section>

      <section className="panel" aria-labelledby="daily-heading">
        <div className="panel__head">
          <h2 id="daily-heading">Daily collections, last 30 days</h2>
          <ExportLinks report="daily-collections" filters={{ from, to }} what="daily collections for the last 30 days" />
        </div>
        <p>
          {kes(received)} received from {date(from)} to {date(to)}
          {best && best.receivedMinor > 0 ? ". Busiest day: " + date(best.date) + ", " + kes(best.receivedMinor) + "." : "."}
        </p>
        <ColumnChart
          values={days.map((d) => d.receivedMinor)}
          ticks={[0, 7, 14, 21, days.length - 1]
            .filter((i) => i < days.length)
            .map((i) => date(days[i]!.date).replace(/ \d{4}$/, ""))}
          summary={"Money received each day for the last 30 days, " + kes(received) + " in total. The figures are in the table that follows."}
        />
        <details className="data-table">
          <summary>Show each day's figures</summary>
          <LedgerTable
            caption="Money received each day"
            captionHidden
            rowKey={(d) => d.date}
            rows={[...days].reverse()}
            columns={[
              { key: "date", header: "Date", rowHeader: true, cell: (d) => date(d.date) },
              { key: "payments", header: "Payments", numeric: true, cell: (d) => d.payments },
              { key: "received", header: "Received", numeric: true, cell: (d) => <Money minor={d.receivedMinor} /> },
              { key: "waiting", header: "Not yet applied", numeric: true, cell: (d) => <Money minor={d.waitingMinor} /> },
            ]}
          />
        </details>
      </section>

      <section className="panel" aria-labelledby="matching-heading">
        <h2 id="matching-heading">Matching, last 30 days</h2>
        {m.payments === 0 ? (
          <p className="muted">No payments in the last 30 days.</p>
        ) : (
          <>
            <p>
              <strong>{percent(m.automaticRate)}</strong> of {plural(m.payments, "payment")} were applied automatically.
              {m.medianMinutesToDecision !== null && (
                <> Bursars placed the rest in a median of {duration(m.medianMinutesToDecision)}.</>
              )}
            </p>
            <dl className="definition-list">
              <dt>Applied automatically</dt>
              <dd>{plural(m.automatic, "payment")}</dd>
              <dt>Placed by a bursar</dt>
              <dd>{plural(m.byBursar, "payment")}</dd>
              <dt>Placed with the AI suggestion</dt>
              <dd>{plural(m.aiAssisted, "payment")}</dd>
              <dt>AI suggestions made</dt>
              <dd>{plural(m.aiSuggested, "payment")}</dd>
              <dt>Still waiting</dt>
              <dd>{plural(m.waiting, "payment")}</dd>
              <dt>For refund, or refunded</dt>
              <dd>{plural(m.refundRequested, "payment")}</dd>
            </dl>
          </>
        )}
      </section>
    </>
  );
}
