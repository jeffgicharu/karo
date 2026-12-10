import { useQuery } from "@tanstack/react-query";
import { ArrowLeft, FileText } from "lucide-react";
import { Link, useParams } from "react-router";
import { overdueWords } from "../api/format";
import { graphql } from "../api/graphql";
import type { Child as ChildData, Receipt, StatementLine } from "../api/types";
import { Balance } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { ReceiptTable, StatementTable } from "../components/Statement";
import { ErrorState, Loading } from "../components/States";
import { HowToPay } from "./Family";

const CHILD = `query($id: ID!) {
  myChild(id: $id) {
    child { studentId schoolName admissionNumber fullName className balanceMinor overdueMinor nextDueOn paybill }
    statement { effectiveAt recordedAt type details chargedMinor paidMinor balanceAfterMinor items { description amountMinor } }
    receipts { allocationId receiptNumber amountMinor paidAt channel externalReference appliedAt reversed }
  }
}`;

export function Child() {
  const { studentId = "" } = useParams();
  const query = useQuery({
    queryKey: ["my-child", studentId],
    queryFn: () => graphql<{ myChild: { child: ChildData; statement: StatementLine[]; receipts: Receipt[] } | null }>(CHILD, { id: studentId }),
  });
  const detail = query.data?.myChild;
  return (
    <>
      <Link to="/family" className="cluster">
        <ArrowLeft size={18} aria-hidden="true" />
        Back to your children
      </Link>
      {query.isPending && <Loading what="the statement" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.data && !detail && <PageHeader title="Not found" description="This child is not linked to your phone number." />}
      {detail && (
        <>
          <PageHeader
            title={detail.child.fullName}
            eyebrow={detail.child.schoolName + (detail.child.className ? " · " + detail.child.className : "")}
            description={overdueWords(detail.child.balanceMinor, detail.child.overdueMinor, detail.child.nextDueOn)}
            actions={
              <a
                className="button button--secondary"
                href={"/api/ledger/parent/children/" + detail.child.studentId + "/statement.pdf"}
                target="_blank"
                rel="noopener"
              >
                <FileText size={18} aria-hidden="true" />
                Download statement (PDF)<span className="visually-hidden">, opens in a new tab</span>
              </a>
            }
          />
          <div className="grid grid--two">
            <section className="child-card" aria-labelledby="balance-heading">
              <h2 id="balance-heading">Balance</h2>
              <p className="child-card__balance">
                <Balance minor={detail.child.balanceMinor} />
              </p>
            </section>
            <section className="child-card" aria-label="How to pay">
              <HowToPay child={detail.child} />
            </section>
          </div>
          <section className="panel" aria-labelledby="receipts-heading">
            <h2 id="receipts-heading">Receipts</h2>
            <ReceiptTable receipts={detail.receipts} pdfBase="/api/ledger/parent/receipts/" caption={"Receipts for " + detail.child.fullName} />
          </section>
          <section className="panel" aria-labelledby="statement-heading">
            <h2 id="statement-heading">Statement</h2>
            <StatementTable lines={detail.statement} caption={"Account statement for " + detail.child.fullName} />
          </section>
        </>
      )}
    </>
  );
}
