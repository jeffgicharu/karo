export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

export interface ChannelTotal {
  channel: string;
  payments: number;
  receivedMinor: number;
}

export interface DayCollection {
  date: string;
  payments: number;
  receivedMinor: number;
  appliedMinor: number;
  waitingMinor: number;
  byChannel: ChannelTotal[];
}

export interface Term {
  id: string;
  name: string;
  startsOn: string;
  endsOn: string;
  current: boolean;
}

export interface ClassCollection {
  classId: string | null;
  className: string;
  students: number;
  billedMinor: number;
  creditedMinor: number;
  collectedMinor: number;
  outstandingMinor: number;
  rate: number;
}

export interface TermSummary {
  term: Term;
  students: number;
  billedMinor: number;
  creditedMinor: number;
  collectedMinor: number;
  outstandingMinor: number;
  rate: number;
  classes: ClassCollection[];
}

export interface Share {
  studentId: string;
  admissionNumber: string;
  fullName: string;
  amountMinor: number;
}

export interface Suggestion {
  id: string;
  source: "RULES" | "AI";
  confidence: number;
  shares: Share[];
  evidence: string[];
  createdAt: string;
}

export interface Payment {
  id: string;
  channel: string;
  collectionAccount: string;
  externalReference: string;
  accountReference: string | null;
  amountMinor: number;
  unallocatedMinor: number;
  paidAt: string;
  payerName: string | null;
  payerPhone: string | null;
  narrative: string | null;
  status: string;
  suggestions: Suggestion[];
}

export interface Allocation {
  id: string;
  studentId: string;
  admissionNumber: string;
  fullName: string;
  amountMinor: number;
  method: string;
  confidence: number | null;
  reason: string;
  decidedBy: string;
  decidedAt: string;
  reversedAt: string | null;
  receiptNumber: string | null;
}

export interface Decision {
  action: string;
  reason: string;
  decidedBy: string;
  decidedAt: string;
}

export interface PaymentDetail {
  payment: Payment;
  allocations: Allocation[];
  decisions: Decision[];
}

export interface StudentRow {
  id: string;
  admissionNumber: string;
  fullName: string;
  className: string | null;
  active: boolean;
  balanceMinor: number;
}

export interface Guardian {
  id: string;
  fullName: string;
  phone: string;
  relationship: string | null;
  smsLanguage: string;
  primary: boolean;
}

export interface StatementLine {
  effectiveAt: string;
  recordedAt: string;
  type: string;
  description: string;
  details: string;
  chargedMinor: number;
  paidMinor: number;
  balanceAfterMinor: number;
  items: { description: string; amountMinor: number }[];
}

export interface Receipt {
  allocationId: string;
  receiptNumber: string | null;
  amountMinor: number;
  paidAt: string;
  channel: string;
  externalReference: string;
  appliedAt: string;
  reversed: boolean;
}

export interface ArrearsRow {
  studentId: string;
  admissionNumber: string;
  fullName: string;
  className: string | null;
  balanceMinor: number;
  oldestUnpaidOn: string | null;
  daysOwing: number;
  guardianName: string | null;
  guardianPhone: string | null;
}

export interface AgeingBucket {
  label: string;
  fromDays: number;
  toDays: number | null;
  students: number;
  owedMinor: number;
}

export interface MatchingStatistics {
  from: string;
  to: string;
  payments: number;
  automatic: number;
  byBursar: number;
  aiAssisted: number;
  waiting: number;
  refundRequested: number;
  aiSuggested: number;
  automaticRate: number;
  medianMinutesToDecision: number | null;
}

export interface AuditEntry {
  id: string;
  occurredAt: string;
  actorName: string;
  action: string;
  actionLabel: string;
  subjectType: string;
  subjectId: string | null;
  summary: string;
}

export interface SchoolClass {
  id: string;
  name: string;
}

export interface Child {
  studentId: string;
  schoolName: string;
  admissionNumber: string;
  fullName: string;
  className: string | null;
  balanceMinor: number;
  paybill: string | null;
}
