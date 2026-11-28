import React, { useEffect, useMemo, useState } from 'react';
import { api } from '../api.js';
import { Badge, Field, Gauge, Loading, Modal, ReportGrid, StatusBadge, Table, Tabs, day, money, monthStart, num, today, useAsync, useToast } from '../ui.jsx';

const UNITS = { KG: ['KG', 'G'], L: ['L', 'ML'], PCS: ['PCS'], PACKET: ['PACKET', 'CARTON'] };
const pct = (planned, actual) => (Number(planned) === 0 ? null : ((Number(actual) - Number(planned)) * 100) / Number(planned));

// ================================================================ production runs
export function Production({ role }) {
  const [tab, setTab] = useState('runs');
  const runs = useAsync(() => api.get('/production/runs'), []);
  const [sel, setSel] = useState(null);
  const canWork = role === 'ADMIN' || role === 'PRODUCTION';
  return (
    <>
      <div className="page-head"><h1>Production</h1><button onClick={runs.reload}>Refresh</button></div>
      <Tabs tabs={[['runs', 'Runs'], ...(canWork ? [['start', 'Start a run']] : [])]} value={tab} onChange={setTab} />
      {tab === 'runs' && (
        <>
          <Loading state={runs} />
          <div className="panel flush">
            <Table
              empty="No production runs yet."
              onRow={(r) => setSel(r.id)}
              columns={[
                { label: 'Run', render: (r) => <strong>{r.run_no}</strong> }, { label: 'Date', render: (r) => day(r.run_date) }, { label: 'Product', key: 'product_name' },
                { label: 'Expected', num: true, render: (r) => num(r.expected_output) }, { label: 'Good packets', num: true, render: (r) => (r.good_output === null ? '' : num(r.good_output)) },
                { label: 'Yield', num: true, render: (r) => (r.yield_variance_pct === null ? '' : <Badge tone={r.yield_flagged ? 'bad' : 'ok'}>{Number(r.yield_variance_pct).toFixed(2)}%</Badge>) },
                { label: 'Flags', render: (r) => (r.flagged_lines > 0 ? <Badge tone="bad">{r.flagged_lines} material</Badge> : '') },
                { label: 'Cost / packet', num: true, render: (r) => (r.cost_per_packet === null ? '' : money(r.cost_per_packet)) },
                { label: 'Status', render: (r) => <StatusBadge status={r.status} /> },
              ]}
              rows={runs.data || []}
            />
          </div>
        </>
      )}
      {tab === 'start' && <StartRun onStarted={(id) => { runs.reload(); setTab('runs'); setSel(id); }} />}
      {sel && <Modal title="Production run" onClose={() => setSel(null)}><RunDetail id={sel} canWork={canWork} onChanged={runs.reload} /></Modal>}
    </>
  );
}

function StartRun({ onStarted }) {
  const toast = useToast();
  const boms = useAsync(() => api.get('/boms'), []);
  const settings = useAsync(() => api.get('/admin/settings'), []);
  const tol = Number(settings.data?.variance_tolerance_pct ?? 3);
  const [productId, setProductId] = useState('');
  const [batches, setBatches] = useState('1');
  const [date, setDate] = useState(today());
  const [notes, setNotes] = useState('');
  const [actual, setActual] = useState({});
  const [busy, setBusy] = useState(false);
  const bom = (boms.data || []).find((b) => String(b.product_id) === String(productId));
  const raw = bom ? bom.lines.filter((l) => l.item_type === 'RAW') : [];
  useEffect(() => setActual({}), [productId]);
  const planned = (l) => Number(l.qty) * Number(batches || 0);
  const val = (l) => (actual[l.item_id] !== undefined ? actual[l.item_id] : planned(l));

  async function start() {
    setBusy(true);
    try {
      const r = await api.post('/production/runs', {
        productId: Number(productId), batches: Number(batches), runDate: date, notes: notes || null,
        issues: raw.map((l) => ({ itemId: l.item_id, qty: Number(val(l)), unit: l.unit })),
      });
      toast(`${r.run_no} started. Raw materials issued from stock.`);
      onStarted(r.id);
    } catch (e) { toast(e.message, true); } finally { setBusy(false); }
  }

  return (
    <div className="panel stack">
      <Loading state={boms} />
      <div className="row">
        <Field label="Product">
          <select value={productId} onChange={(e) => setProductId(e.target.value)}>
            <option value="">Choose product</option>
            {(boms.data || []).map((b) => <option key={b.id} value={b.product_id}>{b.product_name}</option>)}
          </select>
        </Field>
        <Field label="Batches"><input type="number" min="0.001" step="0.5" value={batches} onChange={(e) => setBatches(e.target.value)} /></Field>
        <Field label="Date"><input type="date" value={date} onChange={(e) => setDate(e.target.value)} /></Field>
      </div>
      {bom && (
        <>
          <p className="muted">Recipe: {num(bom.yield_packets)} packets per batch, so {num(Number(bom.yield_packets) * Number(batches || 0))} packets expected. Enter what was really issued; anything beyond {tol}% from the recipe is flagged.</p>
          <div className="panel flush">
            <table>
              <thead><tr><th>Raw material</th><th className="num">Planned</th><th className="num">Actually issued</th><th>Variance</th></tr></thead>
              <tbody>
                {raw.map((l) => {
                  const p = pct(planned(l), val(l));
                  const flag = p === null ? Number(val(l)) > 0 : Math.abs(p) > tol;
                  return (
                    <tr key={l.item_id}>
                      <td>{l.item_name}</td>
                      <td className="num">{num(planned(l))} {l.unit}</td>
                      <td className="num"><input type="number" step="0.001" min="0" style={{ width: 110 }} value={val(l)} onChange={(e) => setActual({ ...actual, [l.item_id]: e.target.value })} /> {l.unit}</td>
                      <td>{p === null ? '' : <Badge tone={flag ? 'bad' : 'ok'}>{p > 0 ? '+' : ''}{p.toFixed(2)}%</Badge>}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Field label="Notes (optional)"><input value={notes} onChange={(e) => setNotes(e.target.value)} /></Field>
          <div><button className="primary" disabled={busy || !(Number(batches) > 0)} onClick={start}>Issue materials and start run</button></div>
        </>
      )}
    </div>
  );
}

function RunDetail({ id, canWork, onChanged }) {
  const toast = useToast();
  const s = useAsync(() => api.get('/production/runs/' + id), [id]);
  const boms = useAsync(() => api.get('/boms'), []);
  const r = s.data;
  const [out, setOut] = useState({ good: '', damaged: '0' });
  const [pack, setPack] = useState({});
  const [oh, setOh] = useState(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => { if (r) setOh({ labour: String(r.labour_cost), power: String(r.power_cost), other: String(r.other_cost) }); }, [r?.labour_cost, r?.power_cost, r?.other_cost]);

  if (!r) return <Loading state={s} />;
  const bom = (boms.data || []).find((b) => b.product_id === r.product_id);
  const packLines = bom ? bom.lines.filter((l) => l.item_type === 'PACKAGING') : [];
  const packDefault = (l) => (l.per_pack ? Number(out.good || 0) + Number(out.damaged || 0) : Number(l.qty) * Number(r.batches));
  const packVal = (l) => (pack[l.item_id] !== undefined ? pack[l.item_id] : packDefault(l));
  const reload = () => { s.reload(); onChanged(); };

  async function complete() {
    setBusy(true);
    try {
      await api.post(`/production/runs/${id}/complete`, {
        goodPackets: Number(out.good), damagedPouches: Number(out.damaged || 0),
        packaging: packLines.map((l) => ({ itemId: l.item_id, qty: Number(packVal(l)), unit: l.unit })),
      });
      toast('Run completed. Packaging issued and finished goods added to stock.');
      reload();
    } catch (e) { toast(e.message, true); } finally { setBusy(false); }
  }
  async function saveOverheads() {
    try {
      await api.put(`/production/runs/${id}/overheads`, { labour: Number(oh.labour || 0), power: Number(oh.power || 0), other: Number(oh.other || 0) });
      toast('Overheads saved'); reload();
    } catch (e) { toast(e.message, true); }
  }

  return (
    <div className="stack">
      <div style={{ display: 'flex', gap: '.5rem', alignItems: 'center', flexWrap: 'wrap' }}>
        <h2 style={{ margin: 0 }}>{r.run_no}: {r.product_name}</h2><StatusBadge status={r.status} />
      </div>
      <p className="muted">{day(r.run_date)}, {num(r.batches)} batch(es), expected {num(r.expected_output)} packets. Tolerance {num(r.tolerance_pct, 2)}%.</p>

      <h3>Materials: planned against actual</h3>
      <div className="panel flush">
        <Table
          columns={[
            { label: 'Item', key: 'item_name' }, { label: 'Stage', render: (l) => (l.phase === 'ISSUE' ? 'Raw material' : 'Packaging') },
            { label: 'Planned vs actual', render: (l) => <Gauge planned={l.planned_qty} actual={l.actual_qty} pct={l.variance_pct} flagged={l.flagged} unit={l.unit} /> },
            { label: 'Rate', num: true, render: (l) => money(l.rate) }, { label: 'Cost', num: true, render: (l) => money(l.cost) },
          ]}
          rows={r.lines}
        />
      </div>

      {r.status === 'OPEN' && canWork && (
        <div className="panel stack">
          <h3 style={{ margin: 0 }}>Record output</h3>
          <div className="row">
            <Field label="Good packets"><input type="number" min="0" value={out.good} onChange={(e) => setOut({ ...out, good: e.target.value })} /></Field>
            <Field label="Damaged pouches (scrap)"><input type="number" min="0" value={out.damaged} onChange={(e) => setOut({ ...out, damaged: e.target.value })} /></Field>
          </div>
          {packLines.length > 0 && (
            <div className="row">
              {packLines.map((l) => (
                <Field key={l.item_id} label={`${l.item_name} used (${l.unit})${l.per_pack ? ', one per packet' : ''}`}>
                  <input type="number" min="0" step="0.001" value={packVal(l)} onChange={(e) => setPack({ ...pack, [l.item_id]: e.target.value })} />
                </Field>
              ))}
            </div>
          )}
          <div><button className="primary" disabled={busy || out.good === ''} onClick={complete}>Complete run</button></div>
        </div>
      )}

      {r.status === 'COMPLETED' && (
        <>
          <h3>Yield</h3>
          <Gauge planned={r.expected_output} actual={r.good_output} pct={r.yield_variance_pct} flagged={r.yield_flagged} unit="packets" />
          <p className="muted">Damaged pouches written off: {num(r.scrap_units)}.</p>
        </>
      )}

      <h3>Cost</h3>
      <div className="row" style={{ alignItems: 'flex-start' }}>
        <table style={{ maxWidth: 380 }}>
          <tbody>
            <tr><td>Raw material and packaging</td><td className="num">{money(r.material_cost)}</td></tr>
            <tr><td>Labour</td><td className="num">{money(r.labour_cost)}</td></tr>
            <tr><td>Power and gas</td><td className="num">{money(r.power_cost)}</td></tr>
            <tr><td>Other</td><td className="num">{money(r.other_cost)}</td></tr>
            <tr className="total"><td>Total</td><td className="num">{money(r.total_cost)}</td></tr>
            {r.cost_per_packet !== null && <tr className="total"><td>Cost per good packet</td><td className="num">{money(r.cost_per_packet)}</td></tr>}
            {r.margin_per_packet !== undefined && <tr><td>Margin against {money(r.selling_price)}</td><td className="num">{money(r.margin_per_packet)} ({num(r.margin_pct, 1)}%)</td></tr>}
          </tbody>
        </table>
        {canWork && oh && (
          <div className="panel stack" style={{ maxWidth: 360 }}>
            <strong>Overheads for this run</strong>
            <Field label="Labour"><input type="number" min="0" step="0.01" value={oh.labour} onChange={(e) => setOh({ ...oh, labour: e.target.value })} /></Field>
            <Field label="Power and gas"><input type="number" min="0" step="0.01" value={oh.power} onChange={(e) => setOh({ ...oh, power: e.target.value })} /></Field>
            <Field label="Other"><input type="number" min="0" step="0.01" value={oh.other} onChange={(e) => setOh({ ...oh, other: e.target.value })} /></Field>
            <div><button onClick={saveOverheads}>Save overheads</button></div>
            <small className="muted">Overheads are shared across the good packets of this run. Changes are logged.</small>
          </div>
        )}
      </div>
      {r.status === 'COMPLETED' && <p className="muted">Finished goods are valued at the cost known when the run was completed. Overheads added later update this run's cost per packet in the reports.</p>}

      <h3>Stock movements from this run</h3>
      <div className="panel flush">
        <Table
          empty="No movements yet."
          columns={[{ label: 'Item', key: 'item_name' }, { label: 'Movement', key: 'movement_type' }, { label: 'In', num: true, render: (l) => (Number(l.qty_in) ? num(l.qty_in) : '') },
            { label: 'Out', num: true, render: (l) => (Number(l.qty_out) ? num(l.qty_out) : '') }, { label: 'Balance after', num: true, render: (l) => num(l.balance_after) }, { label: 'Value', num: true, render: (l) => money(l.value_amount) }]}
          rows={r.ledger}
        />
      </div>
    </div>
  );
}

// ================================================================ purchases
export function Purchases() {
  const toast = useToast();
  const list = useAsync(() => api.get('/purchases'), []);
  const suppliers = useAsync(() => api.get('/masters/suppliers'), []);
  const items = useAsync(() => api.get('/masters/items'), []);
  const mats = useMemo(() => (items.data || []).filter((i) => i.item_type !== 'FINISHED'), [items.data]);
  const blank = { itemId: '', qty: '', unit: '', rate: '', gstRate: '0' };
  const [f, setF] = useState({ supplierId: '', invoice: '', date: today() });
  const [lines, setLines] = useState([blank]);
  const [busy, setBusy] = useState(false);

  const setLine = (i, patch) => setLines(lines.map((l, k) => {
    if (k !== i) return l;
    const next = { ...l, ...patch };
    if (patch.itemId !== undefined) next.unit = mats.find((m) => String(m.id) === String(patch.itemId))?.base_unit || '';
    return next;
  }));
  const unitsFor = (l) => UNITS[mats.find((m) => String(m.id) === String(l.itemId))?.base_unit] || [];
  const amount = (l) => Number(l.qty || 0) * Number(l.rate || 0);
  const valid = f.supplierId && lines.every((l) => l.itemId && Number(l.qty) > 0 && l.rate !== '');

  async function save() {
    setBusy(true);
    try {
      const r = await api.post('/purchases', {
        supplierId: Number(f.supplierId), supplierInvoiceNo: f.invoice || null, purchaseDate: f.date,
        lines: lines.map((l) => ({ itemId: Number(l.itemId), qty: Number(l.qty), unit: l.unit, rate: Number(l.rate), gstRate: Number(l.gstRate || 0) })),
      });
      toast(`${r.purchase_no} recorded. Stock updated.`);
      setLines([blank]); setF({ ...f, invoice: '' }); list.reload();
    } catch (e) { toast(e.message, true); } finally { setBusy(false); }
  }

  return (
    <>
      <div className="page-head"><h1>Purchases</h1></div>
      <div className="panel stack">
        <h3 style={{ margin: 0 }}>Record a purchase</h3>
        <div className="row">
          <Field label="Supplier"><select value={f.supplierId} onChange={(e) => setF({ ...f, supplierId: e.target.value })}><option value="">Choose</option>{(suppliers.data || []).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select></Field>
          <Field label="Supplier invoice no."><input value={f.invoice} onChange={(e) => setF({ ...f, invoice: e.target.value })} /></Field>
          <Field label="Date"><input type="date" value={f.date} onChange={(e) => setF({ ...f, date: e.target.value })} /></Field>
        </div>
        <div className="scroll">
          <table>
            <thead><tr><th>Item</th><th className="num">Quantity</th><th>Unit</th><th className="num">Rate per unit</th><th className="num">GST %</th><th className="num">Amount</th><th /></tr></thead>
            <tbody>
              {lines.map((l, i) => (
                <tr key={i}>
                  <td><select value={l.itemId} onChange={(e) => setLine(i, { itemId: e.target.value })}><option value="">Choose item</option>{mats.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}</select></td>
                  <td className="num"><input type="number" min="0" step="0.001" style={{ width: 100 }} value={l.qty} onChange={(e) => setLine(i, { qty: e.target.value })} /></td>
                  <td><select value={l.unit} onChange={(e) => setLine(i, { unit: e.target.value })}>{unitsFor(l).map((u) => <option key={u}>{u}</option>)}</select></td>
                  <td className="num"><input type="number" min="0" step="0.01" style={{ width: 100 }} value={l.rate} onChange={(e) => setLine(i, { rate: e.target.value })} /></td>
                  <td className="num"><input type="number" min="0" step="0.5" style={{ width: 70 }} value={l.gstRate} onChange={(e) => setLine(i, { gstRate: e.target.value })} /></td>
                  <td className="num">{money(amount(l))}</td>
                  <td>{lines.length > 1 && <button className="quiet" onClick={() => setLines(lines.filter((_, k) => k !== i))}>Remove</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div className="actions" style={{ margin: 0 }}>
          <button onClick={() => setLines([...lines, blank])}>Add another item</button>
          <button className="primary" disabled={!valid || busy} onClick={save}>Save purchase</button>
        </div>
      </div>
      <h2>Recent purchases</h2>
      <div className="panel flush">
        <Table
          empty="No purchases yet."
          columns={[{ label: 'No.', key: 'purchase_no' }, { label: 'Date', render: (r) => day(r.purchase_date) }, { label: 'Supplier', key: 'supplier_name' },
            { label: 'Supplier invoice', key: 'supplier_invoice_no' }, { label: 'Total', num: true, render: (r) => money(r.total) }]}
          rows={list.data || []}
        />
      </div>
    </>
  );
}

// ================================================================ stock
export function Stock() {
  const toast = useToast();
  const [tab, setTab] = useState('balances');
  const bal = useAsync(() => api.get('/stock/balances'), []);
  const [led, setLed] = useState({ itemId: '', from: monthStart(), to: today() });
  const [table, setTable] = useState(null);
  const [adj, setAdj] = useState({ itemId: '', qty: '', reason: '' });

  const loadLedger = () => {
    const q = new URLSearchParams({ from: led.from, to: led.to, ...(led.itemId ? { itemId: led.itemId } : {}) });
    api.get('/reports/stock-ledger?' + q).then(setTable).catch((e) => toast(e.message, true));
  };
  useEffect(() => { if (tab === 'ledger') loadLedger(); /* eslint-disable-next-line */ }, [tab]);

  async function adjust() {
    try {
      const r = await api.post('/stock/adjust', { itemId: Number(adj.itemId), qty: Number(adj.qty), reason: adj.reason });
      toast(`Adjusted. New balance ${num(r.balance)}`);
      setAdj({ itemId: '', qty: '', reason: '' }); bal.reload();
    } catch (e) { toast(e.message, true); }
  }

  return (
    <>
      <div className="page-head"><h1>Stock</h1></div>
      <Tabs tabs={[['balances', 'Current balances'], ['ledger', 'Stock ledger'], ['adjust', 'Adjust']]} value={tab} onChange={setTab} />
      {tab === 'balances' && (
        <>
          <Loading state={bal} />
          <div className="panel flush">
            <Table
              columns={[
                { label: 'Item', key: 'name' }, { label: 'Type', key: 'item_type' },
                { label: 'On hand', num: true, render: (r) => `${num(r.qty)} ${r.base_unit}` },
                { label: 'Avg cost', num: true, render: (r) => money(r.avg_rate) }, { label: 'Value', num: true, render: (r) => money(r.value) },
                { label: '', render: (r) => r.low_stock && <Badge tone="bad">Below reorder level ({num(r.reorder_level)})</Badge> },
              ]}
              rows={bal.data || []}
            />
          </div>
        </>
      )}
      {tab === 'ledger' && (
        <div className="stack">
          <div className="row" style={{ alignItems: 'flex-end' }}>
            <Field label="Item"><select value={led.itemId} onChange={(e) => setLed({ ...led, itemId: e.target.value })}><option value="">All items</option>{(bal.data || []).map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select></Field>
            <Field label="From"><input type="date" value={led.from} onChange={(e) => setLed({ ...led, from: e.target.value })} /></Field>
            <Field label="To"><input type="date" value={led.to} onChange={(e) => setLed({ ...led, to: e.target.value })} /></Field>
            <div className="shrink"><button className="primary" onClick={loadLedger}>Show</button></div>
          </div>
          <p className="muted">Every movement with the document it came from. Balances are the sum of this ledger.</p>
          <ReportGrid table={table} />
        </div>
      )}
      {tab === 'adjust' && (
        <div className="panel stack" style={{ maxWidth: 560 }}>
          <p className="muted">For stock-count differences and spoilage. Use a minus sign to remove stock. A reason is required and is kept in the audit trail.</p>
          <Field label="Item"><select value={adj.itemId} onChange={(e) => setAdj({ ...adj, itemId: e.target.value })}><option value="">Choose</option>{(bal.data || []).map((i) => <option key={i.id} value={i.id}>{i.name} ({num(i.qty)} {i.base_unit})</option>)}</select></Field>
          <Field label="Quantity change (+ or -)"><input type="number" step="0.001" value={adj.qty} onChange={(e) => setAdj({ ...adj, qty: e.target.value })} /></Field>
          <Field label="Reason"><input value={adj.reason} onChange={(e) => setAdj({ ...adj, reason: e.target.value })} /></Field>
          <div><button className="primary" disabled={!adj.itemId || !adj.qty || !adj.reason.trim()} onClick={adjust}>Post adjustment</button></div>
        </div>
      )}
    </>
  );
}
