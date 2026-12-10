import { useQuery } from "@tanstack/react-query";
import { BarChart3, Banknote, Hourglass, Inbox, LayoutDashboard, ScrollText, Users, Home } from "lucide-react";
import { Navigate, useLocation } from "react-router";
import { graphql } from "../api/graphql";
import { isStaff, useSession } from "../api/session";
import { ErrorState, Loading } from "../components/States";
import { FullPage, Shell } from "./Shell";

function useSignInRedirect() {
  const location = useLocation();
  return "/sign-in?from=" + encodeURIComponent(location.pathname + location.search);
}

const QUEUE_COUNT = `{ viewer { name schoolName } reviewQueue(size: 1) { total } }`;

/** The bursar and head teacher's pages. Anyone else is sent where they belong. */
export function StaffArea() {
  const session = useSession();
  const signIn = useSignInRedirect();
  const header = useQuery({
    queryKey: ["staff-header"],
    queryFn: () => graphql<{ viewer: { name: string; schoolName: string }; reviewQueue: { total: number } }>(QUEUE_COUNT),
    enabled: isStaff(session.data?.user),
    refetchInterval: 60_000,
  });
  if (session.isPending) {
    return (
      <FullPage>
        <Loading what="your account" />
      </FullPage>
    );
  }
  if (session.isError) {
    return (
      <FullPage>
        <ErrorState error={session.error} onRetry={() => session.refetch()} />
      </FullPage>
    );
  }
  const user = session.data.user;
  if (!session.data.authenticated || !user) return <Navigate to={signIn} replace />;
  if (user.role === "PARENT") return <Navigate to="/family" replace />;
  if (!isStaff(user)) return <Navigate to="/sign-in" replace />;
  const waiting = header.data?.reviewQueue.total;
  return (
    <Shell
      home="/overview"
      subtitle={header.data?.viewer.schoolName}
      who={user.displayName + (user.role === "SCHOOL_ADMIN" ? ", head teacher" : ", bursar")}
      navLabel="Dashboard"
      nav={[
        { to: "/overview", label: "Overview", icon: LayoutDashboard },
        { to: "/queue", label: "Review queue", icon: Inbox, count: waiting, countLabel: "payments waiting" },
        { to: "/payments", label: "Payments", icon: Banknote },
        { to: "/students", label: "Students", icon: Users },
        { to: "/arrears", label: "Arrears", icon: Hourglass },
        { to: "/reports", label: "Reports", icon: BarChart3 },
        { to: "/audit", label: "Audit log", icon: ScrollText },
      ]}
    />
  );
}

/** The parent portal. */
export function ParentArea() {
  const session = useSession();
  const signIn = useSignInRedirect();
  if (session.isPending) {
    return (
      <FullPage>
        <Loading what="your account" />
      </FullPage>
    );
  }
  if (session.isError) {
    return (
      <FullPage>
        <ErrorState error={session.error} onRetry={() => session.refetch()} />
      </FullPage>
    );
  }
  const user = session.data.user;
  if (!session.data.authenticated || !user) return <Navigate to={signIn} replace />;
  if (isStaff(user)) return <Navigate to="/overview" replace />;
  return (
    <Shell
      home="/family"
      subtitle="for parents"
      who={user.displayName}
      navLabel="Parent portal"
      nav={[{ to: "/family", label: "My children", icon: Home }]}
    />
  );
}

/** The app's front door: straight to the right home, or to sign-in. */
export function Landing() {
  const session = useSession();
  if (session.isPending) {
    return (
      <FullPage>
        <Loading what="Karo" />
      </FullPage>
    );
  }
  const user = session.data?.user;
  if (!session.data?.authenticated || !user) return <Navigate to="/sign-in" replace />;
  return <Navigate to={isStaff(user) ? "/overview" : "/family"} replace />;
}
