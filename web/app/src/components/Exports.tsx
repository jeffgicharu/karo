import { Download } from "lucide-react";

/** Links to download a list as CSV or Excel, with the same filters as on screen. */
export function ExportLinks({ report, filters = {}, what }: { report: string; filters?: Record<string, string | undefined>; what: string }) {
  const query = new URLSearchParams(Object.entries(filters).filter((entry): entry is [string, string] => !!entry[1])).toString();
  const href = (format: string) => "/api/ledger/exports/" + report + "." + format + (query ? "?" + query : "");
  return (
    <div className="cluster">
      <a className="button button--secondary" href={href("xlsx")} download>
        <Download size={18} aria-hidden="true" />
        Excel<span className="visually-hidden"> download of {what}</span>
      </a>
      <a className="button button--secondary" href={href("csv")} download>
        <Download size={18} aria-hidden="true" />
        CSV<span className="visually-hidden"> download of {what}</span>
      </a>
    </div>
  );
}
