import { CircleAlert, CircleCheck, CircleDashed, CircleDot, RotateCcw, Sparkles } from "lucide-react";

type Tone = "credit" | "attention" | "danger" | "info" | "neutral";

function Tag({ tone, icon: Icon, children }: { tone: Tone; icon: typeof CircleCheck; children: string }) {
  return (
    <span className={"tag tag--" + tone}>
      <Icon size={14} aria-hidden="true" strokeWidth={2.4} />
      {children}
    </span>
  );
}

const PAYMENT: Record<string, { tone: Tone; icon: typeof CircleCheck; label: string }> = {
  MATCHED: { tone: "credit", icon: CircleCheck, label: "Applied" },
  PARTIALLY_ALLOCATED: { tone: "attention", icon: CircleDot, label: "Partly applied" },
  UNMATCHED: { tone: "attention", icon: CircleDashed, label: "Needs review" },
  REFUND_REQUESTED: { tone: "info", icon: RotateCcw, label: "Refund requested" },
  REFUNDED: { tone: "neutral", icon: RotateCcw, label: "Refunded" },
  UNROUTED: { tone: "danger", icon: CircleAlert, label: "Unknown account" },
};

/** A payment's status as words with an icon, never colour alone. */
export function PaymentStatus({ status }: { status: string }) {
  const known = PAYMENT[status] ?? { tone: "neutral" as Tone, icon: CircleDot, label: status };
  return (
    <Tag tone={known.tone} icon={known.icon}>
      {known.label}
    </Tag>
  );
}

export function SourceTag({ source }: { source: "RULES" | "AI" }) {
  return source === "AI" ? (
    <Tag tone="attention" icon={Sparkles}>
      AI suggestion
    </Tag>
  ) : (
    <Tag tone="info" icon={CircleDot}>
      Matching rules
    </Tag>
  );
}

export function ReversedTag() {
  return (
    <Tag tone="danger" icon={RotateCcw}>
      Reversed
    </Tag>
  );
}

export function DaysOwing({ days }: { days: number }) {
  if (days > 90) return <Tag tone="danger" icon={CircleAlert}>{days + " days"}</Tag>;
  if (days > 30) return <Tag tone="attention" icon={CircleDot}>{days + " days"}</Tag>;
  return <Tag tone="neutral" icon={CircleDashed}>{days === 1 ? "1 day" : days + " days"}</Tag>;
}
