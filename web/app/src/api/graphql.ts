import { ApiError, http } from "./http";

interface GraphQLResponse<T> {
  data?: T | null;
  errors?: { message: string; extensions?: { classification?: string } }[];
}

/** Runs a read against the ledger's GraphQL API. */
export async function graphql<T>(query: string, variables: Record<string, unknown> = {}): Promise<T> {
  const response = await http<GraphQLResponse<T>>("/api/ledger/graphql", {
    method: "POST",
    body: { query, variables },
  });
  const error = response.errors?.[0];
  if (error) {
    const classification = error.extensions?.classification;
    if (classification === "FORBIDDEN" || classification === "UNAUTHORIZED") {
      throw new ApiError(403, "You do not have access to this.");
    }
    if (classification === "BAD_REQUEST") {
      throw new ApiError(400, error.message);
    }
    throw new ApiError(500, "Karo could not load this just now. Please try again in a moment.");
  }
  return response.data as T;
}
