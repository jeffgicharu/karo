import { createBrowserRouter } from "react-router";
import { Landing, ParentArea, StaffArea } from "./layout/Guards";
import { Arrears } from "./pages/Arrears";
import { Audit } from "./pages/Audit";
import { Child } from "./pages/Child";
import { Family } from "./pages/Family";
import { NotFound } from "./pages/NotFound";
import { Overview } from "./pages/Overview";
import { PaymentPage } from "./pages/PaymentPage";
import { Payments } from "./pages/Payments";
import { Queue } from "./pages/Queue";
import { Reports } from "./pages/Reports";
import { SignIn } from "./pages/SignIn";
import { StudentPage } from "./pages/StudentPage";
import { Students } from "./pages/Students";

export const router = createBrowserRouter(
  [
    { path: "/", element: <Landing /> },
    { path: "/sign-in", element: <SignIn /> },
    {
      element: <StaffArea />,
      children: [
        { path: "/overview", element: <Overview /> },
        { path: "/queue", element: <Queue /> },
        { path: "/queue/:paymentId", element: <PaymentPage from="queue" /> },
        { path: "/payments", element: <Payments /> },
        { path: "/payments/:paymentId", element: <PaymentPage from="payments" /> },
        { path: "/students", element: <Students /> },
        { path: "/students/:studentId", element: <StudentPage /> },
        { path: "/arrears", element: <Arrears /> },
        { path: "/reports", element: <Reports /> },
        { path: "/audit", element: <Audit /> },
      ],
    },
    {
      element: <ParentArea />,
      children: [
        { path: "/family", element: <Family /> },
        { path: "/family/:studentId", element: <Child /> },
      ],
    },
    { path: "*", element: <NotFound /> },
  ],
  { basename: "/app" },
);
