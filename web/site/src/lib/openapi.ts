// Turns the ledger's OpenAPI document (a copy kept in the repository and checked against the code by a test)
// into plain entries the API reference can render at build time. Nothing here runs in the browser.
import spec from "../data/openapi/ledger.json";

type Schema = {
  $ref?: string;
  type?: string;
  format?: string;
  items?: Schema;
  enum?: string[];
  properties?: Record<string, Schema>;
  additionalProperties?: Schema | boolean;
  required?: string[];
  maxLength?: number;
  minLength?: number;
  minimum?: number;
  maximum?: number;
  maxItems?: number;
  default?: unknown;
  description?: string;
};

type RawParameter = { in: string; name: string; required?: boolean; schema: Schema; description?: string };
type RawOperation = {
  operationId: string;
  summary?: string;
  description?: string;
  tags?: string[];
  parameters?: RawParameter[];
  requestBody?: { required?: boolean; content: Record<string, { schema: Schema }> };
  responses: Record<string, { description: string; content?: Record<string, { schema: Schema }> }>;
};

export interface Field {
  name: string;
  type: string;
  /** The schema a field refers to, for a link to its definition. */
  ref?: string | undefined;
  required: boolean;
  notes: string[];
  /** The values allowed, when the schema lists them. */
  options?: string[] | undefined;
  /** For a form field: uuid, date, integer or text. */
  input: "uuid" | "date" | "integer" | "text";
}

export interface Operation {
  id: string;
  method: string;
  path: string;
  summary: string;
  description?: string | undefined;
  tag: string;
  pathParams: Field[];
  queryParams: Field[];
  body?: { media: string; type: string; ref?: string | undefined } | undefined;
  response?:
    | { status: string; description: string; type: string; ref?: string | undefined; media?: string | undefined }
    | undefined;
  /** A GET returning JSON, which the page can send for the reader once they are signed in. */
  tryable: boolean;
  /** A GET returning a file (PDF, CSV or a workbook), which opens in a new tab instead. */
  file: boolean;
}

export interface SchemaDoc {
  name: string;
  fields: Field[];
}

const schemas = (spec.components?.schemas ?? {}) as Record<string, Schema>;

const TAG_ORDER = ["Students", "Review queue", "Receipts", "Exports", "Reminders", "Parents", "School set-up"];
const TAG_NOTES: Record<string, string> = {
  Students: "Find, enrol and import students, and charge or credit their accounts.",
  "Review queue": "Payments the rules could not place, and the bursar's decisions about them.",
  Receipts: "Receipts and statements as PDF files.",
  Exports: "Lists and reports as CSV or Excel workbooks.",
  Reminders: "Text messages to families who owe.",
  Parents: "What a signed-in parent may see: only their own children.",
  "School set-up": "Classes, terms, fee items, fee structures, collection accounts and invoicing.",
};

export const info = spec.info as { title: string; version: string; description: string };
export const server = (spec.servers?.[0]?.url ?? "/api/ledger") as string;
export const basePath = new URL(server).pathname;

function refName(ref: string): string {
  return ref.split("/").pop() ?? ref;
}

/** A schema described in words a reader can scan: "UUID", "list of ShareRequest", "one of CSV, XLSX". */
export function describe(schema: Schema | undefined): { type: string; ref?: string | undefined } {
  if (!schema) return { type: "nothing" };
  if (schema.$ref) return { type: refName(schema.$ref), ref: refName(schema.$ref) };
  if (schema.enum) return { type: "one of " + schema.enum.join(", ") };
  switch (schema.type) {
    case "array": {
      const inner = describe(schema.items);
      return { type: "list of " + inner.type, ref: inner.ref };
    }
    case "string":
      if (schema.format === "uuid") return { type: "UUID" };
      if (schema.format === "date") return { type: "date" };
      if (schema.format === "date-time") return { type: "date and time" };
      if (schema.format === "binary") return { type: "file" };
      return { type: "text" };
    case "integer":
      return { type: "whole number" };
    case "number":
      return { type: "number" };
    case "boolean":
      return { type: "true or false" };
    case "object":
      if (schema.additionalProperties && typeof schema.additionalProperties === "object") {
        return { type: "map of " + describe(schema.additionalProperties).type };
      }
      return { type: "object" };
    default:
      return { type: schema.type ?? "any" };
  }
}

function notes(name: string, schema: Schema): string[] {
  const out: string[] = [];
  if (/Minor$/.test(name)) out.push("in cents: KES 1 = 100");
  if (schema.maxLength !== undefined && schema.maxLength > 0) out.push(`up to ${schema.maxLength} characters`);
  if (schema.minimum !== undefined && schema.maximum !== undefined) {
    out.push(`${schema.minimum} to ${schema.maximum}`);
  } else if (schema.minimum !== undefined && schema.minimum > 0) {
    out.push(`at least ${schema.minimum}`);
  }
  if (schema.maxItems !== undefined) out.push(`up to ${schema.maxItems} items`);
  if (schema.default !== undefined) out.push(`default ${String(schema.default)}`);
  if (schema.description) out.push(schema.description);
  return out;
}

function field(name: string, schema: Schema, required: boolean): Field {
  const { type, ref } = describe(schema);
  const input =
    schema.format === "uuid" ? "uuid" : schema.format === "date" ? "date" : schema.type === "integer" ? "integer" : "text";
  return { name, type, ref, required, notes: notes(name, schema), options: schema.enum, input };
}

function firstContent(content: Record<string, { schema: Schema }> | undefined) {
  if (!content) return undefined;
  const first = Object.entries(content)[0];
  return first ? { media: first[0], schema: first[1].schema } : undefined;
}

const FILE_TYPES = ["application/pdf", "text/csv", "application/vnd.openxmlformats", "application/octet-stream"];

export const operations: Operation[] = Object.entries(spec.paths as Record<string, Record<string, RawOperation>>)
  .flatMap(([path, methods]) =>
    Object.entries(methods).map(([method, op]) => {
      const params = op.parameters ?? [];
      const body = firstContent(op.requestBody?.content);
      const entries = Object.entries(op.responses);
      const [status, response] = entries.find(([code]) => code.startsWith("2")) ?? entries[0] ?? ["", undefined];
      const returned = firstContent(response?.content);
      const isFile =
        method === "get" &&
        (path.endsWith(".pdf") ||
          path.includes("{format}") ||
          (returned !== undefined && FILE_TYPES.some((type) => returned.media.startsWith(type))));
      return {
        id: op.operationId,
        method: method.toUpperCase(),
        path,
        summary: op.summary ?? op.operationId,
        description: op.description,
        tag: op.tags?.[0] ?? "Other",
        pathParams: params.filter((p) => p.in === "path").map((p) => field(p.name, p.schema, true)),
        queryParams: params.filter((p) => p.in === "query").map((p) => field(p.name, p.schema, !!p.required)),
        body: body ? { media: body.media, ...describe(body.schema) } : undefined,
        response: response
          ? {
              status,
              description: response.description,
              media: returned?.media,
              ...(returned ? describe(returned.schema) : { type: "nothing" }),
            }
          : undefined,
        tryable: method === "get" && !isFile,
        file: isFile,
      } satisfies Operation;
    }),
  )
  .sort((a, b) => a.path.localeCompare(b.path) || order(a.method) - order(b.method));

function order(method: string): number {
  return ["GET", "POST", "PUT", "PATCH", "DELETE"].indexOf(method);
}

export const groups = TAG_ORDER.filter((tag) => operations.some((op) => op.tag === tag))
  .concat([...new Set(operations.map((op) => op.tag))].filter((tag) => !TAG_ORDER.includes(tag)))
  .map((tag) => ({
    tag,
    slug: tag.toLowerCase().replace(/[^a-z0-9]+/g, "-"),
    note: TAG_NOTES[tag],
    operations: operations.filter((op) => op.tag === tag),
  }));

export const schemaDocs: SchemaDoc[] = Object.entries(schemas)
  .map(([name, schema]) => ({
    name,
    fields: Object.entries(schema.properties ?? {}).map(([fieldName, fieldSchema]) =>
      field(fieldName, fieldSchema, (schema.required ?? []).includes(fieldName)),
    ),
  }))
  .sort((a, b) => a.name.localeCompare(b.name));

export function anchor(op: Operation): string {
  return "op-" + op.id.replace(/[^A-Za-z0-9]+/g, "-").toLowerCase();
}
