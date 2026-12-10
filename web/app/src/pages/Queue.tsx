import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";
import { dateTime, kes, percent } from "../api/format";
import { graphql } from "../api/graphql";
import type { Page, Payment } from "../api/types";
import { LedgerTable } from "../components/LedgerTable";
import { Money } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { Empty, ErrorState, Loading } from "../components/States";
import { SourceTag } from "../components/Tags";

const QUEUE = `query($page: Int!) {
  reviewQueue(page: $page, size: 20) {
    page size total waitingMinor
    items { id channel externalReference accountReference narrative amountMinor unallocatedMinor paidAt payerName status
            suggestions { id source confidence shares { studentId admissionNumber fullName amountMinor } } }
  }
}`;

export function Queue() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get("page") ?? 0) || 0);
  const query = useQuery({
    queryKey: ["queue", page],
    queryFn: () => graphql<{ reviewQueue: Page<Payment> & { waitingMinor: number } }>(QUEUE, { page }),
  });
  const data = query.data?.reviewQueue;
  return (
    <>
      <PageHeader
        title="Review queue"
        description="Payments the matching rules could not place with certainty. Each needs a person to decide."
      />
      {query.isPending && <Loading what="the review queue" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {data && data.total === 0 && (
        <Empty title="Nothing to review">Every payment received has been applied or settled.</Empty>
      )}
      {data && data.total > 0 && (
        <section className="stack" aria-label="Payments waiting">
          <p>
            <strong>{kes(data.waitingMinor)}</strong> is waiting to be applied.
          </p>
          <LedgerTable
            caption="Payments waiting for a decision, newest first"
            captionHidden
            rowKey={(p) => p.id}
            rows={data.items}
            columns={[
              { key: "when", header: "Paid", cell: (p) => dateTime(p.paidAt) },
              {
                key: "reference",
                header: "Payment",
                rowHeader: true,
                cell: (p) => (
                  <Link to={"/queue/" + p.id}>
                    Review <span className="figures">{p.externalReference}</span>
                  </Link>
                ),
              },
              {
                key: "typed",
                header: "What the payer typed",
                cell: (p) => p.accountReference || p.narrative || <span className="muted">Nothing</span>,
              },
              { key: "payer", header: "Payer", cell: (p) => p.payerName || <span className="muted">Not given</span> },
              { key: "amount", header: "Waiting", numeric: true, cell: (p) => <Money minor={p.unallocatedMinor} /> },
              {
                key: "suggestion",
                header: "Best suggestion",
                cell: (p) => {
                  const best = p.suggestions[0];
                  if (!best) return <span className="muted">None</span>;
                  return (
                    <span className="stack stack--s">
                      <span>
                        {best.shares.map((s) => s.fullName).join(" and ")}, {percent(best.confidence)} sure
                      </span>
                      <SourceTag source={best.source} />
                    </span>
                  );
                },
              },
            ]}
          />
          <Pagination
            page={data.page}
            size={data.size}
            total={data.total}
            label="payments"
            onPage={(next) => setParams(next === 0 ? {} : { page: String(next) })}
          />
        </section>
      )}
    </>
  );
}
