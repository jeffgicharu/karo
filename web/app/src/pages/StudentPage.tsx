import { useQuery } from "@tanstack/react-query";
import { ArrowLeft, FileText } from "lucide-react";
import { Link, useParams } from "react-router";
import { kes, overdueWords, phone, telHref } from "../api/format";
import { graphql } from "../api/graphql";
import type { Guardian, Receipt, StatementLine, StudentRow } from "../api/types";
import { Balance } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { ReceiptTable, StatementTable } from "../components/Statement";
import { ErrorState, Loading } from "../components/States";

const STUDENT = `query($id: ID!) {
  student(id: $id) {
    student { id admissionNumber fullName className active balanceMinor overdueMinor }
    guardians { id fullName phone relationship smsLanguage primary }
    statement { effectiveAt recordedAt type details chargedMinor paidMinor balanceAfterMinor items { description amountMinor } }
    receipts { allocationId receiptNumber amountMinor paidAt channel externalReference appliedAt reversed }
  }
}`;

interface StudentData {
  student: { student: StudentRow; guardians: Guardian[]; statement: StatementLine[]; receipts: Receipt[] } | null;
}

export function StudentPage() {
  const { studentId = "" } = useParams();
  const query = useQuery({ queryKey: ["student", studentId], queryFn: () => graphql<StudentData>(STUDENT, { id: studentId }) });
  const detail = query.data?.student;
  return (
    <>
      <Link to="/students" className="cluster">
        <ArrowLeft size={18} aria-hidden="true" />
        Back to students
      </Link>
      {query.isPending && <Loading what="the student" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.data && !detail && <PageHeader title="Student not found" />}
      {detail && (
        <>
          <PageHeader
            title={detail.student.fullName}
            eyebrow={detail.student.admissionNumber + (detail.student.className ? " · " + detail.student.className : "")}
            description={
              overdueWords(detail.student.balanceMinor, detail.student.overdueMinor) + (detail.student.active ? "" : " Has left the school.")
            }
            actions={
              <a className="button button--secondary" href={"/api/ledger/students/" + detail.student.id + "/statement.pdf"} target="_blank" rel="noopener">
                <FileText size={18} aria-hidden="true" />
                Download statement (PDF)<span className="visually-hidden">, opens in a new tab</span>
              </a>
            }
          />
          <div className="grid grid--two">
            <section className="total" aria-labelledby="balance-heading">
              <h2 id="balance-heading" className="total__label">
                Balance
              </h2>
              <span className="total__figure">
                <Balance minor={detail.student.balanceMinor} />
              </span>
              {detail.student.balanceMinor > 0 && (
                <span className="total__note">
                  {detail.student.overdueMinor > 0 ? kes(detail.student.overdueMinor) + " of it overdue" : "Nothing overdue"}
                </span>
              )}
            </section>
            <section className="panel" aria-labelledby="guardians-heading">
              <h2 id="guardians-heading">Guardians</h2>
              {detail.guardians.length === 0 ? (
                <p className="muted">No guardian on record, so the family gets no text messages.</p>
              ) : (
                <ul className="stack">
                  {detail.guardians.map((g) => (
                    <li key={g.id}>
                      <strong>{g.fullName}</strong>
                      {g.relationship ? ", " + g.relationship : ""}
                      {g.primary ? " (main contact)" : ""}
                      <br />
                      {telHref(g.phone) ? (
                        <a className="figures" href={telHref(g.phone)}>
                          {phone(g.phone)}
                        </a>
                      ) : (
                        <span className="figures">{g.phone}</span>
                      )}
                      , texts in {g.smsLanguage === "sw" ? "Kiswahili" : "English"}
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>
          <section className="panel" aria-labelledby="receipts-heading">
            <h2 id="receipts-heading">Receipts</h2>
            <ReceiptTable receipts={detail.receipts} pdfBase="/api/ledger/receipts/" caption={"Receipts for " + detail.student.fullName} />
          </section>
          <section className="panel" aria-labelledby="statement-heading">
            <h2 id="statement-heading">Statement</h2>
            <StatementTable lines={detail.statement} caption={"Account statement for " + detail.student.fullName} />
          </section>
        </>
      )}
    </>
  );
}
