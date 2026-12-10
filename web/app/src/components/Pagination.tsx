import { ChevronLeft, ChevronRight } from "lucide-react";

export function Pagination({
  page,
  size,
  total,
  label,
  onPage,
}: {
  page: number;
  size: number;
  total: number;
  label: string;
  onPage: (page: number) => void;
}) {
  const pages = Math.max(1, Math.ceil(total / size));
  if (total <= size) {
    return <p className="muted">{total === 1 ? "1 " + label.replace(/s$/, "") : total.toLocaleString("en-KE") + " " + label}</p>;
  }
  const first = page * size + 1;
  const last = Math.min(total, (page + 1) * size);
  return (
    <nav className="pagination" aria-label={"Pages of " + label}>
      <p aria-live="polite">
        Showing {first.toLocaleString("en-KE")} to {last.toLocaleString("en-KE")} of {total.toLocaleString("en-KE")} {label}
        <span className="visually-hidden">
          , page {page + 1} of {pages}
        </span>
      </p>
      <div className="cluster">
        <button type="button" className="button button--secondary" disabled={page === 0} onClick={() => onPage(page - 1)}>
          <ChevronLeft size={18} aria-hidden="true" />
          Previous
        </button>
        <button
          type="button"
          className="button button--secondary"
          disabled={page + 1 >= pages}
          onClick={() => onPage(page + 1)}
        >
          Next
          <ChevronRight size={18} aria-hidden="true" />
        </button>
      </div>
    </nav>
  );
}
