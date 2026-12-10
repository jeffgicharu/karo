import { kes } from "../api/format";

/** An amount in shillings, set in figures so columns line up. */
export function Money({ minor, className = "" }: { minor: number; className?: string }) {
  return <span className={"money " + className}>{kes(minor)}</span>;
}

/** A student's balance, with its meaning written out, not left to colour. */
export function Balance({ minor }: { minor: number }) {
  if (minor > 0) {
    return (
      <span className="balance owed">
        <span className="money">{kes(minor)}</span> <span className="balance__word">owed</span>
      </span>
    );
  }
  if (minor < 0) {
    return (
      <span className="balance in-credit">
        <span className="money">{kes(-minor)}</span> <span className="balance__word">in credit</span>
      </span>
    );
  }
  return <span className="balance balance__word">Paid in full</span>;
}
