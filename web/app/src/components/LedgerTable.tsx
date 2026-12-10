import type { ReactNode } from "react";
import { Link } from "react-router";
import { Words } from "./Words";

/**
 * A list row for phones: the essentials on one line, the rest small beneath, and the whole row a link when the
 * row has a page of its own.
 */
export interface CompactRow {
  to?: string | undefined;
  title: ReactNode;
  figure: ReactNode;
  detail: ReactNode;
  /** A last, smaller line, such as who did something. */
  meta?: ReactNode;
}

export interface Column<T> {
  key: string;
  header: string;
  cell: (row: T) => ReactNode;
  /** Right-aligned figures. */
  numeric?: boolean;
  /** The cell that names the row, marked up as its header. */
  rowHeader?: boolean;
}

/**
 * A ruled table. On narrow screens, and at high zoom, each row becomes a card with the column names as
 * labels, so nothing scrolls sideways. The real header row stays in place for screen readers.
 */
export function LedgerTable<T>({
  caption,
  captionHidden = false,
  columns,
  rows,
  rowKey,
  footer,
  compact,
}: {
  caption: string;
  captionHidden?: boolean;
  columns: Column<T>[];
  rows: T[];
  rowKey: (row: T) => string;
  footer?: ReactNode;
  /** Shown instead of cards when the table no longer fits, for long lists on phones. */
  compact?: (row: T) => CompactRow;
}) {
  return (
    <div className={compact ? "table-wrap table-wrap--compact" : "table-wrap"}>
      <table className="ledger-table ledger-table--cards">
        <caption className={captionHidden ? "visually-hidden" : undefined}>{caption}</caption>
        <thead>
          <tr>
            {columns.map((column) => (
              <th key={column.key} scope="col" className={column.numeric ? "is-number" : undefined}>
                {column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={rowKey(row)}>
              {columns.map((column) => {
                const content = column.cell(row);
                // An empty cell is left out when the row is shown as a card, rather than drawn as a blank line.
                const empty = content === "" || content === null || content === undefined || content === false;
                const className = [column.numeric ? "is-number" : "", empty ? "is-empty" : ""].join(" ").trim() || undefined;
                // One wrapper per cell, so a card's two columns are always its label and its whole value.
                return column.rowHeader ? (
                  <th key={column.key} scope="row" data-label={column.header} className={className}>
                    <span className="cell">{content}</span>
                  </th>
                ) : (
                  <td key={column.key} data-label={column.header} className={className}>
                    <span className="cell">{content}</span>
                  </td>
                );
              })}
            </tr>
          ))}
        </tbody>
        {footer && <tfoot>{footer}</tfoot>}
      </table>
      {compact && (
        <ul className="compact-list" aria-label={caption}>
          {rows.map((row) => {
            const item = compact(row);
            const body = (
              <>
                <span className="compact-row__main">
                  <span className="compact-row__title">{item.title}</span>
                  <span className="compact-row__figure">{item.figure}</span>
                </span>
                <span className="compact-row__detail">
                  {typeof item.detail === "string" ? <Words text={item.detail} /> : item.detail}
                </span>
                {item.meta && <span className="compact-row__meta">{item.meta}</span>}
              </>
            );
            return (
              <li key={rowKey(row)}>
                {item.to ? (
                  <Link to={item.to} className="compact-row">
                    {body}
                  </Link>
                ) : (
                  <div className="compact-row compact-row--plain">{body}</div>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
