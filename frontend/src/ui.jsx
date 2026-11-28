import React, { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';

const inr = new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
export const money = (n) => (n === null || n === undefined || n === '' ? '' : '₹' + inr.format(Number(n)));
export const num = (n, dp = 3) => (n === null || n === undefined || n === '' ? '' : String(Number(Number(n).toFixed(dp))));
export const day = (d) => (d ? String(d).slice(0, 10) : '');
export const today = () => new Date().toISOString().slice(0, 10);
export const monthStart = () => today().slice(0, 8) + '01';

export function Badge({ tone, children }) {
  return <span className={'badge ' + (tone || '')}>{children}</span>;
}
const TONES = { SUBMITTED: 'warn', APPROVED: 'ok', INVOICED: 'ok', DISPATCHED: 'ok', REJECTED: 'bad', CANCELLED: 'bad', POSTED: 'ok', PENDING: 'warn', OPEN: 'warn', COMPLETED: 'ok' };
export const StatusBadge = ({ status }) => <Badge tone={TONES[status]}>{status}</Badge>;

/** Planned vs actual: tick = planned, bar = actual, red when beyond the tolerance. */
export function Gauge({ planned, actual, pct, flagged, unit = '' }) {
  const p = Number(planned), a = Number(actual);
  const max = Math.max(p, a, 0.0001) * 1.15;
  const sign = pct > 0 ? '+' : '';
  return (
    <div className="gauge-cell">
      <div className={'gauge' + (flagged ? ' bad' : '')} role="img" aria-label={`planned ${p}, actual ${a}`}>
        <div className="fill" style={{ width: Math.min(100, (a / max) * 100) + '%' }} />
        <div className="tick" style={{ left: (p / max) * 100 + '%' }} />
      </div>
      <small className={flagged ? 'bad' : ''}>
        {num(actual)} {unit} vs {num(planned)} planned{pct !== null && pct !== undefined ? ` (${sign}${Number(pct).toFixed(2)}%)` : ''}{flagged ? ' - beyond tolerance' : ''}
      </small>
    </div>
  );
}

/** Order line stock check: how much of the ordered quantity is in stock. */
export function StockBar({ need, have, unit = '' }) {
  const n = Number(need), h = Number(have);
  const short = n - h;
  return (
    <div className="gauge-cell">
      <div className={'gauge' + (short > 0 ? ' bad' : '')}>
        <div className="fill" style={{ width: Math.min(100, n === 0 ? 100 : (h / n) * 100) + '%' }} />
      </div>
      <small className={short > 0 ? 'bad' : ''}>
        {short > 0 ? `In stock ${num(h)} ${unit}. Short by ${num(short)}` : `In stock ${num(h)} ${unit}. Covered`}
      </small>
    </div>
  );
}

export function Modal({ title, onClose, children }) {
  useEffect(() => {
    const h = (e) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', h);
    return () => window.removeEventListener('keydown', h);
  }, [onClose]);
  return (
    <div className="overlay" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal" role="dialog" aria-modal="true" aria-label={title}>
        <div className="modal-head">
          <h1>{title}</h1>
          <button onClick={onClose} aria-label="Close">Close</button>
        </div>
        {children}
      </div>
    </div>
  );
}

const ToastCtx = createContext(() => {});
export const useToast = () => useContext(ToastCtx);
export function ToastProvider({ children }) {
  const [items, setItems] = useState([]);
  const idRef = useRef(0);
  const push = useCallback((message, bad = false) => {
    const id = ++idRef.current;
    setItems((x) => [...x, { id, message, bad }]);
    setTimeout(() => setItems((x) => x.filter((i) => i.id !== id)), bad ? 7000 : 3500);
  }, []);
  return (
    <ToastCtx.Provider value={push}>
      {children}
      <div className="toasts" role="status" aria-live="polite">
        {items.map((i) => <div key={i.id} className={'toast' + (i.bad ? ' bad' : '')}>{i.message}</div>)}
      </div>
    </ToastCtx.Provider>
  );
}

/** Runs an async loader and keeps data/error/loading. Call reload() after a change. */
export function useAsync(loader, deps = []) {
  const [state, setState] = useState({ data: null, error: null, loading: true });
  const run = useCallback(() => {
    setState((s) => ({ ...s, loading: true }));
    return loader().then(
      (data) => setState({ data, error: null, loading: false }),
      (error) => setState({ data: null, error, loading: false })
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  useEffect(() => { run(); }, [run]);
  return { ...state, reload: run };
}

export function Loading({ state }) {
  if (state.loading && !state.data) return <p className="muted">Loading...</p>;
  if (state.error) return <div className="notice bad">{state.error.message}</div>;
  return null;
}

export function Field({ label, children }) {
  return <label className="field">{label}{children}</label>;
}

/** Generic table from columns [{label, key|render, num}] and rows. */
export function Table({ columns, rows, onRow, selectedId, empty = 'Nothing here yet.' }) {
  if (!rows || rows.length === 0) return <div className="empty">{empty}</div>;
  return (
    <div className="scroll">
      <table>
        <thead><tr>{columns.map((c, i) => <th key={i} className={c.num ? 'num' : ''}>{c.label}</th>)}</tr></thead>
        <tbody>
          {rows.map((r, ri) => (
            <tr key={r.id ?? ri} className={(onRow ? 'clickable ' : '') + (selectedId !== undefined && r.id === selectedId ? 'selected' : '')} onClick={onRow ? () => onRow(r) : undefined}>
              {columns.map((c, i) => <td key={i} className={c.num ? 'num' : ''}>{c.render ? c.render(r) : r[c.key]}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function Tabs({ tabs, value, onChange }) {
  return (
    <div className="tabs" role="tablist">
      {tabs.map(([k, label]) => (
        <button key={k} role="tab" aria-selected={value === k} className={value === k ? 'active' : ''} onClick={() => onChange(k)}>{label}</button>
      ))}
    </div>
  );
}

const MONEY_COL = /(taxable|cgst|sgst|igst|total|value|amount|cost|materials|labour|power|other$|invoiced|received|outstanding|price|margin per|^gst$|days$|^rate$|tax|variance|margin %)/i;
function cell(col, v) {
  if (typeof v !== 'number') return v ?? '';
  if (MONEY_COL.test(col)) return v.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return v.toLocaleString('en-IN', { maximumFractionDigits: 3 });
}

/** Renders any report { title, columns, rows } the server returns. Flagged rows are tinted; total rows are bold. */
export function ReportGrid({ table }) {
  if (!table) return null;
  return (
    <div className="panel flush">
      <div style={{ padding: '.75rem 1rem', fontWeight: 600 }}>{table.title}</div>
      <div className="scroll">
        <table>
          <thead><tr>{table.columns.map((c, i) => <th key={i} className={i > 0 && table.rows.some((r) => typeof r[i] === 'number') ? 'num' : ''}>{c}</th>)}</tr></thead>
          <tbody>
            {table.rows.length === 0 && <tr><td colSpan={table.columns.length} className="empty">No records in this period.</td></tr>}
            {table.rows.map((r, ri) => (
              <tr key={ri} className={r.includes('FLAGGED') ? 'flagged' : String(r[0]).startsWith('Total') || String(r[0]).startsWith('Outward') ? 'total' : ''}>
                {r.map((v, ci) => <td key={ci} className={typeof v === 'number' ? 'num' : ''}>{cell(table.columns[ci], v)}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
