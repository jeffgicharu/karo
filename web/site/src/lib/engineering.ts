// Figures for the engineering page, read from the repository and public APIs when the site is built, so the
// page cannot drift from the code. Nothing here runs in the browser.
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, relative } from "node:path";

/** The repository's root: the nearest folder above the build's working directory with the Gradle settings. */
function repositoryRoot(): string {
  let dir = process.cwd();
  while (!existsSync(join(dir, "settings.gradle.kts"))) {
    const parent = dirname(dir);
    if (parent === dir) throw new Error("Not inside the Karo repository: " + process.cwd());
    dir = parent;
  }
  return dir;
}

const ROOT = repositoryRoot();
export const REPOSITORY = "jeffgicharu/karo";
const SONAR_PROJECT = "jeffgicharu_karo";

function files(dir: string, test: (path: string) => boolean): string[] {
  if (!existsSync(dir)) return [];
  const found: string[] = [];
  for (const name of readdirSync(dir)) {
    if (name === "node_modules" || name === "build" || name.startsWith(".")) continue;
    const path = join(dir, name);
    if (statSync(path).isDirectory()) found.push(...files(path, test));
    else if (test(path)) found.push(path);
  }
  return found;
}

export interface ModuleTests {
  module: string;
  tests: number;
  /** Tests that run against real PostgreSQL, Kafka or Redis in containers. */
  integration: number;
}

/** Every JUnit test in the repository, by module, counted from the source. */
export function testCounts(): ModuleTests[] {
  const modules: ModuleTests[] = [];
  for (const group of ["services", "libs", "simulators"]) {
    const base = join(ROOT, group);
    if (!existsSync(base)) continue;
    for (const name of readdirSync(base)) {
      const testDir = join(base, name, "src", "test");
      const sources = files(testDir, (path) => path.endsWith(".java"));
      let tests = 0;
      let integration = 0;
      for (const source of sources) {
        const text = readFileSync(source, "utf8");
        const count = (text.match(/^\s*@(Test|ParameterizedTest)\b/gm) ?? []).length;
        tests += count;
        if (/@SpringBootTest|Container(s)?\.class|KaroContainers|Testcontainers/.test(text)) integration += count;
      }
      if (tests > 0) modules.push({ module: relative(ROOT, join(base, name)), tests, integration });
    }
  }
  return modules.sort((a, b) => b.tests - a.tests);
}

export interface Limit {
  service: string;
  megabytes: number;
}

/** Each container's memory limit in the production compose file. */
export function memoryLimits(): Limit[] {
  const compose = readFileSync(join(ROOT, "infra/deploy/compose.yaml"), "utf8");
  const limits: Limit[] = [];
  let service = "";
  for (const line of compose.split("\n")) {
    const name = line.match(/^ {2}([a-z][a-z-]*):\s*$/);
    if (name) service = name[1]!;
    const limit = line.match(/^\s+mem_limit:\s*(\d+)([mg])/);
    if (limit && service) limits.push({ service, megabytes: Number(limit[1]) * (limit[2] === "g" ? 1024 : 1) });
  }
  return limits;
}

/** The headline line of an evaluation report in docs/evaluation. */
export function evaluationSummary(file: string): string | undefined {
  const path = join(ROOT, "docs/evaluation", file);
  if (!existsSync(path)) return undefined;
  return readFileSync(path, "utf8")
    .split("\n")
    .find((line) => /labelled cases/.test(line))
    ?.trim();
}

export interface LoadTest {
  ranAt: string;
  commit: string;
  scenario: string;
  machine: { cpu: string; cores: number; memoryGb: number; os: string };
  payments: number;
  peakPerSecond: number;
  failedRequestsPercent: number;
  confirmationMs: { p50: number; p95: number; p99: number; max: number };
  storedByIntake: number;
  bookedByLedger: number;
  appliedAutomatically: number;
  acceptedToBookedMs: { p50: number; p95: number; p99: number; max: number };
  secondsUntilLastBooked: number;
  sendingSeconds: number;
  acceptedPerSecond: number;
  bookedPerSecond: number;
  catchUpSeconds: number;
  bookedTwice: number;
}

export function loadTest(): LoadTest | undefined {
  const path = join(ROOT, "web/site/src/data/engineering/load-test.json");
  return existsSync(path) ? (JSON.parse(readFileSync(path, "utf8")) as LoadTest) : undefined;
}

async function json(url: string): Promise<unknown> {
  // GitHub refuses unauthenticated calls from busy CI runners; the workflow's own read-only token avoids that.
  // It goes only to api.github.com and never into the page.
  const token = process.env["GITHUB_TOKEN"];
  const headers: Record<string, string> = { Accept: "application/json", "User-Agent": "karo-site-build" };
  if (token && url.startsWith("https://api.github.com/")) headers["Authorization"] = `Bearer ${token}`;
  try {
    const response = await fetch(url, { headers, signal: AbortSignal.timeout(6000) });
    return response.ok ? await response.json() : undefined;
  } catch {
    return undefined;
  }
}

export interface CiRun {
  conclusion: string;
  number: number;
  url: string;
  finishedAt: string;
}

/** The last finished CI run on main, once the repository is public; undefined until then. */
export async function lastCiRun(): Promise<CiRun | undefined> {
  const data = (await json(
    `https://api.github.com/repos/${REPOSITORY}/actions/workflows/ci.yml/runs?branch=main&status=completed&per_page=1`,
  )) as { workflow_runs?: { conclusion: string; run_number: number; html_url: string; updated_at: string }[] } | undefined;
  const run = data?.workflow_runs?.[0];
  return run ? { conclusion: run.conclusion, number: run.run_number, url: run.html_url, finishedAt: run.updated_at } : undefined;
}

export interface Sonar {
  gate: string;
  measures: Record<string, string>;
  url: string;
}

/** SonarCloud's quality gate and headline measures, once the project exists; undefined until then. */
export async function sonar(): Promise<Sonar | undefined> {
  const gate = (await json(`https://sonarcloud.io/api/qualitygates/project_status?projectKey=${SONAR_PROJECT}`)) as
    | { projectStatus?: { status: string } }
    | undefined;
  if (!gate?.projectStatus) return undefined;
  const measured = (await json(
    `https://sonarcloud.io/api/measures/component?component=${SONAR_PROJECT}&metricKeys=coverage,bugs,vulnerabilities,code_smells,duplicated_lines_density`,
  )) as { component?: { measures?: { metric: string; value: string }[] } } | undefined;
  const measures = Object.fromEntries((measured?.component?.measures ?? []).map((m) => [m.metric, m.value]));
  return { gate: gate.projectStatus.status, measures, url: `https://sonarcloud.io/project/overview?id=${SONAR_PROJECT}` };
}

/** The commit and CI run this build comes from, when it is built in GitHub Actions. */
export function build(): { commit?: string; runNumber?: string; runUrl?: string } {
  const sha = process.env["GITHUB_SHA"];
  const run = process.env["GITHUB_RUN_ID"];
  const server = process.env["GITHUB_SERVER_URL"] ?? "https://github.com";
  return {
    ...(sha ? { commit: sha.slice(0, 7) } : {}),
    ...(process.env["GITHUB_RUN_NUMBER"] ? { runNumber: process.env["GITHUB_RUN_NUMBER"] } : {}),
    ...(run ? { runUrl: `${server}/${REPOSITORY}/actions/runs/${run}` } : {}),
  };
}
