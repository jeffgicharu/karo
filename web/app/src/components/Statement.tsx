import { FileText } from "lucide-react";
import { channelLabel, date, dateTime } from "../api/format";
import type { Receipt, StatementLine } from "../api/types";
import { LedgerTable } from "./LedgerTable";
import { Balance, Money } from "./Money";
import { Empty } from "./States";
import { ReversedTag } from "./Tags";

const LINE_TYPE: Record<string, string> = {
  INVOICE: "Fees",
  CHARGE: "Charge",
  ALLOCATION: "Payment",
  CREDIT: "Bursary or discount",
  REVERSAL: "Correction",
};

/** A student's account, line by line, the way a statement on paper reads. */
export function StatementTable({ lines, caption }: { lines: StatementLine[]; caption: string }) {
  if (lines.length === 0) return <Empty title="Nothing on this account yet">Fees and payments will appear here.</Empty>;
  return (
    <LedgerTable
      caption={caption}
      rowKey={(line) => line.recordedAt + line.description + line.balanceAfterMinor}
      rows={lines}
      columns={[
        { key: "date", header: "Date", cell: (l) => date(l.effectiveAt) },
        { key: "what", header: "What", rowHeader: true, cell: (l) => (LINE_TYPE[l.type] ?? l.type) + ": " + l.description },
        { key: "charged", header: "Charged", numeric: true, cell: (l) => (l.chargedMinor ? <Money minor={l.chargedMinor} /> : "") },
        { key: "paid", header: "Paid", numeric: true, cell: (l) => (l.paidMinor ? <Money minor={l.paidMinor} /> : "") },
        { key: "balance", header: "Balance", numeric: true, cell: (l) => <Balance minor={l.balanceAfterMinor} /> },
      ]}
    />
  );
}

/** Receipts, each a link to its PDF. */
export function ReceiptTable({ receipts, pdfBase, caption }: { receipts: Receipt[]; pdfBase: string; caption: string }) {
  if (receipts.length === 0) return <Empty title="No receipts yet">A receipt is issued each time money is applied to this account.</Empty>;
  return (
    <LedgerTable
      caption={caption}
      rowKey={(r) => r.allocationId}
      rows={receipts}
      columns={[
        {
          key: "receipt",
          header: "Receipt",
          rowHeader: true,
          cell: (r) =>
            r.reversed ? (
              <span className="cluster">
                <span className="figures">{r.receiptNumber ?? "Unnumbered"}</span>
                <ReversedTag />
              </span>
            ) : (
              <a href={pdfBase + r.allocationId} target="_blank" rel="noopener">
                <FileText size={16} aria-hidden="true" /> <span className="figures">{r.receiptNumber ?? "Receipt"}</span>
                <span className="visually-hidden"> (PDF, opens in a new tab)</span>
              </a>
            ),
        },
        { key: "paid", header: "Paid", cell: (r) => dateTime(r.paidAt) },
        { key: "how", header: "How", cell: (r) => (channelLabel[r.channel] ?? r.channel) + ", " + r.externalReference },
        { key: "amount", header: "Amount", numeric: true, cell: (r) => <Money minor={r.amountMinor} /> },
      ]}
    />
  );
}
