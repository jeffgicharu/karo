import type { ReactNode } from "react";

export interface BarDatum {
  key: string;
  label: string;
  /** From 0 to 1. */
  fraction: number;
  value: ReactNode;
}

/**
 * Horizontal bars with the value written beside each, so the chart can be read without telling shapes or
 * colours apart. Pair it with the same figures in a table.
 */
export function Bars({ data, label }: { data: BarDatum[]; label: string }) {
  return (
    <div className="bars-box">
    <ul className="bars" aria-label={label}>
      {data.map((d) => {
        const width = Math.max(0, Math.min(1, d.fraction)) * 100;
        return (
          <li key={d.key}>
            <span className="bars__label">{d.label}</span>
            <svg className="bars__track" viewBox="0 0 100 10" preserveAspectRatio="none" aria-hidden="true" focusable="false">
              <rect className="track" x="0" y="0" width="100" height="10" rx="1.5" />
              <rect className="fill" x="0" y="0" width={width} height="10" rx="1.5" />
            </svg>
            <span className="bars__value">{d.value}</span>
          </li>
        );
      })}
    </ul>
    </div>
  );
}

/**
 * Daily columns. Decorative for screen readers, which get the figures from the table beside it; the summary
 * in its label says what the chart shows. The dates beneath are page text, so they stay readable at any size.
 */
export function ColumnChart({
  values,
  ticks,
  summary,
}: {
  values: number[];
  /** A few dates to print under the chart, first to last, spread across it. */
  ticks: string[];
  summary: string;
}) {
  const max = Math.max(1, ...values);
  const width = 640;
  const height = 180;
  const gap = 3;
  const bottom = 4;
  const columnWidth = (width - gap * (values.length - 1)) / Math.max(1, values.length);
  return (
    <figure className="column-chart-box">
    <svg className="column-chart" viewBox={"0 0 " + width + " " + height} role="img" aria-label={summary}>
      <line x1="0" x2={width} y1={height - bottom} y2={height - bottom} />
      {values.map((v, i) => {
        const h = v === 0 ? 2 : Math.max(3, ((height - bottom - 6) * v) / max);
        return (
          <rect
            key={i}
            className={v === 0 ? "column column--empty" : "column"}
            x={i * (columnWidth + gap)}
            y={height - bottom - h}
            width={columnWidth}
            height={h}
            rx="1.5"
          />
        );
      })}
    </svg>
      <div className="column-chart__ticks" aria-hidden="true">
        {ticks.map((tick, i) => (
          <span key={tick + i}>{tick}</span>
        ))}
      </div>
    </figure>
  );
}
