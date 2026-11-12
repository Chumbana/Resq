// Small reusable pieces used by many screens.
import { SEVC, DCOL } from './helpers';

export const Card = ({ children, style, onClick }) => <div className="card" style={style} onClick={onClick}>{children}</div>;
export const Tag = ({ text, color }) => <span className="tag" style={{ background: color || SEVC[text] || '#8aa0a8' }}>{text}</span>;
export const Stat = ({ label, value }) => <div className="stat"><span className="mute">{label}</span><b>{value ?? '—'}</b></div>;

export function Seg({ options, value, onChange }) {
  return (
    <div className="seg">
      {options.map((o) => (
        <button type="button" key={o} className={o === value ? 'on' : ''} onClick={() => onChange(o)}>{o}</button>
      ))}
    </div>
  );
}

/** Shows Loading / error / the screen once data has arrived. Usage: <Async state={s}>{(data) => ...}</Async> */
export function Async({ state, children }) {
  if (state.loading && !state.data) return <div className="card mute">Loading…</div>;
  if (state.error) return <div className="alert">⚠ {state.error}</div>;
  return children(state.data);
}

export function Donut({ items }) {
  let o = 0;
  return (
    <svg viewBox="0 0 100 100" width="110">
      {items.map((d, i) => {
        const l = d.percent * 2.513;
        const el = <circle key={i} cx="50" cy="50" r="38" fill="none" stroke={DCOL[i % 5]} strokeWidth="18"
                           strokeDasharray={`${l} 251.3`} strokeDashoffset={-o} transform="rotate(-90 50 50)" />;
        o += l;
        return el;
      })}
    </svg>
  );
}

export function Bars({ rows }) {
  const mx = Math.max(...rows.map((r) => Math.max(r.deaths, r.injuries)), 1), w = 320 / rows.length;
  return (
    <svg viewBox="0 0 340 150" width="100%">
      {rows.map((r, i) => {
        const x = 10 + i * w, a = (r.deaths * 100) / mx, b = (r.injuries * 100) / mx;
        return (
          <g key={r.year}>
            <rect x={x} y={115 - a} width={w / 2 - 2} height={a} fill="#e5484d" rx="2" />
            <rect x={x + w / 2} y={115 - b} width={w / 2 - 2} height={b} fill="#f5a524" rx="2" />
            <text x={x + w / 2} y="132" fontSize="8" fill="#93b0b8" textAnchor="middle">{r.year}</text>
          </g>
        );
      })}
    </svg>
  );
}

export function RainBars({ rows }) {
  const mx = Math.max(...rows.map((r) => r.rain_mm), 1), w = 320 / rows.length;
  return (
    <svg viewBox="0 0 340 150" width="100%">
      {rows.map((r, i) => {
        const x = 10 + i * w, h = (r.rain_mm * 100) / mx;
        return (
          <g key={r.month}>
            <rect x={x} y={115 - h} width={w - 4} height={h} fill="#2f80ed" rx="2" />
            <text x={x + (w - 4) / 2} y="132" fontSize="8" fill="#93b0b8" textAnchor="middle">{r.month.slice(2)}</text>
          </g>
        );
      })}
    </svg>
  );
}
