import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { http } from "./http";

export type Role = "BURSAR" | "SCHOOL_ADMIN" | "PARENT" | "PLATFORM_ADMIN" | "SERVICE";

export interface User {
  id: string;
  displayName: string;
  role: Role;
  schoolId: string | null;
  email: string | null;
  phone: string | null;
}

export interface Session {
  authenticated: boolean;
  user: User | null;
  demo: boolean;
}

export function isStaff(user: User | null | undefined): boolean {
  return user?.role === "BURSAR" || user?.role === "SCHOOL_ADMIN";
}

export function useSession() {
  return useQuery({
    queryKey: ["session"],
    queryFn: () => http<Session>("/api/session"),
    staleTime: 60_000,
  });
}

function useSignedIn() {
  const client = useQueryClient();
  return (session: Session) => {
    client.clear();
    client.setQueryData(["session"], session);
  };
}

export function useStaffSignIn() {
  const signedIn = useSignedIn();
  return useMutation({
    mutationFn: (body: { email: string; password: string }) =>
      http<Session>("/api/session/login", { method: "POST", body }),
    onSuccess: signedIn,
  });
}

export function useDemoSignIn() {
  const signedIn = useSignedIn();
  return useMutation({
    mutationFn: (persona: "bursar" | "head" | "parent") =>
      http<Session>("/api/session/demo", { method: "POST", body: { persona } }),
    onSuccess: signedIn,
  });
}

export function useRequestCode() {
  return useMutation({
    mutationFn: (phone: string) =>
      http<{ message: string; demoCode?: string }>("/api/session/otp", { method: "POST", body: { phone } }),
  });
}

export function useVerifyCode() {
  const signedIn = useSignedIn();
  return useMutation({
    mutationFn: (body: { phone: string; code: string }) =>
      http<Session>("/api/session/otp/verify", { method: "POST", body }),
    onSuccess: signedIn,
  });
}

export function useSignOut() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => http<unknown>("/api/session/logout", { method: "POST" }),
    onSettled: () => {
      const demo = client.getQueryData<Session>(["session"])?.demo ?? false;
      client.clear();
      // Signed out, but still on the demo: keep its one-click sign-ins, then confirm with the server.
      client.setQueryData(["session"], { authenticated: false, user: null, demo } satisfies Session);
      client.invalidateQueries({ queryKey: ["session"] });
    },
  });
}
