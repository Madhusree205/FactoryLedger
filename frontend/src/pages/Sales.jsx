import React, { useEffect, useState } from 'react';
import { api } from '../api.js';
import { Field, Loading, Modal, StatusBadge, StockBar, Table, Tabs, day, money, num, today, useAsync, useToast } from '../ui.jsx';

// ---------------------------------------------------------------- invoice view (shared)
export function InvoiceView({ invoiceId, canAct, onChanged }) {
  const toast = useToast();
  const s = useAsync(() => api.get('/invoices/' + invoiceId), [invoiceId]);
  const [shortages, setShortages] = useState(null);
  const [cancelling, setCancelling] = useState(false);
  const [reason, setReason] = useState('');
  const inv = s.data;

  async function act(fn, okMsg) {
    try { await fn(); toast(okMsg); setShortages(null); await s.reload(); onChanged && onChanged(); return true; }
    catch (e) {
      if (e.details?.shortages) setShortages(e.details.shortages);
      toast(e.message, true);
      return false;
    }
  }

  if (!inv) return <Loading state={s} />;
  const inter = inv.inter_state === true || inv.inter_state === 1;
  const message = `Hello ${inv.customer_name}, your invoice ${inv.invoice_no} dated ${day(inv.invoice_date)} for ${money(inv.total)} is ready. Thank you.`;
  const phone = (inv.customer_phone || '').replace(/\D/g, '');
  const whatsapp = `https://wa.me/${phone.length === 10 ? '91' + phone : phone}?text=${encodeURIComponent(message)}`;
  const mail = `mailto:?subject=${encodeURIComponent('Tax invoice ' + inv.invoice_no)}&body=${encodeURIComponent(message)}`;
  const pdfName = inv.invoice_no.replace(/\//g, '-') + '.pdf';

  return (
    <div className="stack">
      <div style={{ display: 'flex', gap: '.5rem', alignItems: 'center', flexWrap: 'wrap' }}>
        <h2 style={{ margin: 0 }}>{inv.invoice_no}</h2>
        <StatusBadge status={inv.status} />
        <StatusBadge status={inv.dispatch_status} />
      </div>
      <dl className="kv">
        <dt>Customer</dt><dd>{inv.customer_name}{inv.customer_gstin ? `, GSTIN ${inv.customer_gstin}` : ', unregistered'}</dd>
        <dt>Place of supply</dt><dd>{inv.place_of_supply} {inv.place_of_supply_name}, {inter ? 'inter-state: IGST' : 'intra-state: CGST and SGST'}</dd>
        <dt>Date</dt><dd>{day(inv.invoice_date)}</dd>
      </dl>
      {inv.credit_note && <div className="notice bad">Cancelled with credit note {inv.credit_note.cn_no}: {inv.credit_note.reason}</div>}

      <div className="panel flush">
        <Table
          columns={[
            { label: 'Product', key: 'item_name' }, { label: 'HSN', key: 'hsn_code' },
            { label: 'Qty', num: true, render: (l) => num(l.qty) }, { label: 'Rate', num: true, render: (l) => money(l.rate) },
            { label: 'Taxable', num: true, render: (l) => money(l.taxable) }, { label: 'GST', num: true, render: (l) => `${num(l.gst_rate, 2)}%` },
            ...(inter ? [{ label: 'IGST', num: true, render: (l) => money(l.igst) }]
              : [{ label: 'CGST', num: true, render: (l) => money(l.cgst) }, { label: 'SGST', num: true, render: (l) => money(l.sgst) }]),
            { label: 'Total', num: true, render: (l) => money(l.total) },
          ]}
          rows={inv.lines}
        />
      </div>
      <table style={{ maxWidth: 360, marginLeft: 'auto' }}>
        <tbody>
          <tr><td>Taxable value</td><td className="num">{money(inv.taxable_value)}</td></tr>
          {inter ? <tr><td>IGST</td><td className="num">{money(inv.igst)}</td></tr>
            : <><tr><td>CGST</td><td className="num">{money(inv.cgst)}</td></tr><tr><td>SGST</td><td className="num">{money(inv.sgst)}</td></tr></>}
          <tr className="total"><td>Invoice total</td><td className="num">{money(inv.total)}</td></tr>
          <tr><td>Received</td><td className="num">{money(inv.paid)}</td></tr>
          <tr className="total"><td>Balance</td><td className="num">{money(inv.balance)}</td></tr>
        </tbody>
      </table>

      {shortages && (
        <div className="notice bad" role="alert">
          <strong>Cannot dispatch: not enough finished goods.</strong>
          {shortages.map((x) => <div key={x.item_id}>{x.item_name}: need {num(x.qty)}, have {num(x.available)}, short by {num(x.shortage)}</div>)}
          <div className="muted">Record production first, or cancel this invoice with a credit note.</div>
        </div>
      )}

      <div className="actions">
        <button onClick={() => api.download(`/invoices/${inv.id}/pdf`, pdfName, true).catch((e) => toast(e.message, true))}>View PDF</button>
        <button onClick={() => api.download(`/invoices/${inv.id}/pdf`, pdfName).catch((e) => toast(e.message, true))}>Download PDF</button>
        <a className="btn" href={whatsapp} target="_blank" rel="noreferrer">Share on WhatsApp</a>
        <a className="btn" href={mail}>Email</a>
        {canAct && inv.status === 'POSTED' && inv.dispatch_status === 'PENDING' &&
          <button className="primary" onClick={() => act(() => api.post(`/invoices/${inv.id}/dispatch`), 'Dispatched. Finished-goods stock reduced.')}>Record dispatch</button>}
        {canAct && inv.status === 'POSTED' && <button className="danger" onClick={() => setCancelling(true)}>Cancel with credit note</button>}
      </div>
      <p className="muted">Download the PDF and attach it in WhatsApp or email. The links above carry the invoice summary.</p>

      {cancelling && (
        <div className="panel stack">
          <Field label="Reason for cancelling (kept in the audit trail)"><input value={reason} onChange={(e) => setReason(e.target.value)} autoFocus /></Field>
          <div className="actions" style={{ margin: 0 }}>
            <button className="danger" disabled={!reason.trim()} onClick={() => act(() => api.post(`/invoices/${inv.id}/cancel`, { reason }), 'Invoice cancelled; credit note issued').then((ok) => ok && setCancelling(false))}>Confirm cancellation</button>
            <button onClick={() => setCancelling(false)}>Keep invoice</button>
          </div>
        </div>
      )}

      {canAct && inv.status === 'POSTED' && Number(inv.balance) > 0 && <PayForm invoice={inv} onDone={() => { s.reload(); onChanged && onChanged(); }} />}
    </div>
  );
}

function PayForm({ invoice, customers, onDone }) {
  const toast = useToast();
  const [f, setF] = useState({ customerId: '', amount: invoice ? String(invoice.balance) : '', mode: 'UPI', reference: '', payDate: today() });
  const [busy, setBusy] = useState(false);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  async function save() {
    setBusy(true);
    try {
      const r = await api.post('/payments', { invoiceId: invoice?.id ?? null, customerId: invoice ? null : Number(f.customerId), amount: Number(f.amount), mode: f.mode, reference: f.reference || null, payDate: f.payDate });
      toast(`${r.receipt_no} recorded. Customer outstanding is now ${money(r.customer_outstanding)}`);
      setF({ ...f, amount: '', reference: '' });
      onDone();
    } catch (e) { toast(e.message, true); } finally { setBusy(false); }
  }
  return (
    <div className="panel stack">
      <h3 style={{ margin: 0 }}>{invoice ? 'Record payment against this invoice' : 'Record payment on account'}</h3>
      <div className="row">
        {!invoice && (
          <Field label="Customer">
            <select value={f.customerId} onChange={set('customerId')}><option value="">Choose</option>{(customers || []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select>
          </Field>
        )}
        <Field label="Amount"><input type="number" step="0.01" min="0" value={f.amount} onChange={set('amount')} /></Field>
        <Field label="Mode"><select value={f.mode} onChange={set('mode')}><option>UPI</option><option>CASH</option><option>BANK</option><option>CHEQUE</option></select></Field>
        <Field label="Reference"><input value={f.reference} onChange={set('reference')} /></Field>
        <Field label="Date"><input type="date" value={f.payDate} onChange={set('payDate')} /></Field>
      </div>
      <div><button className="primary" disabled={busy || !f.amount || (!invoice && !f.customerId)} onClick={save}>Record payment</button></div>
    </div>
  );
}

// ---------------------------------------------------------------- orders inbox
export function Orders() {
  const [status, setStatus] = useState('SUBMITTED');
  const list = useAsync(() => api.get('/orders' + (status ? '?status=' + status : '')), [status]);
  const [sel, setSel] = useState(null);
  return (
    <>
      <div className="page-head">
        <h1>Orders</h1>
        <div className="row shrink" style={{ alignItems: 'center' }}>
          <select value={status} onChange={(e) => { setStatus(e.target.value); setSel(null); }} aria-label="Filter by status">
            <option value="SUBMITTED">Waiting for approval</option><option value="APPROVED">Approved</option><option value="INVOICED">Invoiced</option>
            <option value="DISPATCHED">Dispatched</option><option value="REJECTED">Rejected</option><option value="">All</option>
          </select>
          <button onClick={list.reload}>Refresh</button>
        </div>
      </div>
      <div className="split">
        <div className="panel flush">
          <Loading state={list} />
          <Table
            empty="No orders in this view."
            selectedId={sel}
            onRow={(o) => setSel(o.id)}
            columns={[
              { label: 'Order', render: (o) => <><strong>{o.order_no}</strong><div className="muted">{o.customer_name}</div></> },
              { label: 'By', key: 'salesman_name' },
              { label: 'Value', num: true, render: (o) => money(o.order_value) },
              { label: '', render: (o) => <StatusBadge status={o.status} /> },
            ]}
            rows={list.data || []}
          />
        </div>
        <div>{sel ? <OrderDetail key={sel} id={sel} onChanged={list.reload} /> : <div className="panel empty">Choose an order to verify.</div>}</div>
      </div>
    </>
  );
}

function OrderDetail({ id, onChanged }) {
  const toast = useToast();
  const s = useAsync(() => api.get('/orders/' + id), [id]);
  const [edit, setEdit] = useState(null);       // {lineId: {qty, rate}} once the admin starts editing
  const [shortage, setShortage] = useState(null);
  const [rejecting, setRejecting] = useState(false);
  const [reason, setReason] = useState('');
  const o = s.data;

  useEffect(() => { setEdit(null); setShortage(null); }, [o?.status]);
  if (!o) return <Loading state={s} />;

  const editable = o.status === 'SUBMITTED' || o.status === 'APPROVED';
  const val = (l, k) => (edit && edit[l.id] ? edit[l.id][k] : l[k]);
  const change = (l, k, v) => setEdit({ ...(edit || Object.fromEntries(o.lines.map((x) => [x.id, { qty: x.qty, rate: x.rate }]))), [l.id]: { ...(edit?.[l.id] || { qty: l.qty, rate: l.rate }), [k]: v } });
  const payload = () => ({ lines: o.lines.map((l) => ({ itemId: l.item_id, qty: Number(val(l, 'qty')), rate: Number(val(l, 'rate')) })) });

  async function run(fn, okMsg) {
    try { await fn(); if (okMsg) toast(okMsg); await s.reload(); onChanged(); return true; }
    catch (e) { toast(e.message, true); return false; }
  }
  async function approve(allow) {
    try {
      if (edit) await api.put('/orders/' + id, payload());
      await api.post(`/orders/${id}/approve?allowShortage=${allow}`);
      toast(allow ? 'Approved as a backorder' : 'Order approved');
      setShortage(null); await s.reload(); onChanged();
    } catch (e) {
      if (e.status === 409 && e.details?.shortages) { setShortage(e.details.shortages); await s.reload(); }
      else toast(e.message, true);
    }
  }
  async function reduceToAvailable() {
    const lines = o.lines.map((l) => {
      const sh = shortage.find((x) => x.item_id === l.item_id);
      return { itemId: l.item_id, qty: sh ? Math.max(0, Number(sh.available)) : Number(l.qty), rate: Number(l.rate) };
    }).filter((l) => l.qty > 0);
    if (lines.length === 0) { toast('Nothing is in stock for this order. Reject it or approve it as a backorder.', true); return; }
    try {
      await api.put('/orders/' + id, { lines });
      await api.post(`/orders/${id}/approve?allowShortage=false`);
      toast('Quantity reduced to available stock and approved');
      setShortage(null); setEdit(null); await s.reload(); onChanged();
    } catch (e) { toast(e.message, true); }
  }

  const total = o.lines.reduce((a, l) => a + Number(val(l, 'qty')) * Number(val(l, 'rate')), 0);
  const inter = o.inter_state;
  return (
    <div className="panel stack">
      <div style={{ display: 'flex', gap: '.5rem', alignItems: 'center', flexWrap: 'wrap' }}>
        <h2 style={{ margin: 0 }}>{o.order_no}</h2><StatusBadge status={o.status} />
      </div>
      <dl className="kv">
        <dt>Customer</dt><dd>{o.customer_name} ({o.customer_type.toLowerCase()}){o.gstin ? `, GSTIN ${o.gstin}` : ', unregistered'}</dd>
        <dt>Taken by</dt><dd>{o.salesman_name}, {String(o.created_at).slice(0, 16).replace('T', ' ')}</dd>
        <dt>Tax on invoice</dt><dd>{inter ? 'Inter-state sale: IGST' : 'Within Tamil Nadu: CGST and SGST'}</dd>
        {o.notes && <><dt>Note</dt><dd>{o.notes}</dd></>}
      </dl>

      <div className="panel flush">
        <div className="scroll">
          <table>
            <thead><tr><th>Product</th><th className="num">Qty</th><th className="num">Rate</th><th className="num">Amount</th><th>Stock check</th></tr></thead>
            <tbody>
              {o.lines.map((l) => (
                <tr key={l.id}>
                  <td>{l.item_name}</td>
                  <td className="num">{editable ? <input type="number" style={{ width: 90 }} min="1" value={val(l, 'qty')} onChange={(e) => change(l, 'qty', e.target.value)} /> : num(l.qty)}</td>
                  <td className="num">{editable ? <input type="number" style={{ width: 90 }} min="0" step="0.01" value={val(l, 'rate')} onChange={(e) => change(l, 'rate', e.target.value)} /> : money(l.rate)}</td>
                  <td className="num">{money(Number(val(l, 'qty')) * Number(val(l, 'rate')))}</td>
                  <td>{editable && <StockBar need={val(l, 'qty')} have={l.available} unit={l.unit} />}</td>
                </tr>
              ))}
              <tr className="total"><td>Total before tax</td><td /><td /><td className="num">{money(total)}</td><td /></tr>
            </tbody>
          </table>
        </div>
      </div>

      {editable && !shortage && o.shortages.length > 0 && !edit && (
        <div className="notice warn">Finished-goods stock does not cover this order. Approving will ask you how to handle it.</div>
      )}

      {shortage && (
        <div className="notice bad" role="alert">
          <strong>Stock is short.</strong>
          {shortage.map((x) => <div key={x.item_id}>{x.item_name}: ordered {num(x.required)}, available {num(x.available)}, <strong>short by {num(x.shortage)}</strong></div>)}
          <div className="actions" style={{ marginBottom: 0 }}>
            <button className="primary" onClick={reduceToAvailable}>Reduce to what is in stock</button>
            <button onClick={() => approve(true)}>Approve as backorder</button>
            <button className="danger" onClick={() => setRejecting(true)}>Reject</button>
          </div>
          <p className="muted" style={{ marginBottom: 0 }}>A backorder can be invoiced, but it cannot be dispatched until production covers it.</p>
        </div>
      )}

      {o.status === 'REJECTED' && <div className="notice bad">Rejected: {o.reject_reason}</div>}

      <div className="actions" style={{ margin: 0 }}>
        {edit && <button onClick={() => run(() => api.put('/orders/' + id, payload()), 'Changes saved').then((ok) => ok && setEdit(null))}>Save changes</button>}
        {o.status === 'SUBMITTED' && !shortage && <button className="primary" onClick={() => approve(false)}>Approve</button>}
        {o.status === 'APPROVED' && <button className="primary" onClick={() => run(() => api.post(`/orders/${id}/invoice`), 'GST invoice raised')}>Raise GST invoice</button>}
        {(o.status === 'SUBMITTED' || o.status === 'APPROVED') && !shortage && <button className="danger" onClick={() => setRejecting(true)}>Reject</button>}
      </div>

      {rejecting && (
        <div className="panel stack">
          <Field label="Reason (the salesman will see this)"><input value={reason} onChange={(e) => setReason(e.target.value)} autoFocus /></Field>
          <div className="actions" style={{ margin: 0 }}>
            <button className="danger" disabled={!reason.trim()} onClick={() => run(() => api.post(`/orders/${id}/reject`, { reason }), 'Order rejected').then(() => { setRejecting(false); setShortage(null); })}>Confirm rejection</button>
            <button onClick={() => setRejecting(false)}>Cancel</button>
          </div>
        </div>
      )}

      {o.invoice && (
        <>
          <hr style={{ border: 0, borderTop: '1px solid var(--line)', width: '100%' }} />
          <InvoiceView invoiceId={o.invoice.id} canAct onChanged={() => { s.reload(); onChanged(); }} />
        </>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- invoices list
export function Invoices({ role }) {
  const s = useAsync(() => api.get('/invoices'), []);
  const [sel, setSel] = useState(null);
  return (
    <>
      <div className="page-head"><h1>Invoices</h1><button onClick={s.reload}>Refresh</button></div>
      <Loading state={s} />
      <div className="panel flush">
        <Table
          empty="No invoices yet."
          onRow={(r) => setSel(r.id)}
          columns={[
            { label: 'Invoice', key: 'invoice_no' }, { label: 'Date', render: (r) => day(r.invoice_date) }, { label: 'Customer', key: 'customer_name' },
            { label: 'Total', num: true, render: (r) => money(r.total) }, { label: 'Received', num: true, render: (r) => money(r.paid) },
            { label: 'Status', render: (r) => <StatusBadge status={r.status} /> }, { label: 'Dispatch', render: (r) => <StatusBadge status={r.dispatch_status} /> },
          ]}
          rows={s.data || []}
        />
      </div>
      {sel && <Modal title="Invoice" onClose={() => setSel(null)}><InvoiceView invoiceId={sel} canAct={role === 'ADMIN'} onChanged={s.reload} /></Modal>}
    </>
  );
}

// ---------------------------------------------------------------- payments
export function Payments({ role }) {
  const [tab, setTab] = useState('outstanding');
  const out = useAsync(() => api.get('/payments/outstanding'), []);
  const pays = useAsync(() => api.get('/payments'), []);
  const customers = useAsync(() => (role === 'ADMIN' ? api.get('/masters/customers') : Promise.resolve([])), [role]);
  const refresh = () => { out.reload(); pays.reload(); };
  return (
    <>
      <div className="page-head"><h1>Payments</h1></div>
      <Tabs tabs={[['outstanding', 'Outstanding by customer'], ['received', 'Payments received']]} value={tab} onChange={setTab} />
      {tab === 'outstanding' && (
        <>
          <Loading state={out} />
          <div className="panel flush">
            <Table
              columns={[{ label: 'Customer', key: 'name' }, { label: 'Invoiced', num: true, render: (r) => money(r.invoiced) },
                { label: 'Received', num: true, render: (r) => money(r.paid) }, { label: 'Outstanding', num: true, render: (r) => <strong>{money(r.outstanding)}</strong> }]}
              rows={out.data || []}
            />
          </div>
          <p className="muted">Open the Reports page for the ageing breakdown.</p>
          {role === 'ADMIN' && <PayForm customers={customers.data} onDone={refresh} />}
        </>
      )}
      {tab === 'received' && (
        <div className="panel flush">
          <Loading state={pays} />
          <Table
            empty="No payments yet."
            columns={[{ label: 'Receipt', key: 'receipt_no' }, { label: 'Date', render: (r) => day(r.pay_date) }, { label: 'Customer', key: 'customer_name' },
              { label: 'Invoice', key: 'invoice_no' }, { label: 'Mode', key: 'mode' }, { label: 'Reference', key: 'reference' }, { label: 'Amount', num: true, render: (r) => money(r.amount) }]}
            rows={pays.data || []}
          />
        </div>
      )}
    </>
  );
}
