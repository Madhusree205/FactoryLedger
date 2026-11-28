import React, { useEffect, useMemo, useState } from 'react';
import { api, cached, isOffline, pendingOrders, queueOrder, syncPending, uuid } from '../api.js';
import { Field, Loading, StatusBadge, money, num, useAsync, useToast } from '../ui.jsx';

function usePending() {
  const [list, setList] = useState(pendingOrders());
  useEffect(() => {
    const h = () => setList(pendingOrders());
    window.addEventListener('pending-changed', h);
    return () => window.removeEventListener('pending-changed', h);
  }, []);
  return list;
}

function PendingBanner() {
  const pending = usePending();
  const toast = useToast();
  if (pending.length === 0) return null;
  return (
    <div className="notice warn">
      {pending.length} order{pending.length > 1 ? 's are' : ' is'} saved on this phone and will be sent when you are online.{' '}
      <button className="quiet" onClick={() => syncPending().then((n) => toast(n ? `${n} sent` : 'Still offline'))}>Try now</button>
    </div>
  );
}

export function NewOrder() {
  const toast = useToast();
  const [customers, setCustomers] = useState([]);
  const [items, setItems] = useState([]);
  const [customerId, setCustomerId] = useState('');
  const [prices, setPrices] = useState({});
  const [qty, setQty] = useState({});
  const [notes, setNotes] = useState('');
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    cached('customers', () => api.get('/masters/customers')).then(setCustomers).catch((e) => setError(e.message));
    cached('items-fg', () => api.get('/masters/items?type=FINISHED')).then(setItems).catch((e) => setError(e.message));
  }, []);

  useEffect(() => {
    setPrices({});
    if (!customerId) return;
    cached('prices-' + customerId, () => api.get('/masters/customer-prices/' + customerId))
      .then((rows) => setPrices(Object.fromEntries(rows.map((r) => [r.item_id, r.price])))).catch(() => {});
  }, [customerId]);

  const priceOf = (it) => Number(prices[it.id] ?? it.selling_price);
  const lines = useMemo(() => items.filter((i) => Number(qty[i.id]) > 0), [items, qty]);
  const total = lines.reduce((s, i) => s + Number(qty[i.id]) * priceOf(i), 0);
  const set = (id, v) => setQty((q) => ({ ...q, [id]: Math.max(0, Math.floor(Number(v) || 0)) }));

  async function submit() {
    setBusy(true); setError('');
    const order = { clientUuid: uuid(), customerId: Number(customerId), notes: notes || null, lines: lines.map((i) => ({ itemId: i.id, qty: Number(qty[i.id]) })) };
    const customerName = customers.find((c) => c.id === Number(customerId))?.name;
    try {
      const r = await api.post('/orders', order);
      setDone({ ref: r.order_no, customerName, total, saved: false });
    } catch (e) {
      if (isOffline(e)) { queueOrder(order); setDone({ ref: null, customerName, total, saved: true }); }
      else setError(e.message);
    } finally { setBusy(false); }
  }

  if (done) {
    return (
      <div className="stack">
        <PendingBanner />
        <div className={'notice ' + (done.saved ? 'warn' : 'ok')}>
          <strong>{done.saved ? 'Saved on this phone' : `Order ${done.ref} sent`}</strong>
          <p>{done.customerName}, {money(done.total)} before tax. {done.saved ? 'It will go to the factory as soon as you have network.' : 'The factory can see it now.'}</p>
        </div>
        <button className="primary big" onClick={() => { setDone(null); setQty({}); setCustomerId(''); setNotes(''); }}>Take another order</button>
      </div>
    );
  }

  const ready = customerId && lines.length > 0;
  return (
    <div>
      <h1>New order</h1>
      <PendingBanner />
      {error && <div className="notice bad" role="alert">{error}</div>}
      <Field label="Customer">
        <select value={customerId} onChange={(e) => setCustomerId(e.target.value)}>
          <option value="">Choose customer</option>
          {customers.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
      </Field>
      <div>
        {items.map((i) => (
          <div className="product" key={i.id}>
            <div>
              <div className="name">{i.name}</div>
              <div className="muted">{money(priceOf(i))} per packet{i.packs_per_carton ? `, carton of ${i.packs_per_carton}` : ''}</div>
            </div>
            <div className="stepper">
              <button onClick={() => set(i.id, (qty[i.id] || 0) - 1)} aria-label={`Fewer ${i.name}`}>-</button>
              <input type="number" inputMode="numeric" min="0" value={qty[i.id] || ''} placeholder="0" onChange={(e) => set(i.id, e.target.value)} aria-label={`Quantity of ${i.name}`} />
              <button onClick={() => set(i.id, (qty[i.id] || 0) + 1)} aria-label={`More ${i.name}`}>+</button>
            </div>
            {i.packs_per_carton ? (
              <div style={{ gridColumn: '1 / -1' }}>
                <button className="quiet" onClick={() => set(i.id, (qty[i.id] || 0) + i.packs_per_carton)}>Add a carton (+{i.packs_per_carton})</button>
              </div>
            ) : null}
          </div>
        ))}
      </div>
      <Field label="Note for the factory (optional)"><input value={notes} onChange={(e) => setNotes(e.target.value)} /></Field>
      <div className="sticky-bar">
        <div className="inner">
          <div><div className="muted" style={{ color: '#c9ced6' }}>{lines.length} product{lines.length === 1 ? '' : 's'}, before tax</div><div className="total">{money(total)}</div></div>
          <button className="primary" disabled={!ready || busy} onClick={submit}>{busy ? 'Sending...' : 'Send order'}</button>
        </div>
      </div>
    </div>
  );
}

export function MyOrders() {
  const s = useAsync(() => cached('my-orders', () => api.get('/orders')), []);
  const pending = usePending();
  const [open, setOpen] = useState(null);
  const [detail, setDetail] = useState(null);

  async function toggle(id) {
    if (open === id) { setOpen(null); return; }
    setOpen(id); setDetail(null);
    try { setDetail(await api.get('/orders/' + id)); } catch (e) { setDetail({ error: e.message }); }
  }

  return (
    <div>
      <div className="phone-top"><h1>My orders</h1><button onClick={s.reload}>Refresh</button></div>
      <PendingBanner />
      {pending.map((o) => (
        <div className="panel" key={o.clientUuid} style={{ marginBottom: '.5rem' }}>
          <strong>Waiting to send</strong> <span className="badge warn">SAVED ON PHONE</span>
          <div className="muted">{o.lines.length} product line(s)</div>
        </div>
      ))}
      <Loading state={s} />
      {s.data && s.data.length === 0 && pending.length === 0 && <div className="empty">No orders yet.</div>}
      {s.data && s.data.map((o) => (
        <div className="panel" key={o.id} style={{ marginBottom: '.6rem' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', gap: '.5rem', cursor: 'pointer' }} onClick={() => toggle(o.id)}>
            <div><strong>{o.customer_name}</strong><div className="muted">{o.order_no}, {String(o.created_at).slice(0, 10)}</div></div>
            <div style={{ textAlign: 'right' }}><StatusBadge status={o.status} /><div>{money(o.order_value)}</div></div>
          </div>
          {open === o.id && (
            <div style={{ marginTop: '.6rem' }}>
              {!detail && <p className="muted">Loading...</p>}
              {detail?.error && <p className="notice bad">{detail.error}</p>}
              {detail?.lines && (
                <>
                  {detail.lines.map((l) => <div key={l.id} style={{ display: 'flex', justifyContent: 'space-between' }}><span>{l.item_name} x {num(l.qty)}</span><span>{money(l.amount)}</span></div>)}
                  {detail.status === 'REJECTED' && <div className="notice bad">Rejected: {detail.reject_reason}</div>}
                  {detail.invoice && <p className="muted">Invoice {detail.invoice.invoice_no}, {detail.invoice.dispatch_status === 'DISPATCHED' ? 'dispatched' : 'not dispatched yet'}</p>}
                </>
              )}
            </div>
          )}
        </div>
      ))}
    </div>
  );
}

export function MySales() {
  const s = useAsync(() => cached('my-sales', () => api.get('/orders/my-sales')), []);
  const total = (s.data || []).reduce((a, r) => a + Number(r.value), 0);
  return (
    <div>
      <h1>My customers</h1>
      <p className="muted">Order value per customer, before tax. Rejected and cancelled orders are left out.</p>
      <Loading state={s} />
      {s.data && s.data.length === 0 && <div className="empty">No sales yet.</div>}
      {s.data && s.data.length > 0 && (
        <div className="panel flush">
          <table>
            <thead><tr><th>Customer</th><th className="num">Orders</th><th className="num">Value</th></tr></thead>
            <tbody>
              {s.data.map((r) => <tr key={r.customer_name}><td>{r.customer_name}</td><td className="num">{r.orders}</td><td className="num">{money(r.value)}</td></tr>)}
              <tr className="total"><td>Total</td><td /><td className="num">{money(total)}</td></tr>
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
