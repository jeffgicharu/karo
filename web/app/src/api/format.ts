const NAIROBI = "Africa/Nairobi";

const shillings = new Intl.NumberFormat("en-KE", { minimumFractionDigits: 0, maximumFractionDigits: 2 });
const exact = new Intl.NumberFormat("en-KE", { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** 1500000 cents as "KES 15,000"; 1500050 as "KES 15,000.50". */
export function kes(minor: number): string {
  const value = minor / 100;
  return "KES " + (minor % 100 === 0 ? shillings.format(value) : exact.format(value));
}

/** A balance in words a parent understands: owed, paid in full, or in credit. */
export function balanceWords(minor: number): string {
  if (minor > 0) return kes(minor) + " owed";
  if (minor < 0) return kes(-minor) + " in credit";
  return "Fully paid";
}

/**
 * A balance with the part that is overdue: "KES 29,000 owed, of which KES 13,200 is overdue", or "KES 29,000
 * owed, due 5 Jan 2027. Nothing is overdue." when next term's fees were invoiced ahead.
 */
export function overdueWords(balance: number, overdue: number, nextDueOn?: string | null): string {
  if (balance <= 0) return balanceWords(balance);
  if (overdue <= 0) return kes(balance) + " owed" + (nextDueOn ? ", due " + date(nextDueOn) : "") + ". Nothing is overdue.";
  if (overdue >= balance) return kes(balance) + " owed, all of it overdue";
  return kes(balance) + " owed, of which " + kes(overdue) + " is overdue";
}

/** Whole percentages, without rounding a nearly finished job up to 100% or a small start down to 0%. */
export function percent(rate: number): string {
  const whole = Math.round(rate * 100);
  if (whole >= 100 && rate < 1) return "99%";
  if (whole === 0 && rate > 0) return "under 1%";
  return whole + "%";
}

const dateFormat = new Intl.DateTimeFormat("en-KE", { day: "numeric", month: "short", year: "numeric", timeZone: NAIROBI });
const longDateFormat = new Intl.DateTimeFormat("en-KE", {
  weekday: "long",
  day: "numeric",
  month: "long",
  year: "numeric",
  timeZone: NAIROBI,
});
const dateTimeFormat = new Intl.DateTimeFormat("en-KE", {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
  timeZone: NAIROBI,
});

/** "2027-01-06" or an ISO moment, as "6 Jan 2027". Plain dates are read as calendar days, not moments. */
export function date(value: string): string {
  const parsed = /^\d{4}-\d{2}-\d{2}$/.test(value) ? new Date(value + "T12:00:00Z") : new Date(value);
  return dateFormat.format(parsed);
}

export function longDate(value: string): string {
  return longDateFormat.format(new Date(value + "T12:00:00Z"));
}

export function dateTime(value: string): string {
  return dateTimeFormat.format(new Date(value));
}

/** Today in Nairobi, as YYYY-MM-DD. */
export function today(): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: NAIROBI }).format(new Date());
}

export function daysBefore(isoDate: string, days: number): string {
  const d = new Date(isoDate + "T12:00:00Z");
  d.setUTCDate(d.getUTCDate() - days);
  return d.toISOString().slice(0, 10);
}

export const channelLabel: Record<string, string> = {
  MPESA_C2B: "M-Pesa",
  BANK_FILE: "Bank statement",
  BANK_FEED: "Bank feed",
};

/** How a payment arrived, as part of a sentence: "1 payment, by M-Pesa". */
export const channelPhrase: Record<string, string> = {
  MPESA_C2B: "by M-Pesa",
  BANK_FILE: "from a bank statement",
  BANK_FEED: "at the bank",
};

export const methodLabel: Record<string, string> = {
  EXACT_REFERENCE: "Automatic, exact admission number",
  RULE: "Automatic, matching rules",
  MANUAL: "By a bursar",
  AI_ASSISTED: "By a bursar, with the AI suggestion",
};

/** Who applied money and how: "By Peter Otieno", "By Peter Otieno, with the AI suggestion", "Automatic matching, exact admission number". */
export function decidedWords(method: string, name: string): string {
  if (method === "MANUAL") return "By " + name;
  if (method === "AI_ASSISTED") return "By " + name + ", with the AI suggestion";
  const how = method === "EXACT_REFERENCE" ? "exact admission number" : "matching rules";
  return name === "Automatic matching" ? "Automatic matching, " + how : (methodLabel[method] ?? method) + ", by " + name;
}

/** 254700000105 as "+254 700 000 105", which screen readers read in groups. Masked numbers stay as given. */
export function phone(value: string): string {
  return /^254\d{9}$/.test(value) ? "+254 " + value.slice(3, 6) + " " + value.slice(6, 9) + " " + value.slice(9) : value;
}

export function telHref(value: string): string | undefined {
  return /^254\d{9}$/.test(value) ? "tel:+" + value : undefined;
}

/** 50 minutes, 14 hours, or 2 days: whichever reads naturally. */
export function duration(minutes: number): string {
  if (minutes < 120) return plural(Math.round(minutes), "minute");
  if (minutes < 48 * 60) return plural(Math.round(minutes / 60), "hour");
  return plural(Math.round(minutes / (24 * 60)), "day");
}

export function plural(count: number, one: string, many: string = one + "s"): string {
  return count.toLocaleString("en-KE") + " " + (count === 1 ? one : many);
}
