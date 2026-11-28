import React, { useEffect, useState } from 'react';
import { api } from '../api.js';
import { Badge, Field, Loading, Table, Tabs, money, num, useAsync, useToast } from '../ui.jsx';

const UNITS = { KG: ['KG', 'G'], L: ['L', 'ML'], PCS: ['PCS'], PACKET: ['PACKET', 'CARTON'] };

export default function Masters({ role }) {
  const admin = role === 'ADMIN';
  const [tab, setTab] = useState(admin ? 'customers' : 'items');
  const tabs = [...(admin ? [['customers', 'Customers']] : []), ['items', 'Items'], ['suppliers', 'Suppliers'], ['recipes', 'Recipes (BOM)']];
  return (
    <>
      <div className="page-head"><h1>{admin ? 'Masters' : 'Items and recipes'}</h1></div>
      <Tabs tabs={tabs} value={tab} onChange={setTab} />
      {tab === 'customers' && <Customers />}
      {tab === 'items' && <Items />}
      {tab === 'suppliers' && <Suppliers />}
      {tab === 'recipes' && <Recipes />}
    </>
  );
}

function useSave(after) {
  const toast = useToast();
  return async (fn, okMsg) => {
    try { await fn(); toast(okMsg); after(); return true; } catch (e) { toast(e.message, true); return false; }
  };
}

function Customers() {
  const list = useAsync(() => api.get('/masters/customers'), []);
  const states = useAsync(() => api.get('/masters/states'), []);
  const salesmen = useAsync(() => api.get('/masters/salesmen'), []);
  const items = useAsync(() => api.get('/masters/items?type=FINISHED'), []);
  const save = useSave(list.reload);
  const blank = { name: '', customerType: 'RETAILER', gstin: '', stateCode: '33', address: '', phone: '', salesmanId: '' };
  const [f, setF] = useState(blank);
  const [p, setP] = useState({ customerId: '', itemId: '', price: '' });
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  return (
    <div className="stack">
      <div className="panel flush">
        <Loading state={list} />
        <Table
          columns={[{ label: 'Name', key: 'name' }, { label: 'Type', key: 'customer_type' }, { label: 'GSTIN', render: (c) => c.gstin || <Badge>Unregistered</Badge> },
            { label: 'State', key: 'state_code' }, { label: 'Phone', key: 'phone' }, { label: 'Salesman', key: 'salesman_name' }]}
          rows={list.data || []}
        />
      </div>
      <div className="panel stack">
        <h3 style={{ margin: 0 }}>Add a customer</h3>
        <div className="row">
          <Field label="Name"><input value={f.name} onChange={set('name')} /></Field>
          <Field label="Type"><select value={f.customerType} onChange={set('customerType')}><option>RETAILER</option><option>DISTRIBUTOR</option></select></Field>
          <Field label="GSTIN (blank if unregistered)"><input value={f.gstin} onChange={set('gstin')} /></Field>
        </div>
        <div className="row">
          <Field label="State (place of supply)"><select value={f.stateCode} onChange={set('stateCode')}>{(states.data || []).map((s) => <option key={s.code} value={s.code}>{s.code} {s.name}</option>)}</select></Field>
          <Field label="Phone"><input value={f.phone} onChange={set('phone')} /></Field>
          <Field label="Salesman"><select value={f.salesmanId} onChange={set('salesmanId')}><option value="">Any</option>{(salesmen.data || []).map((s) => <option key={s.id} value={s.id}>{s.full_name}</option>)}</select></Field>
        </div>
        <Field label="Address"><input value={f.address} onChange={set('address')} /></Field>
        <div><button className="primary" disabled={!f.name.trim()} onClick={() => save(() => api.post('/masters/customers', { ...f, salesmanId: f.salesmanId ? Number(f.salesmanId) : null }), 'Customer added').then((ok) => ok && setF(blank))}>Add customer</button></div>
      </div>
      <div className="panel stack">
        <h3 style={{ margin: 0 }}>Customer-specific price</h3>
        <p className="muted" style={{ margin: 0 }}>Overrides the price list for one customer. The salesman never types a price.</p>
        <div className="row">
          <Field label="Customer"><select value={p.customerId} onChange={(e) => setP({ ...p, customerId: e.target.value })}><option value="">Choose</option>{(list.data || []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select></Field>
          <Field label="Product"><select value={p.itemId} onChange={(e) => setP({ ...p, itemId: e.target.value })}><option value="">Choose</option>{(items.data || []).map((i) => <option key={i.id} value={i.id}>{i.name} (list {money(i.selling_price)})</option>)}</select></Field>
          <Field label="Price"><input type="number" min="0" step="0.01" value={p.price} onChange={(e) => setP({ ...p, price: e.target.value })} /></Field>
        </div>
        <div><button disabled={!p.customerId || !p.itemId || p.price === ''} onClick={() => save(() => api.post('/masters/customer-prices', { customerId: Number(p.customerId), itemId: Number(p.itemId), price: Number(p.price) }), 'Price saved')}>Save price</button></div>
      </div>
    </div>
  );
}

function Items() {
  const list = useAsync(() => api.get('/masters/items'), []);
  const save = useSave(list.reload);
  const blank = { code: '', name: '', itemType: 'RAW', baseUnit: 'KG', packsPerCarton: '', hsnCode: '', gstRate: '0', sellingPrice: '', reorderLevel: '0', openingQty: '', openingRate: '' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const fg = f.itemType === 'FINISHED';
  const units = fg ? ['PACKET'] : ['KG', 'L', 'PCS'];
  return (
    <div className="stack">
      <div className="panel flush">
        <Loading state={list} />
        <Table
          columns={[{ label: 'Code', key: 'code' }, { label: 'Name', key: 'name' }, { label: 'Type', key: 'item_type' }, { label: 'Unit', key: 'base_unit' },
            { label: 'HSN', key: 'hsn_code' }, { label: 'GST', num: true, render: (i) => (i.item_type === 'FINISHED' ? `${num(i.gst_rate, 2)}%` : '') },
            { label: 'Price', num: true, render: (i) => (i.selling_price ? money(i.selling_price) : '') }, { label: 'Reorder at', num: true, render: (i) => num(i.reorder_level) }]}
          rows={list.data || []}
        />
      </div>
      <div className="panel stack">
        <h3 style={{ margin: 0 }}>Add an item</h3>
        <div className="row">
          <Field label="Code"><input value={f.code} onChange={set('code')} /></Field>
          <Field label="Name"><input value={f.name} onChange={set('name')} /></Field>
          <Field label="Type"><select value={f.itemType} onChange={(e) => setF({ ...f, itemType: e.target.value, baseUnit: e.target.value === 'FINISHED' ? 'PACKET' : 'KG' })}><option>RAW</option><option>PACKAGING</option><option>FINISHED</option></select></Field>
          <Field label="Stock unit"><select value={f.baseUnit} onChange={set('baseUnit')}>{units.map((u) => <option key={u}>{u}</option>)}</select></Field>
        </div>
        {fg && (
          <div className="row">
            <Field label="Selling price (before tax)"><input type="number" min="0" step="0.01" value={f.sellingPrice} onChange={set('sellingPrice')} /></Field>
            <Field label="GST %"><input type="number" min="0" step="0.5" value={f.gstRate} onChange={set('gstRate')} /></Field>
            <Field label="HSN code"><input value={f.hsnCode} onChange={set('hsnCode')} /></Field>
            <Field label="Packets per carton"><input type="number" min="1" value={f.packsPerCarton} onChange={set('packsPerCarton')} /></Field>
          </div>
        )}
        <div className="row">
          <Field label="Reorder level"><input type="number" min="0" step="0.001" value={f.reorderLevel} onChange={set('reorderLevel')} /></Field>
          <Field label="Opening quantity (optional)"><input type="number" min="0" step="0.001" value={f.openingQty} onChange={set('openingQty')} /></Field>
          <Field label="Opening rate per unit"><input type="number" min="0" step="0.01" value={f.openingRate} onChange={set('openingRate')} /></Field>
        </div>
        <div><button className="primary" disabled={!f.code.trim() || !f.name.trim() || (fg && f.sellingPrice === '')} onClick={() => save(() => api.post('/masters/items', {
          code: f.code, name: f.name, itemType: f.itemType, baseUnit: f.baseUnit, packsPerCarton: f.packsPerCarton ? Number(f.packsPerCarton) : null, hsnCode: f.hsnCode || null,
          gstRate: Number(f.gstRate || 0), sellingPrice: f.sellingPrice === '' ? null : Number(f.sellingPrice), reorderLevel: Number(f.reorderLevel || 0),
          openingQty: f.openingQty === '' ? null : Number(f.openingQty), openingRate: f.openingRate === '' ? null : Number(f.openingRate),
        }), 'Item added').then((ok) => ok && setF(blank))}>Add item</button></div>
      </div>
    </div>
  );
}

function Suppliers() {
  const list = useAsync(() => api.get('/masters/suppliers'), []);
  const save = useSave(list.reload);
  const blank = { name: '', gstin: '', phone: '', address: '' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  return (
    <div className="stack">
      <div className="panel flush">
        <Loading state={list} />
        <Table columns={[{ label: 'Name', key: 'name' }, { label: 'GSTIN', key: 'gstin' }, { label: 'Phone', key: 'phone' }, { label: 'Address', key: 'address' }]} rows={list.data || []} />
      </div>
      <div className="panel stack">
        <h3 style={{ margin: 0 }}>Add a supplier</h3>
        <div className="row">
          <Field label="Name"><input value={f.name} onChange={set('name')} /></Field>
          <Field label="GSTIN"><input value={f.gstin} onChange={set('gstin')} /></Field>
          <Field label="Phone"><input value={f.phone} onChange={set('phone')} /></Field>
        </div>
        <Field label="Address"><input value={f.address} onChange={set('address')} /></Field>
        <div><button className="primary" disabled={!f.name.trim()} onClick={() => save(() => api.post('/masters/suppliers', f), 'Supplier added').then((ok) => ok && setF(blank))}>Add supplier</button></div>
      </div>
    </div>
  );
}

function Recipes() {
  const boms = useAsync(() => api.get('/boms'), []);
  const items = useAsync(() => api.get('/masters/items'), []);
  const save = useSave(boms.reload);
  const products = (items.data || []).filter((i) => i.item_type === 'FINISHED');
  const mats = (items.data || []).filter((i) => i.item_type !== 'FINISHED');
  const [productId, setProductId] = useState('');
  const [yieldPackets, setYield] = useState('');
  const [lines, setLines] = useState([]);
  const [touched, setTouched] = useState(false);   // has the user started editing the lines?

  function pick(id) {
    setProductId(id);
    setTouched(false);
    const b = (boms.data || []).find((x) => String(x.product_id) === String(id));
    setYield(b ? String(b.yield_packets) : '');
    setLines(b ? b.lines.map((l) => ({ itemId: String(l.item_id), qty: String(l.qty), unit: l.unit, perPack: !!l.per_pack })) : [{ itemId: '', qty: '', unit: '', perPack: false }]);
  }
  // If the product was picked before the saved recipes arrived, load the saved recipe once they do (never over the user's edits).
  useEffect(() => { if (productId && !touched && boms.data) pick(productId); /* eslint-disable-next-line react-hooks/exhaustive-deps */ }, [boms.data]);
  const setLine = (i, patch) => { setTouched(true); setLines(lines.map((l, k) => {
    if (k !== i) return l;
    const n = { ...l, ...patch };
    if (patch.itemId !== undefined) n.unit = mats.find((m) => String(m.id) === String(patch.itemId))?.base_unit || '';
    return n;
  })); };
  const unitsFor = (l) => UNITS[mats.find((m) => String(m.id) === String(l.itemId))?.base_unit] || [];
  const valid = productId && Number(yieldPackets) > 0 && lines.length > 0 && lines.every((l) => l.itemId && Number(l.qty) > 0);

  return (
    <div className="stack">
      <Loading state={boms} />
      {(boms.data || []).map((b) => (
        <div className="panel" key={b.id}>
          <strong>{b.product_name}</strong> <span className="muted">one batch makes {num(b.yield_packets)} packets</span>
          <table style={{ marginTop: '.5rem' }}>
            <tbody>
              {b.lines.map((l) => <tr key={l.item_id}><td>{l.item_name}</td><td className="num">{num(l.qty)} {l.unit}</td><td className="muted">{l.per_pack ? 'one per packet made' : 'per batch'}</td></tr>)}
            </tbody>
          </table>
        </div>
      ))}
      <div className="panel stack">
        <h3 style={{ margin: 0 }}>Create or change a recipe</h3>
        <p className="muted" style={{ margin: 0 }}>Choose a product to load its current recipe. Saving replaces the recipe and the old one is kept in the audit trail.</p>
        <div className="row">
          <Field label="Product"><select value={productId} onChange={(e) => pick(e.target.value)}><option value="">Choose</option>{products.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select></Field>
          <Field label="Expected packets per batch"><input type="number" min="1" step="0.001" value={yieldPackets} onChange={(e) => { setTouched(true); setYield(e.target.value); }} /></Field>
        </div>
        {productId && (
          <>
            <div className="scroll">
              <table>
                <thead><tr><th>Material or packaging</th><th className="num">Quantity per batch</th><th>Unit</th><th>One per packet made?</th><th /></tr></thead>
                <tbody>
                  {lines.map((l, i) => (
                    <tr key={i}>
                      <td><select value={l.itemId} onChange={(e) => setLine(i, { itemId: e.target.value })}><option value="">Choose</option>{mats.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}</select></td>
                      <td className="num"><input type="number" min="0" step="0.001" style={{ width: 100 }} value={l.qty} onChange={(e) => setLine(i, { qty: e.target.value })} /></td>
                      <td><select value={l.unit} onChange={(e) => setLine(i, { unit: e.target.value })}>{unitsFor(l).map((u) => <option key={u}>{u}</option>)}</select></td>
                      <td><input type="checkbox" style={{ minHeight: 0 }} checked={l.perPack} onChange={(e) => setLine(i, { perPack: e.target.checked })} aria-label="One per packet made" /></td>
                      <td><button className="quiet" onClick={() => { setTouched(true); setLines(lines.filter((_, k) => k !== i)); }}>Remove</button></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="actions" style={{ margin: 0 }}>
              <button onClick={() => { setTouched(true); setLines([...lines, { itemId: '', qty: '', unit: '', perPack: false }]); }}>Add a line</button>
              <button className="primary" disabled={!valid} onClick={() => save(() => api.post('/boms', { productId: Number(productId), yieldPackets: Number(yieldPackets), lines: lines.map((l) => ({ itemId: Number(l.itemId), qty: Number(l.qty), unit: l.unit, perPack: l.perPack })) }), 'Recipe saved').then((ok) => ok && setTouched(false))}>Save recipe</button>
            </div>
          </>
        )}
      </div>
    </div>
  );
}
