import React from 'react';
import { api } from '../api.js';
import { Badge, Gauge, Loading, Table, money, num, useAsync, day } from '../ui.jsx';

export default function Dashboard() {
  const s = useAsync(() => api.get('/dashboard'), []);
  const d = s.data;
  const ordersToday = d ? d.orders_today.reduce((a, r) => a + Number(r.n), 0) : 0;
  return (
    <>
      <div className="page-head"><h1>Today</h1><button onClick={s.reload}>Refresh</button></div>
      <Loading state={s} />
      {d && (
        <>
          <div className="figures">
            <div><span>Orders today</span><strong>{ordersToday}</strong></div>
            <div><span>Waiting for approval</span><strong>{d.orders_pending_approval}</strong></div>
            <div><span>Invoiced today</span><strong>{money(d.invoiced_today)}</strong></div>
            <div><span>Outstanding dues</span><strong>{money(d.outstanding_total)}</strong></div>
          </div>

          <h2>Variance alerts</h2>
          {d.variance_alerts.length === 0 ? <div className="notice ok">Nothing is outside tolerance.</div> : (
            <div className="panel flush">
              <Table
                columns={[
                  { label: 'Run', render: (r) => `${r.run_no} (${day(r.run_date)})` },
                  { label: 'What', render: (r) => <>{r.what} <span className="muted">{r.kind}</span></> },
                  { label: 'Planned vs actual', render: (r) => <Gauge planned={r.planned} actual={r.actual} pct={r.variance_pct} flagged /> },
                ]}
                rows={d.variance_alerts.map((r, i) => ({ ...r, id: i }))}
              />
            </div>
          )}

          <h2>Cost per packet</h2>
          <div className="panel flush">
            <Table
              empty="No completed production run yet."
              columns={[
                { label: 'Product', key: 'product' }, { label: 'Latest run', key: 'run_no' },
                { label: 'Cost per packet', num: true, render: (r) => money(r.cost_per_packet) },
                { label: 'Selling price', num: true, render: (r) => money(r.selling_price) },
                { label: 'Margin', num: true, render: (r) => money(r.selling_price - r.cost_per_packet) },
              ]}
              rows={d.cost_per_packet.map((r, i) => ({ ...r, id: i }))}
            />
          </div>

          <h2>Stock levels</h2>
          <div className="panel flush">
            <Table
              columns={[
                { label: 'Item', key: 'name' }, { label: 'Type', key: 'item_type' },
                { label: 'On hand', num: true, render: (r) => `${num(r.qty)} ${r.base_unit}` },
                { label: 'Value', num: true, render: (r) => money(r.value) },
                { label: '', render: (r) => r.low_stock && <Badge tone="bad">Below reorder level</Badge> },
              ]}
              rows={d.stock}
            />
          </div>

          <h2>Who owes us</h2>
          <div className="panel flush">
            <Table
              empty="No dues."
              columns={[{ label: 'Customer', key: 'name' }, { label: 'Invoiced', num: true, render: (r) => money(r.invoiced) },
                { label: 'Received', num: true, render: (r) => money(r.paid) }, { label: 'Outstanding', num: true, render: (r) => money(r.outstanding) }]}
              rows={d.outstanding}
            />
          </div>
        </>
      )}
    </>
  );
}
