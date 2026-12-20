import { useId, useState, type KeyboardEvent, type PointerEvent, type ReactNode } from 'react';
import { useWidth } from './hooks';
import { fmtCompact, fmtDay, fmtInt } from './format';
import { Button, Card } from './ui';

/**
 * Biểu đồ vẽ tay bằng SVG theo quy tắc trực quan hoá:
 * - Màu theo vai trò (CSS --series-1, --series-2...), gán cố định theo thứ tự, không đổi khi lọc.
 * - Đường 2px, chấm cuối r=4 có viền 2px màu nền, lưới mảnh 1px, một trục Y duy nhất.
 * - Di chuột / phím mũi tên: đường dóng dọc bắt theo ngày gần nhất, tooltip liệt kê mọi chuỗi.
 * - Mỗi biểu đồ có chế độ "Bảng" (tương đương truy cập được của biểu đồ).
 * - Chữ luôn dùng màu chữ, không dùng màu của chuỗi.
 */

export type SeriesDef<K extends string> = { key: K; label: string; slot: 1 | 2 | 3 };
type Row<K extends string> = { date: string } & Record<K, number>;

const seriesColor = (slot: number) => `var(--series-${slot})`;

/** Làm tròn trục lên số "đẹp": 1, 2, 2.5, 5 × 10^n. */
function niceScale(maxValue: number, ticks = 4) {
  const raw = Math.max(1, maxValue) / ticks;
  const power = 10 ** Math.floor(Math.log10(raw));
  const step = [1, 2, 2.5, 5, 10].map((m) => m * power).find((s) => s >= raw) ?? raw;
  const niceStep = step < 1 ? 1 : step;
  const top = Math.ceil(Math.max(1, maxValue) / niceStep) * niceStep;
  const values: number[] = [];
  for (let v = 0; v <= top + 1e-9; v += niceStep) values.push(Math.round(v * 100) / 100);
  return { top, values };
}

function LineKey({ slot }: { slot: number }) {
  return (
    <svg width="16" height="8" aria-hidden="true" className="line-key">
      <line x1="1" y1="4" x2="15" y2="4" stroke={seriesColor(slot)} strokeWidth="2" strokeLinecap="round" />
    </svg>
  );
}

export function Legend<K extends string>({ series }: { series: SeriesDef<K>[] }) {
  if (series.length < 2) return null;
  return (
    <ul className="legend">
      {series.map((s) => (
        <li key={s.key}>
          <LineKey slot={s.slot} />
          {s.label}
        </li>
      ))}
    </ul>
  );
}

export function LineChart<K extends string>({
  data,
  series,
  height = 220,
  format = fmtInt,
  label,
}: {
  data: Row<K>[];
  series: SeriesDef<K>[];
  height?: number;
  format?: (n: number) => string;
  label: string;
}) {
  const [ref, measured] = useWidth<HTMLDivElement>();
  const [active, setActive] = useState<number | null>(null);
  const gradientId = useId();
  const width = Math.max(measured, 280);
  const n = data.length;

  const values = data.flatMap((d) => series.map((s) => d[s.key]));
  const { top, values: ticks } = niceScale(Math.max(0, ...values));
  const tickWidth = Math.max(...ticks.map((t) => fmtCompact(t).length)) * 7 + 10;
  const endLabelWidth = Math.max(...series.map((s) => format(data[n - 1]?.[s.key] ?? 0).length)) * 7 + 16;
  const m = { top: 12, right: Math.max(24, endLabelWidth), bottom: 26, left: tickWidth };
  const plotW = width - m.left - m.right;
  const plotH = height - m.top - m.bottom;
  const x = (i: number) => m.left + (n <= 1 ? plotW / 2 : (i * plotW) / (n - 1));
  const y = (v: number) => m.top + plotH - (v / top) * plotH;

  // Nhãn trục X: tối đa ~7 nhãn, luôn có ngày cuối.
  const every = Math.max(1, Math.ceil(n / 7));
  const xLabels = data.map((d, i) => ({ i, d })).filter(({ i }) => (n - 1 - i) % every === 0);

  // Nhãn giá trị ở cuối đường; nếu hai nhãn quá gần nhau thì bỏ (chú giải + tooltip + bảng đã có số).
  const ends = series.map((s) => ({ s, value: data[n - 1]?.[s.key] ?? 0, yy: y(data[n - 1]?.[s.key] ?? 0) }));
  const endsApart = ends.every((a, i) => ends.every((b, j) => i === j || Math.abs(a.yy - b.yy) >= 14));

  const pick = (clientX: number, rect: DOMRect) => {
    const px = ((clientX - rect.left) / rect.width) * width;
    const i = n <= 1 ? 0 : Math.round(((px - m.left) / plotW) * (n - 1));
    setActive(Math.min(n - 1, Math.max(0, i)));
  };
  const onPointer = (e: PointerEvent<SVGSVGElement>) => pick(e.clientX, e.currentTarget.getBoundingClientRect());
  const onKey = (e: KeyboardEvent) => {
    if (e.key === 'ArrowLeft') setActive((a) => Math.max(0, (a ?? n - 1) - 1));
    else if (e.key === 'ArrowRight') setActive((a) => Math.min(n - 1, (a ?? 0) + 1));
    else if (e.key === 'Escape') setActive(null);
    else return;
    e.preventDefault();
  };

  if (!n) return <p className="empty">Chưa có dữ liệu trong khoảng này.</p>;
  const point = active === null ? null : data[active];
  const tipLeft = active === null ? 0 : x(active);
  const flip = tipLeft > width - 180;

  return (
    <div className="chart" ref={ref}>
      <Legend series={series} />
      <div className="chart-plot">
        <svg
          width={width}
          height={height}
          role="img"
          aria-label={`${label}. Dùng phím mũi tên trái/phải để xem từng ngày.`}
          tabIndex={0}
          onPointerMove={onPointer}
          onPointerDown={onPointer}
          onPointerLeave={() => setActive(null)}
          onFocus={() => setActive((a) => a ?? n - 1)}
          onBlur={() => setActive(null)}
          onKeyDown={onKey}
        >
          {ticks.map((t) => (
            <g key={t}>
              <line
                x1={m.left}
                x2={width - m.right}
                y1={y(t)}
                y2={y(t)}
                className={t === 0 ? 'axis-line' : 'grid-line'}
              />
              <text x={m.left - 8} y={y(t)} className="tick" textAnchor="end" dominantBaseline="middle">
                {fmtCompact(t)}
              </text>
            </g>
          ))}
          {xLabels.map(({ i, d }) => (
            <text key={d.date} x={x(i)} y={height - 6} className="tick" textAnchor="middle">
              {fmtDay(d.date)}
            </text>
          ))}

          {series.length === 1 && (
            <>
              <defs>
                <linearGradient id={gradientId} x1="0" x2="0" y1="0" y2="1">
                  <stop offset="0" stopColor={seriesColor(series[0].slot)} stopOpacity="0.12" />
                  <stop offset="1" stopColor={seriesColor(series[0].slot)} stopOpacity="0.04" />
                </linearGradient>
              </defs>
              <path
                d={`M${x(0)},${y(0)} ${data.map((d, i) => `L${x(i)},${y(d[series[0].key])}`).join(' ')} L${x(n - 1)},${y(0)} Z`}
                fill={`url(#${gradientId})`}
              />
            </>
          )}

          {series.map((s) => (
            <path
              key={s.key}
              d={data.map((d, i) => `${i ? 'L' : 'M'}${x(i)},${y(d[s.key])}`).join(' ')}
              fill="none"
              stroke={seriesColor(s.slot)}
              strokeWidth="2"
              strokeLinejoin="round"
              strokeLinecap="round"
            />
          ))}

          {active !== null && (
            <line x1={x(active)} x2={x(active)} y1={m.top} y2={m.top + plotH} className="crosshair" />
          )}

          {series.map((s) => {
            const i = active ?? n - 1;
            return (
              <circle
                key={s.key}
                cx={x(i)}
                cy={y(data[i][s.key])}
                r="4"
                fill={seriesColor(s.slot)}
                stroke="var(--surface-1)"
                strokeWidth="2"
              />
            );
          })}

          {endsApart &&
            ends.map(({ s, value, yy }) => (
              <text key={s.key} x={x(n - 1) + 9} y={yy} className="end-label" dominantBaseline="middle">
                {format(value)}
              </text>
            ))}
        </svg>

        {point && (
          <div className={`tooltip ${flip ? 'is-flipped' : ''}`} style={{ left: tipLeft, top: m.top }} role="presentation">
            <div className="tooltip-title">{fmtDay(point.date, true)}</div>
            {series.map((s) => (
              <div key={s.key} className="tooltip-row">
                <LineKey slot={s.slot} />
                <strong>{format(point[s.key])}</strong>
                <span className="muted">{s.label}</span>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}

/** Bảng tương đương của biểu đồ theo ngày. */
export function SeriesTable<K extends string>({
  data,
  series,
  format = fmtInt,
}: {
  data: Row<K>[];
  series: SeriesDef<K>[];
  format?: (n: number) => string;
}) {
  return (
    <div className="table-wrap">
      <table className="table compact">
        <thead>
          <tr>
            <th>Ngày</th>
            {series.map((s) => (
              <th key={s.key} className="num">
                {s.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {data.map((d) => (
            <tr key={d.date}>
              <td>{fmtDay(d.date, true)}</td>
              {series.map((s) => (
                <td key={s.key} className="num">
                  {format(d[s.key])}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Thẻ biểu đồ theo ngày có nút chuyển Biểu đồ / Bảng. */
export function TrendCard<K extends string>({
  title,
  subtitle,
  data,
  series,
  busy,
  format,
}: {
  title: string;
  subtitle?: ReactNode;
  data: Row<K>[];
  series: SeriesDef<K>[];
  busy?: boolean;
  format?: (n: number) => string;
}) {
  const [asTable, setAsTable] = useState(false);
  return (
    <Card
      title={title}
      subtitle={subtitle}
      busy={busy}
      actions={
        <Button variant="ghost" aria-pressed={asTable} onClick={() => setAsTable((v) => !v)}>
          {asTable ? 'Biểu đồ' : 'Bảng'}
        </Button>
      }
    >
      {asTable ? (
        <SeriesTable data={data} series={series} format={format} />
      ) : (
        <LineChart data={data} series={series} label={title} format={format} />
      )}
    </Card>
  );
}

export type BarRow = { key: string; label: ReactNode; value: number; display?: string; hint?: string };

/**
 * Thanh ngang xếp hạng (một màu, lớn trước): dày 10px, đầu dữ liệu bo 4px, gốc vuông, số ở đầu thanh.
 * Tên và số luôn hiện bằng chữ nên danh sách này đồng thời là bảng.
 */
export function BarList({ rows, format = fmtInt, empty = 'Chưa có dữ liệu.' }: {
  rows: BarRow[];
  format?: (n: number) => string;
  empty?: string;
}) {
  if (!rows.length) return <p className="empty">{empty}</p>;
  const max = Math.max(1, ...rows.map((r) => r.value));
  return (
    <ul className="barlist">
      {rows.map((r) => (
        <li key={r.key} title={r.hint} tabIndex={r.hint ? 0 : undefined}>
          <span className="barlist-label">{r.label}</span>
          <span className="barlist-track">
            <span className="barlist-bar" style={{ width: `calc((100% - 84px) * ${r.value / max})` }} />
            <span className="barlist-value">{r.display ?? format(r.value)}</span>
          </span>
        </li>
      ))}
    </ul>
  );
}

/** Thanh đo một tỉ lệ so với giới hạn (vd. lượt gọi/RPM). Rãnh là bước nhạt của cùng dải màu. */
export function Meter({ value, max, tone = 'accent', label }: {
  value: number;
  max: number;
  tone?: 'accent' | 'warning' | 'critical';
  label: string;
}) {
  const ratio = max > 0 ? Math.min(1, value / max) : 0;
  return (
    <div className={`meter meter-${tone}`} role="meter" aria-valuemin={0} aria-valuemax={max} aria-valuenow={value} aria-label={label}>
      <div className="meter-fill" style={{ width: `${ratio * 100}%` }} />
    </div>
  );
}
