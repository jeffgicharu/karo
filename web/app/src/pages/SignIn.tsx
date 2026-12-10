import { CircleAlert, KeyRound } from "lucide-react";
import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { Navigate, useNavigate, useSearchParams } from "react-router";
import { isStaff, useDemoSignIn, useRequestCode, useSession, useStaffSignIn, useVerifyCode, type Session } from "../api/session";
import { TextField } from "../components/Field";
import { Loading } from "../components/States";
import { ThemeToggle } from "../components/ThemeToggle";
import { FullPage } from "../layout/Shell";

type Tab = "staff" | "parent";

/** Only paths inside the app, so a crafted link cannot send someone elsewhere after signing in. */
function safeReturn(from: string | null): string | null {
  return from && from.startsWith("/") && !from.startsWith("//") ? from : null;
}

export function SignIn() {
  const session = useSession();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const [tab, setTab] = useState<Tab>(params.get("as") === "parent" ? "parent" : "staff");
  const heading = useRef<HTMLHeadingElement>(null);
  const from = safeReturn(params.get("from"));

  useEffect(() => {
    document.title = "Sign in · Karo";
    heading.current?.focus();
  }, []);

  const goHome = (signedIn: Session) => {
    const home = isStaff(signedIn.user) ? "/overview" : "/family";
    const wanted = from && (isStaff(signedIn.user) ? !from.startsWith("/family") : from.startsWith("/family"));
    navigate(wanted ? from : home, { replace: true });
  };

  if (session.isPending) {
    return (
      <FullPage>
        <Loading what="Karo" />
      </FullPage>
    );
  }
  if (session.data?.authenticated && session.data.user) {
    return <Navigate to={isStaff(session.data.user) ? "/overview" : "/family"} replace />;
  }
  const demo = session.data?.demo ?? false;

  const onTabKey = (event: KeyboardEvent<HTMLButtonElement>) => {
    if (event.key === "ArrowRight" || event.key === "ArrowLeft") {
      const next: Tab = tab === "staff" ? "parent" : "staff";
      setTab(next);
      document.getElementById("tab-" + next)?.focus();
      event.preventDefault();
    }
  };

  return (
    <FullPage>
      <div className="sign-in__card">
        <div className="cluster">
          <span className="brand">Karo</span>
          <span className="topbar__end">
            <ThemeToggle />
          </span>
        </div>
        <div className="stack stack--s">
          <h1 ref={heading} tabIndex={-1}>
            Sign in
          </h1>
          <p className="muted">School fees, received and accounted for.</p>
        </div>

        <div className="tabs" role="tablist" aria-label="Who is signing in">
          <button
            type="button"
            role="tab"
            id="tab-staff"
            aria-selected={tab === "staff"}
            aria-controls="panel-staff"
            tabIndex={tab === "staff" ? 0 : -1}
            onClick={() => setTab("staff")}
            onKeyDown={onTabKey}
          >
            School staff
          </button>
          <button
            type="button"
            role="tab"
            id="tab-parent"
            aria-selected={tab === "parent"}
            aria-controls="panel-parent"
            tabIndex={tab === "parent" ? 0 : -1}
            onClick={() => setTab("parent")}
            onKeyDown={onTabKey}
          >
            Parents
          </button>
        </div>

        <div role="tabpanel" id="panel-staff" aria-labelledby="tab-staff" hidden={tab !== "staff"}>
          <StaffSignIn demo={demo} onSignedIn={goHome} />
        </div>
        <div role="tabpanel" id="panel-parent" aria-labelledby="tab-parent" hidden={tab !== "parent"}>
          <ParentSignIn demo={demo} onSignedIn={goHome} />
        </div>
      </div>
    </FullPage>
  );
}

function FormError({ message }: { message: string }) {
  return (
    <div className="notice notice--danger" role="alert">
      <CircleAlert size={20} aria-hidden="true" />
      <div>{message}</div>
    </div>
  );
}

function StaffSignIn({ demo, onSignedIn }: { demo: boolean; onSignedIn: (session: Session) => void }) {
  const signIn = useStaffSignIn();
  const demoSignIn = useDemoSignIn();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [tried, setTried] = useState(false);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    setTried(true);
    if (email.trim() && password) signIn.mutate({ email: email.trim(), password }, { onSuccess: onSignedIn });
  };
  return (
    <div className="stack">
      {demo && (
        <section className="stack stack--s" aria-labelledby="demo-staff">
          <h2 id="demo-staff">Try the demo</h2>
          <p className="muted">A school full of invented students and payments. Nothing here is real.</p>
          <div className="sign-in__personas">
            <button
              type="button"
              className="persona"
              disabled={demoSignIn.isPending}
              onClick={() => demoSignIn.mutate("bursar", { onSuccess: onSignedIn })}
            >
              <strong>Peter Otieno, bursar</strong>
              <span>Matches payments, chases arrears, sends reminders</span>
            </button>
            <button
              type="button"
              className="persona"
              disabled={demoSignIn.isPending}
              onClick={() => demoSignIn.mutate("head", { onSuccess: onSignedIn })}
            >
              <strong>Grace Wambui, head teacher</strong>
              <span>Follows collections, reports and the audit log</span>
            </button>
          </div>
          {demoSignIn.isError && <FormError message={demoSignIn.error.message} />}
        </section>
      )}
      <form className="stack" onSubmit={submit} noValidate>
        {demo && <h2>Or sign in with an account</h2>}
        <TextField
          label="Email address"
          type="email"
          autoComplete="username"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          error={tried && !email.trim() ? "Enter your email address" : undefined}
          required
        />
        <TextField
          label="Password"
          type="password"
          autoComplete="current-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          error={tried && !password ? "Enter your password" : undefined}
          required
        />
        {signIn.isError && <FormError message={signIn.error.message} />}
        <div>
          <button type="submit" className="button" disabled={signIn.isPending}>
            {signIn.isPending ? "Signing in…" : "Sign in"}
          </button>
        </div>
      </form>
    </div>
  );
}

function ParentSignIn({ demo, onSignedIn }: { demo: boolean; onSignedIn: (session: Session) => void }) {
  const requestCode = useRequestCode();
  const verify = useVerifyCode();
  const demoSignIn = useDemoSignIn();
  const [phone, setPhone] = useState("");
  const [code, setCode] = useState("");
  const [sentTo, setSentTo] = useState<string | null>(null);
  const [tried, setTried] = useState(false);
  const codeField = useRef<HTMLDivElement>(null);

  // When the code form replaces the number form, put focus in the code field so no one is left on a removed
  // element.
  useEffect(() => {
    if (sentTo) codeField.current?.querySelector("input")?.focus();
  }, [sentTo]);

  const ask = (event: FormEvent) => {
    event.preventDefault();
    setTried(true);
    if (!phone.trim()) return;
    requestCode.mutate(phone.trim(), {
      onSuccess: () => {
        setSentTo(phone.trim());
        setTried(false);
      },
    });
  };
  const check = (event: FormEvent) => {
    event.preventDefault();
    setTried(true);
    if (code.length !== 6) return;
    verify.mutate({ phone: sentTo ?? phone.trim(), code: code.trim() }, { onSuccess: onSignedIn });
  };

  return (
    <div className="stack">
      <p className="muted">We send a six-digit code by text message to the number the school has for you.</p>
      {!sentTo ? (
        <form className="stack" onSubmit={ask} noValidate>
          <TextField
            label="Mobile number"
            type="tel"
            inputMode="tel"
            autoComplete="tel"
            hint="For example 0712 345 678"
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            error={tried && !phone.trim() ? "Enter your mobile number" : requestCode.isError ? requestCode.error.message : undefined}
            required
          />
          <div>
            <button type="submit" className="button" disabled={requestCode.isPending}>
              {requestCode.isPending ? "Sending…" : "Send me a code"}
            </button>
          </div>
        </form>
      ) : (
        <form className="stack" onSubmit={check} noValidate>
          <div className="notice notice--info" role="status">
            <KeyRound size={20} aria-hidden="true" />
            <div>
              <span>{requestCode.data?.message}</span>
              {requestCode.data?.demoCode && (
                <span>
                  This is the demo, so texts only reach the provider's sandbox. Your code is{" "}
                  <strong className="code-reveal">{requestCode.data.demoCode}</strong>
                </span>
              )}
            </div>
          </div>
          <div ref={codeField}>
            <TextField
              label="Six-digit code"
              inputMode="numeric"
              autoComplete="one-time-code"
              pattern="[0-9]*"
              maxLength={6}
              value={code}
              onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))}
              error={tried && code.length !== 6 ? "Enter the six digits from the text message" : verify.isError ? verify.error.message : undefined}
              required
            />
          </div>
          <div className="cluster">
            <button type="submit" className="button" disabled={verify.isPending}>
              {verify.isPending ? "Checking…" : "Sign in"}
            </button>
            <button
              type="button"
              className="button button--secondary"
              onClick={() => {
                setSentTo(null);
                setCode("");
                verify.reset();
              }}
            >
              Use a different number
            </button>
          </div>
        </form>
      )}
      {demo && (
        <section className="stack stack--s" aria-labelledby="demo-parent">
          <h2 id="demo-parent">Or try the demo</h2>
          <button
            type="button"
            className="persona"
            disabled={demoSignIn.isPending}
            onClick={() => demoSignIn.mutate("parent", { onSuccess: onSignedIn })}
          >
            <strong>James Mwangi, parent</strong>
            <span>Two children at Mwangaza Academy</span>
          </button>
          {demoSignIn.isError && <FormError message={demoSignIn.error.message} />}
        </section>
      )}
    </div>
  );
}
