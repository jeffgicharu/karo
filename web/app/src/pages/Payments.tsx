import { useQuery } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link, useSearchParams } from "react-router";
import { channelLabel, dateTime, kes, plural } from "../api/format";
import { graphql } from "../api/graphql";
import type { Page, Payment } from "../api/types";
import { ExportLinks } from "../components/Exports";
import { SelectField, TextField } from "../components/Field";
import { TypedAccount } from "../components/Words";
import { LedgerTable } from "../components/LedgerTable";
import { Money } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { Empty, ErrorState, Loading } from "../components/States";
import { PaymentStatus } from "../components/Tags";

const PAYMENTS = `query($filter: PaymentFilter, $page: Int!) {
  payments(filter: $filter, page: $page, size: 25) {
    page size total receivedMinor
    items { id channel externalReference accountReference narrative amountMinor unallocatedMinor paidAt payerName status }
  }
}`;

const FILTERS = ["search", "status", "channel", "from", "to"] as const;

export function Payments() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get("page") ?? 0) || 0);
  const filter = Object.fromEntries(FILTERS.map((key) => [key, params.get(key) || undefined]));
  const [draft, setDraft] = useState(filter);
  const query = useQuery({
    queryKey: ["payments", filter, page],
    queryFn: () => graphql<{ payments: Page<Payment> & { receivedMinor: number } }>(PAYMENTS, { filter, page }),
  });
  const apply = (event: FormEvent) => {
    event.preventDefault();
    const next = new URLSearchParams();
    for (const key of FILTERS) {
      const value = draft[key]?.trim();
      if (value) next.set(key, value);
    }
    setParams(next);
  };
  const data = query.data?.payments;
  return (
    <>
      <PageHeader
        title="Payments"
        description="Everything received, from M-Pesa and the bank, newest first."
        actions={<ExportLinks report="payments" filters={filter} what="the payments shown" />}
      />
      <div className="filters-box">
      <form className="filters" onSubmit={apply} aria-label="Filter payments">
        <TextField
          className="field--wide"
          label="Search"
          hint="Reference, what was typed, or payer"
          type="search"
          value={draft.search ?? ""}
          onChange={(e) => setDraft({ ...draft, search: e.target.value })}
        />
        <SelectField label="Status" value={draft.status ?? ""} onChange={(e) => setDraft({ ...draft, status: e.target.value })}>
          <option value="">Any</option>
          <option value="MATCHED">Applied</option>
          <option value="PARTIALLY_ALLOCATED">Partly applied</option>
          <option value="UNMATCHED">Needs review</option>
          <option value="REFUND_REQUESTED">Refund requested</option>
          <option value="REFUNDED">Refunded</option>
        </SelectField>
        <SelectField label="Channel" value={draft.channel ?? ""} onChange={(e) => setDraft({ ...draft, channel: e.target.value })}>
          <option value="">Any</option>
          <option value="MPESA_C2B">M-Pesa</option>
          <option value="BANK_FILE">Bank statement</option>
          <option value="BANK_FEED">Bank feed</option>
        </SelectField>
        <fieldset className="field field--wide date-range">
          <legend>Dates</legend>
          <div className="date-range__fields">
            <TextField label="From" type="date" value={draft.from ?? ""} onChange={(e) => setDraft({ ...draft, from: e.target.value })} />
            <TextField label="To" type="date" value={draft.to ?? ""} onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
          </div>
        </fieldset>
        <button type="submit" className="button filters__submit">
          Show payments
        </button>
      </form>
      </div>
      {query.isPending && <Loading what="payments" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {data && data.total === 0 &&
        (FILTERS.some((key) => filter[key]) ? (
          <Empty title="No payments match">Try a wider date range or fewer filters.</Empty>
        ) : (
          <Empty title="No payments yet">Payments appear here the moment M-Pesa or the bank reports them.</Empty>
        ))}
      {data && data.total > 0 && (
        <section className="stack" aria-label="Payments found">
          <p role="status">
            {plural(data.total, "payment")} found, <strong>{kes(data.receivedMinor)}</strong> in total.
          </p>
          <LedgerTable
            caption="Payments matching the filters, newest first"
            captionHidden
            rowKey={(p) => p.id}
            rows={data.items}
            compact={(p) => ({
              to: "/payments/" + p.id,
              title: p.payerName || "Payer not given",
              figure: (
                <>
                  <Money minor={p.amountMinor} />
                  <PaymentStatus status={p.status} />
                </>
              ),
              detail: [
                p.externalReference,
                dateTime(p.paidAt),
                p.accountReference ? "typed “" + p.accountReference + "”" : p.narrative ? "bank narrative “" + p.narrative + "”" : "nothing typed",
              ].join(" · "),
            })}
            columns={[
              { key: "when", header: "Paid", cell: (p) => dateTime(p.paidAt) },
              {
                key: "reference",
                header: "Reference",
                rowHeader: true,
                cell: (p) => (
                  <Link to={"/payments/" + p.id}>
                    <span className="figures">{p.externalReference}</span>
                  </Link>
                ),
              },
              { key: "channel", header: "Channel", cell: (p) => channelLabel[p.channel] ?? p.channel },
              { key: "typed", header: "Account typed", cell: (p) => <TypedAccount payment={p} /> },
              { key: "payer", header: "Payer", cell: (p) => p.payerName || <span className="muted">Not given</span> },
              { key: "amount", header: "Amount", numeric: true, cell: (p) => <Money minor={p.amountMinor} /> },
              { key: "status", header: "Status", cell: (p) => <PaymentStatus status={p.status} /> },
            ]}
          />
          <Pagination
            page={data.page}
            size={data.size}
            total={data.total}
            label="payments"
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
