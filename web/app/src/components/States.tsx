import { CircleAlert, Inbox } from "lucide-react";
import type { ReactNode } from "react";
import { Words } from "./Words";

export function Loading({ what }: { what: string }) {
  return (
    <div className="loading" role="status">
      <span className="loading__dot" aria-hidden="true" />
      Loading {what}…
    </div>
  );
}

export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const message = error instanceof Error ? error.message : "Something went wrong.";
  return (
    <div className="notice notice--danger" role="alert">
      <CircleAlert size={20} aria-hidden="true" />
      <div>
        <strong>This could not be loaded.</strong>
        <span>{message}</span>
        {onRetry && (
          <span>
            <button type="button" className="button button--secondary button--small" onClick={onRetry}>
              Try again
            </button>
          </span>
        )}
      </div>
    </div>
  );
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="state">
      <Inbox size={28} aria-hidden="true" />
      <h3>{title}</h3>
      {children && <p>{typeof children === "string" ? <Words text={children} /> : children}</p>}
    </div>
  );
}
