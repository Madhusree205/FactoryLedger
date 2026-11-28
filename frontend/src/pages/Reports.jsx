import React, { useEffect, useState } from 'react';
import { api } from '../api.js';
import { Field, Loading, ReportGrid, Table, Tabs, day, monthStart, today, useAsync, useToast } from '../ui.jsx';

const REPORTS = [
  ['sales-register', 'Sales register', 'Every invoice in the period with GST split. Cancelled invoices are shown but left out of the total.'],
  ['customer-sales', 'Customer-wise sales', 'Posted invoices grouped by customer.'],
  ['product-sales', 'Product-wise sales', 'Quantity and value per product, with HSN.'],
  ['gst-summary', 'GST summary (GSTR-1 and 3B)', 'Outward supplies by B2B and B2C and by rate, with the GSTR-3B 3.1(a) totals.'],
  ['purchase-register', 'Purchase register', 'Every purchased line with supplier, rate and GST.'],
  ['stock-summary', 'Stock summary', 'Opening + receipts - issues +/- adjustments = closing, per item.'],
  ['stock-ledger', 'Stock ledger', 'Every movement with its source document and running balance.'],
  ['production', 'Production: planned vs actual', 'Consumption, yield and wastage per run, with variance flags.'],
  ['cost-per-packet', 'Cost per packet', 'Materials at weighted-average cost plus overheads, with margin against selling price.'],
  ['collections', 'Payments and collections', 'Receipts in the period.'],
  ['outstanding', 'Outstanding receivables', 'Invoiced less received, per customer, as on the end date.'],
  ['ageing', 'Receivables ageing', 'Unpaid invoice balances by age, as on the end date.'],
];
const PRODUCTION_ALLOWED = ['stock-summary', 'stock-ledger', 'production', 'cost-per-packet'];

export default function Reports({ role }) {
  const [tab, setTab] = useState('reports');
  const canAudit = role !== 'PRODUCTION';
  return (
    <>
      <div className="page-head"><h1>Reports</h1></div>
      <Tabs tabs={[['reports', 'Monthly reports'], ...(canAudit ? [['audit', 'Audit trail']] : [])]} value={tab} onChange={setTab} />
      {tab === 'reports' ? <ReportRunner role={role} /> : <Audit />}
    </>
  );
}

function ReportRunner({ role }) {
  const toast = useToast();
  const list = role === 'PRODUCTION' ? REPORTS.filter((r) => PRODUCTION_ALLOWED.includes(r[0])) : REPORTS;
  const [name, setName] = useState(list[0][0]);
  const [from, setFrom] = useState(monthStart());
  const [to, setTo] = useState(today());
  const [itemId, setItemId] = useState('');
  const [type, setType] = useState('');
  const [table, setTable] = useState(null);
  const [busy, setBusy] = useState(false);
  const items = useAsync(() => api.get('/masters/items'), []);
  const meta = list.find((r) => r[0] === name);

  const query = (format) => new URLSearchParams({ from, to, format, ...(name === 'stock-ledger' && itemId ? { itemId } : {}), ...(name === 'stock-summary' && type ? { type } : {}) });
  async function run() {
    setBusy(true);
    try { setTable(await api.get(`/reports/${name}?${query('json')}`)); } catch (e) { toast(e.message, true); setTable(null); } finally { setBusy(false); }
  }
  const exportAs = (format) => api.download(`/reports/${name}?${query(format)}`, `${name}_${from}_${to}.${format}`).catch((e) => toast(e.message, true));
  useEffect(() => { setTable(null); }, [name]);

  return (
    <div className="stack">
      <div className="panel stack">
        <div className="row">
          <Field label="Report"><select value={name} onChange={(e) => setName(e.target.value)}>{list.map(([k, label]) => <option key={k} value={k}>{label}</option>)}</select></Field>
          <Field label="From"><input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></Field>
          <Field label="To"><input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></Field>
          {name === 'stock-ledger' && <Field label="Item"><select value={itemId} onChange={(e) => setItemId(e.target.value)}><option value="">All items</option>{(items.data || []).map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select></Field>}
          {name === 'stock-summary' && <Field label="Type"><select value={type} onChange={(e) => setType(e.target.value)}><option value="">All</option><option value="RAW">Raw materials</option><option value="PACKAGING">Packaging</option><option value="FINISHED">Finished goods</option></select></Field>}
        </div>
        <p className="muted" style={{ margin: 0 }}>{meta[2]}</p>
        <div className="actions" style={{ margin: 0 }}>
          <button className="primary" onClick={run} disabled={busy}>{busy ? 'Loading...' : 'Show report'}</button>
          <button onClick={() => exportAs('csv')}>Export CSV</button>
          <button onClick={() => exportAs('xlsx')}>Export Excel</button>
          <button onClick={() => exportAs('pdf')}>Export PDF</button>
        </div>
      </div>
      <ReportGrid table={table} />
    </div>
  );
}

function Audit() {
  const [entity, setEntity] = useState('');
  const s = useAsync(() => api.get('/admin/audit?limit=200' + (entity ? '&entityType=' + entity : '')), [entity]);
  return (
    <div className="stack">
      <div className="row" style={{ alignItems: 'flex-end' }}>
        <Field label="Document type">
          <select value={entity} onChange={(e) => setEntity(e.target.value)}>
            <option value="">Everything</option><option value="INVOICE">Invoices</option><option value="ORDER">Orders</option><option value="PRODUCTION_RUN">Production runs</option>
            <option value="PURCHASE">Purchases</option><option value="PAYMENT">Payments</option><option value="BOM">Recipes</option><option value="ADJUSTMENT">Stock adjustments</option>
          </select>
        </Field>
        <div className="shrink"><button onClick={s.reload}>Refresh</button></div>
      </div>
      <Loading state={s} />
      <div className="panel flush">
        <Table
          empty="Nothing recorded yet."
          columns={[{ label: 'When', render: (r) => String(r.created_at).slice(0, 19).replace('T', ' ') }, { label: 'Who', key: 'username' }, { label: 'Document', render: (r) => `${r.entity_type} ${r.entity_id ?? ''}` },
            { label: 'Action', key: 'action' }, { label: 'Details', key: 'details' }]}
          rows={s.data || []}
        />
      </div>
    </div>
  );
}
