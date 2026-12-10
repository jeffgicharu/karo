import { useQuery } from "@tanstack/react-query";
import { ChevronRight, Copy } from "lucide-react";
import { useAnnounce } from "../components/Announcer";
import { Link } from "react-router";
import { balanceWords, overdueWords } from "../api/format";
import { graphql } from "../api/graphql";
import type { Child } from "../api/types";
import { Balance } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Empty, ErrorState, Loading } from "../components/States";

const CHILDREN = `{ myChildren { studentId schoolName admissionNumber fullName className balanceMinor overdueMinor nextDueOn paybill } }`;

export function Family() {
  const query = useQuery({ queryKey: ["my-children"], queryFn: () => graphql<{ myChildren: Child[] }>(CHILDREN) });
  const children = query.data?.myChildren;
  return (
    <>
      <PageHeader title="Your children" description="Balances, how to pay, statements and receipts." />
      {query.isPending && <Loading what="your children" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {children && children.length === 0 && (
        <Empty title="No children found">The school has no student with this phone number as a guardian. Please call the school office.</Empty>
      )}
      {children && children.length > 0 && (
        <div className="grid grid--two">
          {children.map((child) => (
            <section key={child.studentId} className="child-card" aria-labelledby={"child-" + child.studentId}>
              <div className="stack stack--s">
                <h2 id={"child-" + child.studentId}>{child.fullName}</h2>
                <p className="muted">
                  {child.schoolName}
                  {child.className ? ", " + child.className : ""}. Admission number{" "}
                  <span className="figures">{child.admissionNumber}</span>.
                </p>
              </div>
              <p className="child-card__balance">
                <Balance minor={child.balanceMinor} />
              </p>
              {child.balanceMinor > 0 && <p className="muted">{overdueWords(child.balanceMinor, child.overdueMinor, child.nextDueOn)}</p>}
              <HowToPay child={child} />
              <Link to={"/family/" + child.studentId} className="button button--secondary">
                Statement and receipts<span className="visually-hidden"> for {child.fullName}</span>
                <ChevronRight size={18} aria-hidden="true" />
              </Link>
            </section>
          ))}
        </div>
      )}
    </>
  );
}

/** A number to type into M-Pesa, with a button that copies it. */
function CopyValue({ label, value }: { label: string; value: string }) {
  const announce = useAnnounce();
  return (
    <span className="cluster">
      <strong className="figures">{value}</strong>
      <button
        type="button"
        className="button button--secondary button--small"
        onClick={() => {
          navigator.clipboard
            ?.writeText(value)
            .then(() => announce(label + " " + value + " copied."))
            .catch(() => announce("Could not copy. The " + label.toLowerCase() + " is " + value + "."));
        }}
      >
        <Copy size={16} aria-hidden="true" />
        Copy<span className="visually-hidden"> {label.toLowerCase()}</span>
      </button>
    </span>
  );
}

export function HowToPay({ child }: { child: Child }) {
  if (!child.paybill) {
    return <p className="muted">Please ask the school office how to pay.</p>;
  }
  return (
    <div className="pay-how">
      <h3>
        How to pay by <span className="nowrap">M-Pesa</span>
      </h3>
      <ol>
        <li>
          Choose Lipa na <span className="nowrap">M-Pesa</span>, then Pay Bill.
        </li>
        <li>
          Business number: <CopyValue label="Business number" value={child.paybill} />
        </li>
        <li>
          Account number: <CopyValue label="Account number" value={child.admissionNumber} />
        </li>
        <li>
          Enter the amount, then your <span className="nowrap">M-Pesa</span> PIN.
        </li>
      </ol>
      <p className="muted">{child.balanceMinor > 0 ? "Paying " + balanceWords(child.balanceMinor).replace(" owed", "") + " clears the balance. " : ""}You get a receipt by text message once the payment is applied.</p>
    </div>
  );
}
