// Turns the ledger's GraphQL schema (a copy kept beside the site and checked against the code by a test) into
// entries the explorer's reference can render at build time. Nothing here runs in the browser.
import {
  buildSchema,
  getNamedType,
  isEnumType,
  isInputObjectType,
  isObjectType,
  isScalarType,
  type GraphQLArgument,
  type GraphQLField,
  type GraphQLInputField,
  type GraphQLType,
} from "graphql";
import source from "../data/graphql/schema.graphqls?raw";

const schema = buildSchema(source);

export interface Arg {
  name: string;
  type: string;
  named: string;
  defaultValue?: string | undefined;
  description?: string | undefined;
}

export interface FieldDoc {
  name: string;
  type: string;
  /** The type the field's type wraps, for a link: [Payment!]! links to Payment. */
  named: string;
  description?: string | undefined;
  args: Arg[];
}

export interface TypeDoc {
  name: string;
  kind: "object" | "input" | "enum" | "scalar";
  description?: string | undefined;
  fields: FieldDoc[];
  values: string[];
}

export interface QueryGroup {
  title: string;
  note: string;
  fields: FieldDoc[];
}

const BUILT_IN = new Set(["String", "Int", "Float", "Boolean", "ID"]);

function arg(a: GraphQLArgument | GraphQLInputField): Arg {
  return {
    name: a.name,
    type: String(a.type),
    named: getNamedType(a.type).name,
    defaultValue: a.defaultValue === undefined ? undefined : JSON.stringify(a.defaultValue),
    description: a.description ?? undefined,
  };
}

function field(f: GraphQLField<unknown, unknown>): FieldDoc {
  return {
    name: f.name,
    type: String(f.type),
    named: getNamedType(f.type as GraphQLType).name,
    description: f.description ?? undefined,
    args: f.args.map(arg),
  };
}

export const overview = schema.description ?? "";

/** The schema's own comments split Query into who may ask: anyone signed in, staff, and parents. */
function queryGroups(): QueryGroup[] {
  const query = schema.getQueryType();
  if (!query) return [];
  const block = source.slice(source.indexOf("type Query {"), source.indexOf("\n}", source.indexOf("type Query {")));
  const order: { title: string; note: string; names: string[] }[] = [
    { title: "Anyone signed in", note: "", names: [] },
  ];
  for (const line of block.split("\n")) {
    const comment = line.trim().match(/^#\s*(.+)$/);
    if (comment) {
      const text = comment[1]!;
      const title = text.startsWith("Staff") ? "Staff" : text.startsWith("Parents") ? "Parents" : text;
      order.push({ title, note: text.replace(/^(Staff|Parents)[:.]?\s*/, ""), names: [] });
      continue;
    }
    const name = line.trim().match(/^([a-zA-Z]+)\s*[(:]/);
    if (name) order[order.length - 1]!.names.push(name[1]!);
  }
  const fields = query.getFields();
  return order
    .filter((group) => group.names.length > 0)
    .map((group) => ({
      title: group.title,
      note: group.note,
      fields: group.names.map((name) => fields[name]).filter((f) => f !== undefined).map(field),
    }));
}

export const queries = queryGroups();

export const types: TypeDoc[] = Object.values(schema.getTypeMap())
  .filter((type) => !type.name.startsWith("__") && !BUILT_IN.has(type.name) && type !== schema.getQueryType())
  .map((type): TypeDoc => {
    if (isObjectType(type)) {
      return { name: type.name, kind: "object", description: type.description ?? undefined, fields: Object.values(type.getFields()).map(field), values: [] };
    }
    if (isInputObjectType(type)) {
      return {
        name: type.name,
        kind: "input",
        description: type.description ?? undefined,
        fields: Object.values(type.getFields()).map((f) => ({ ...arg(f), args: [] })),
        values: [],
      };
    }
    if (isEnumType(type)) {
      return { name: type.name, kind: "enum", description: type.description ?? undefined, fields: [], values: type.getValues().map((v) => v.name) };
    }
    return { name: type.name, kind: isScalarType(type) ? "scalar" : "object", description: type.description ?? undefined, fields: [], values: [] };
  })
  .sort((a, b) => kindOrder(a.kind) - kindOrder(b.kind) || a.name.localeCompare(b.name));

function kindOrder(kind: TypeDoc["kind"]): number {
  return ["object", "input", "enum", "scalar"].indexOf(kind);
}

export const linkable = new Set(types.map((type) => type.name));

const SCALAR_NOTES: Record<string, string> = {
  Long: "A whole number up to 2⁶³. Every amount is one, in cents: 150000 is KES 1,500.",
  Date: "A day, as 2026-12-10. Days are Nairobi days.",
  DateTime: "A moment, as 2026-12-10T09:30:00Z.",
};

export function scalarNote(name: string): string | undefined {
  return SCALAR_NOTES[name];
}
