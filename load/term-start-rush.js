// The first morning of term, when hundreds of families pay at once: M-Pesa C2B validation and confirmation
// callbacks through the gateway, ramping to 100 payments a second and holding there. Run it against a local
// or staging stack, never production: see load/README.md.
import http from "k6/http";
import { check } from "k6";
import exec from "k6/execution";
import { Trend } from "k6/metrics";

const BASE = __ENV.BASE_URL || "http://localhost:9100";
const TOKEN = __ENV.CALLBACK_TOKEN || "0123456789abcdef0123456789abcdef";
const PAYBILL = __ENV.PAYBILL || "600984";
const BALANCES = __ENV.BALANCES_URL || "http://localhost:9120/internal/demo/balances";

export const options = {
  scenarios: {
    rush: {
      executor: "ramping-arrival-rate",
      startRate: 5,
      timeUnit: "1s",
      preAllocatedVUs: 60,
      maxVUs: 300,
      stages: [
        { target: 50, duration: "1m" },
        { target: 100, duration: "1m" },
        { target: 100, duration: "1m" },
        { target: 0, duration: "15s" },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    confirm_duration: ["p(95)<500"],
  },
  summaryTrendStats: ["avg", "med", "p(90)", "p(95)", "p(99)", "max"],
};

const confirmDuration = new Trend("confirm_duration", true);

/**
 * The demo school's families, so most payments name a real student, as most parents do, and one short ID for
 * the run, shared by every virtual user so the run's payments can be found afterwards.
 */
export function setup() {
  const families = http.get(BALANCES).json();
  if (!Array.isArray(families) || families.length === 0) throw new Error("No families from " + BALANCES);
  const run = (__ENV.RUN_ID || Date.now().toString(36)).slice(-3).toUpperCase();
  return { families, run };
}

function nairobiNow() {
  return new Date(Date.now() + 3 * 3600 * 1000).toISOString().replace(/[-:T]/g, "").slice(0, 14);
}

export default function (data) {
  const family = data.families[Math.floor(Math.random() * data.families.length)];
  const iteration = exec.scenario.iterationInTest;
  const payment = {
    TransactionType: "Pay Bill",
    // M-Pesa codes are ten characters; these start with L so a run's payments are easy to find.
    TransID: "L" + data.run + iteration.toString(36).toUpperCase().padStart(6, "0"),
    TransTime: nairobiNow(),
    TransAmount: (5 + Math.floor(Math.random() * 46)) * 100 + ".00",
    BusinessShortCode: PAYBILL,
    // Most parents type the admission number; some type "fees" and leave it to the bursar.
    BillRefNumber: Math.random() < 0.85 ? family.admissionNumber : "fees",
    InvoiceNumber: "",
    OrgAccountBalance: "",
    ThirdPartyTransID: "",
    MSISDN: family.guardianPhoneHash,
    FirstName: "PARENT",
    MiddleName: "",
    LastName: "",
  };
  const params = { headers: { "Content-Type": "application/json" } };
  const body = JSON.stringify(payment);
  const validate = http.post(`${BASE}/api/intake/c2b/${TOKEN}/validate`, body, params);
  check(validate, { "validation accepted": (r) => r.status === 200 });
  const confirm = http.post(`${BASE}/api/intake/c2b/${TOKEN}/confirm`, body, params);
  confirmDuration.add(confirm.timings.duration);
  check(confirm, { "confirmation accepted": (r) => r.status === 200 && r.json("ResultCode") === "0" });
}

export function handleSummary(data) {
  const run = data.setup_data.run;
  return {
    "load/results/term-start-rush.json": JSON.stringify({ run, finished: new Date().toISOString(), metrics: data.metrics }, null, 2),
    stdout: "\n" + summaryLine(data, run) + "\n",
  };
}

function summaryLine(data, run) {
  const confirm = data.metrics.confirm_duration.values;
  const failed = data.metrics.http_req_failed.values.rate;
  const iterations = data.metrics.iterations.values.count;
  return `run ${run}: ${iterations} payments, confirmation p50 ${confirm.med.toFixed(1)} ms, p95 ${confirm["p(95)"].toFixed(1)} ms, p99 ${confirm["p(99)"].toFixed(1)} ms, failed ${(failed * 100).toFixed(2)}%`;
}
