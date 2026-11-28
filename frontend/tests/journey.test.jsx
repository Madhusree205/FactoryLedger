import { beforeAll, describe, expect, it, vi } from 'vitest';
import { api, choose, nav, openAs, resetDb, rowOf, screen, toastText, tokenFor, waitFor, within } from './helpers.jsx';

let admin, prod, salesA, salesB;
const bal = async (code) => Number((await api('GET', '/stock/balances', prod)).data.find((b) => b.code === code).qty);
const FG = 'FG-MURUKKU200';
const sendOrder = async (u, customer, qty) => {
  await choose(u, await screen.findByLabelText('Customer'), customer);
  const input = await screen.findByLabelText(/Quantity of Murukku/);
  await u.type(input, String(qty));
  await u.click(screen.getByRole('button', { name: 'Send order' }));
};
const openOrder = async (u, orderNo) => { await u.click(await rowOf(orderNo)); await screen.findByRole('heading', { name: orderNo }); };

describe('the benchmark, clicked through the real screens', () => {
  beforeAll(async () => {
    await resetDb();
    [admin, prod, salesA, salesB] = await Promise.all([tokenFor('admin', 'admin123'), tokenFor('prod', 'prod123'), tokenFor('salesA', 'sales123'), tokenFor('salesB', 'sales123')]);
  });

  // ------------------------------------------------------------------ login
  it('Login: wrong password shows an error, demo row fills the form, Sign in and Sign out work', async () => {
    const u = (await import('./helpers.jsx')).user();
    const { render } = await import('@testing-library/react');
    const { MemoryRouter } = await import('react-router-dom');
    const App = (await import('../src/App.jsx')).default;
    render(<MemoryRouter><App /></MemoryRouter>);
    await u.type(await screen.findByLabelText('Username'), 'admin');
    await u.type(screen.getByLabelText('Password'), 'wrong');
    await u.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Wrong username or password');
    await u.click(screen.getByText('Owner'));                                         // demo-login row fills both boxes
    expect(screen.getByLabelText('Username')).toHaveValue('owner');
    expect(screen.getByLabelText('Password')).toHaveValue('owner123');
    await u.click(screen.getByRole('button', { name: 'Sign in' }));
    await screen.findByRole('heading', { name: 'Today' });
    await u.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument();
  });

  // ------------------------------------------------------------------ production side
  it('Purchases: Add another item, Remove, Save purchase', async () => {
    const u = await openAs('prod');
    await nav(u, 'Purchases');
    await choose(u, await screen.findByLabelText('Supplier'), 'Sri Lakshmi Flour Mills');
    await u.click(screen.getByRole('button', { name: 'Add another item' }));
    expect(screen.getAllByRole('button', { name: 'Remove' })).toHaveLength(2);
    await u.click(screen.getAllByRole('button', { name: 'Remove' })[1]);
    expect(screen.queryAllByRole('button', { name: 'Remove' })).toHaveLength(0);
    expect(screen.getByRole('button', { name: 'Save purchase' })).toBeDisabled();
    const row = screen.getAllByRole('row')[1];
    await choose(u, within(row).getAllByRole('combobox')[0], 'Flour');
    const [qty, rate] = within(row).getAllByRole('spinbutton');
    await u.type(qty, '60'); await u.type(rate, '45');
    await u.click(screen.getByRole('button', { name: 'Save purchase' }));
    await toastText(/PUR-00001 recorded/);
    expect(await bal('RM-FLOUR')).toBe(160);
    expect(await screen.findByText('PUR-00001')).toBeInTheDocument();
  });

  it('Start a run: live variance badge, Issue materials and start run', async () => {
    const u = await openAs('prod');
    await u.click(await screen.findByRole('tab', { name: 'Start a run' }));
    await choose(u, await screen.findByLabelText('Product'), 'Murukku 200 g');
    const oilRow = (await screen.findByText('Cooking oil')).closest('tr');
    const oil = within(oilRow).getByRole('spinbutton');
    await u.clear(oil); await u.type(oil, '10.5');
    expect(within(oilRow).getByText('+5.00%')).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Issue materials and start run' }));
    await toastText(/RUN-00001 started/);
    expect(await screen.findByText(/beyond tolerance/)).toBeInTheDocument();
    expect(await bal('RM-OIL')).toBe(19.5);
    expect(await bal('RM-FLOUR')).toBe(120);
  });

  it('Complete run: pouches follow good+damaged, Complete run gives -6% and moves stock; Close button closes', async () => {
    const u = await openAs('prod');
    await u.click(await screen.findByText('RUN-00001'));
    const dlg = await screen.findByRole('dialog');
    const complete = await within(dlg).findByRole('button', { name: 'Complete run' }, { timeout: 8000 });
    expect(complete).toBeDisabled();
    await u.type(within(dlg).getByLabelText('Good packets'), '188');
    const dmg = within(dlg).getByLabelText('Damaged pouches (scrap)');
    await u.clear(dmg); await u.type(dmg, '6');
    expect(within(dlg).getByLabelText(/200 g pouch used/)).toHaveValue(194);
    const cartons = within(dlg).getByLabelText(/Carton.*used/);
    await u.clear(cartons); await u.type(cartons, '9');
    await u.click(complete);
    await toastText(/Run completed/);
    expect(await within(dlg).findByText(/188 packets vs 200 planned \(-6.00%\)/)).toBeInTheDocument();
    expect(await bal('PK-POUCH200')).toBe(306);
    expect(await bal('PK-CARTON20')).toBe(21);
    expect(await bal(FG)).toBe(238);
    await u.click(within(dlg).getByRole('button', { name: 'Close' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  // ------------------------------------------------------------------ salesman
  it('Salesman A: stepper buttons, carton button, Send order (disabled until ready), Take another order', async () => {
    const u = await openAs('salesA');
    const send = await screen.findByRole('button', { name: 'Send order' });
    expect(send).toBeDisabled();
    const qty = await screen.findByLabelText(/Quantity of Murukku/);
    await u.click(screen.getByRole('button', { name: 'More Murukku 200 g' }));
    await u.click(screen.getByRole('button', { name: 'More Murukku 200 g' }));
    await u.click(screen.getByRole('button', { name: 'Fewer Murukku 200 g' }));
    expect(qty).toHaveValue(1);
    await u.click(screen.getByRole('button', { name: /Add a carton/ }));
    expect(qty).toHaveValue(21);
    await u.clear(qty); await u.type(qty, '150');
    expect(send).toBeDisabled();                                                       // still no customer
    await choose(u, screen.getByLabelText('Customer'), 'Retailer A');
    expect(await screen.findByText('₹7,500.00')).toBeInTheDocument();                  // running total from the price list
    await u.click(send);
    expect(await screen.findByText(/Order ORD-00001 sent/, {}, { timeout: 8000 })).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Take another order' }));
    expect(await screen.findByLabelText('Customer')).toHaveValue('');
  });

  it('Salesman A: My orders expands an order; My customers shows value', async () => {
    const u = await openAs('salesA');
    await nav(u, 'My orders');
    await u.click(await screen.findByText('Retailer A'));
    expect(await screen.findByText(/Murukku 200 g x 150/)).toBeInTheDocument();
    expect(screen.getAllByText('SUBMITTED').length).toBeGreaterThan(0);
    await u.click(screen.getByRole('button', { name: 'Refresh' }));
    await nav(u, 'My customers');
    expect(await screen.findByText('Retailer A')).toBeInTheDocument();
    expect(screen.getAllByText('₹7,500.00').length).toBeGreaterThan(0);
  });

  // ------------------------------------------------------------------ admin: verify, invoice, dispatch
  it('Admin: stock check, Approve, Raise GST invoice, share and PDF buttons, Record dispatch', async () => {
    const u = await openAs('admin', '/orders');
    await openOrder(u, 'ORD-00001');
    expect(await screen.findByText(/Covered/)).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Approve' }));
    await toastText(/Order approved/);
    await u.click(await screen.findByRole('button', { name: 'Raise GST invoice' }));
    await toastText(/GST invoice raised/);
    expect(await screen.findByText(/^INV\/2026-27\/0001$/)).toBeInTheDocument();
    expect(screen.getAllByText('₹7,875.00').length).toBeGreaterThan(0);
    expect(screen.getAllByText('₹187.50').length).toBeGreaterThanOrEqual(2);           // CGST and SGST
    expect(screen.getByText(/intra-state: CGST and SGST/)).toBeInTheDocument();
    const wa = screen.getByRole('link', { name: 'Share on WhatsApp' });
    expect(wa.getAttribute('href')).toMatch(/^https:\/\/wa\.me\/919840000001\?text=.*INV%2F2026-27%2F0001/);
    expect(screen.getByRole('link', { name: 'Email' }).getAttribute('href')).toMatch(/^mailto:/);
    await u.click(screen.getByRole('button', { name: 'View PDF' }));
    await waitFor(() => expect(window.open).toHaveBeenCalledWith('', '_blank'));
    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled());
    await u.click(screen.getByRole('button', { name: 'Download PDF' }));
    await u.click(screen.getByRole('button', { name: 'Record dispatch' }));
    await toastText(/Dispatched/);
    expect(await bal(FG)).toBe(88);
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Record dispatch' })).not.toBeInTheDocument());
  });

  it('Distributor B: Karnataka order is short by 32; Approve is refused, Approve as backorder, IGST invoice, dispatch refused, Cancel with credit note', async () => {
    let u = await openAs('salesB');
    await sendOrder(u, 'Distributor B', 120);
    expect(await screen.findByText(/Order ORD-00002 sent/, {}, { timeout: 8000 })).toBeInTheDocument();

    u = await openAs('admin', '/orders');
    await openOrder(u, 'ORD-00002');
    expect(await screen.findByText(/Short by 32/)).toBeInTheDocument();
    expect(screen.getByText(/Inter-state sale: IGST/)).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Approve' }));
    expect(await screen.findByText(/short by 32/, {}, { timeout: 8000 })).toBeInTheDocument();      // refusal panel
    expect(screen.getByRole('button', { name: 'Reduce to what is in stock' })).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Approve as backorder' }));
    await toastText(/Approved as a backorder/);
    await u.click(await screen.findByRole('button', { name: 'Raise GST invoice' }));
    await toastText(/GST invoice raised/);
    expect(await screen.findByText(/inter-state: IGST/)).toBeInTheDocument();
    expect(screen.getAllByText('₹300.00').length).toBeGreaterThan(0);
    expect(screen.getAllByText('₹6,300.00').length).toBeGreaterThan(0);
    expect(screen.queryByText('CGST')).not.toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Record dispatch' }));
    expect(await screen.findByText(/Cannot dispatch: not enough finished goods/)).toBeInTheDocument();
    expect(await bal(FG)).toBe(88);                                                       // untouched
    const cancel = screen.getByRole('button', { name: 'Cancel with credit note' });
    await u.click(cancel);
    const confirm = screen.getByRole('button', { name: 'Confirm cancellation' });
    expect(confirm).toBeDisabled();                                                       // reason required
    await u.type(screen.getByLabelText(/Reason for cancelling/), 'Customer cancelled: stock short');
    await u.click(confirm);
    await toastText(/Invoice cancelled; credit note issued/);
    expect(await screen.findByText(/Cancelled with credit note CN\/2026-27\/0001/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Record dispatch' })).not.toBeInTheDocument();
  });

  it('Reject: reason required, salesman sees the reason', async () => {
    let u = await openAs('salesB');
    await sendOrder(u, 'Distributor B', 5);
    await screen.findByText(/Order ORD-00003 sent/, {}, { timeout: 8000 });
    u = await openAs('admin', '/orders');
    await openOrder(u, 'ORD-00003');
    await u.click(screen.getByRole('button', { name: 'Reject' }));
    const confirm = screen.getByRole('button', { name: 'Confirm rejection' });
    expect(confirm).toBeDisabled();
    await u.type(screen.getByLabelText(/Reason \(the salesman/), 'Credit limit exceeded');
    await u.click(confirm);
    await toastText(/Order rejected/);
    u = await openAs('salesB', '/my-orders');
    const card = (await screen.findAllByText('Distributor B')).map((e) => e.closest('.panel')).find((p) => p.textContent.includes('ORD-00003'));
    await u.click(within(card).getByText('Distributor B'));
    expect(await screen.findByText(/Rejected: Credit limit exceeded/)).toBeInTheDocument();
  });

  it('Reduce to what is in stock approves 88; dispatching then cancelling puts stock back', async () => {
    let u = await openAs('salesB');
    await sendOrder(u, 'Distributor B', 120);
    await screen.findByText(/Order ORD-00004 sent/, {}, { timeout: 8000 });
    u = await openAs('admin', '/orders');
    await openOrder(u, 'ORD-00004');
    await u.click(screen.getByRole('button', { name: 'Approve' }));
    await u.click(await screen.findByRole('button', { name: 'Reduce to what is in stock' }));
    await toastText(/Quantity reduced to available stock and approved/);
    await u.click(await screen.findByRole('button', { name: 'Raise GST invoice' }));
    await toastText(/GST invoice raised/);
    expect((await screen.findAllByText('₹4,620.00')).length).toBeGreaterThan(0);          // 88 x 50 + 5% IGST
    await u.click(screen.getByRole('button', { name: 'Record dispatch' }));
    await toastText(/Dispatched/);
    expect(await bal(FG)).toBe(0);
    await u.click(screen.getByRole('button', { name: 'Cancel with credit note' }));
    await u.type(screen.getByLabelText(/Reason for cancelling/), 'Wrong goods');
    await u.click(screen.getByRole('button', { name: 'Confirm cancellation' }));
    await toastText(/credit note issued/);
    await waitFor(async () => expect(await bal(FG)).toBe(88));                            // reversal put the goods back
  });

  it('Edit order: change qty and rate, Save changes recalculates', async () => {
    let u = await openAs('salesA');
    await sendOrder(u, 'Retailer A', 10);
    await screen.findByText(/Order ORD-00005 sent/, {}, { timeout: 8000 });
    u = await openAs('admin', '/orders');
    await openOrder(u, 'ORD-00005');
    const row = (await screen.findByText('Murukku 200 g')).closest('tr');
    const [qty, rate] = within(row).getAllByRole('spinbutton');
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument();
    await u.clear(qty); await u.type(qty, '12');
    await u.clear(rate); await u.type(rate, '48');
    expect(await screen.findAllByText('₹576.00')).not.toHaveLength(0);
    await u.click(screen.getByRole('button', { name: 'Save changes' }));
    await toastText(/Changes saved/);
    const o = (await api('GET', '/orders/5', admin)).data;
    expect(Number(o.lines[0].qty)).toBe(12);
    expect(Number(o.lines[0].rate)).toBe(48);
  });

  // ------------------------------------------------------------------ orders list, runs list
  it('Orders: status filter and Refresh buttons', async () => {
    const u = await openAs('admin', '/orders');
    const filter = await screen.findByLabelText('Filter by status');
    await choose(u, filter, 'Rejected');
    expect(await screen.findByText('ORD-00003')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText('ORD-00005')).not.toBeInTheDocument());
    await choose(u, filter, 'All');
    expect(await screen.findByText('ORD-00005')).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Refresh' }));
    await choose(u, filter, 'Waiting for approval');
    expect(await screen.findByText('ORD-00005')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText('ORD-00001')).not.toBeInTheDocument());
  });

  // ------------------------------------------------------------------ payments
  it('Invoice: overpayment is refused, Record payment of 4000 leaves 3,875; Payments tabs and buttons', async () => {
    let u = await openAs('admin', '/invoices');
    await u.click(await rowOf('INV/2026-27/0001'));
    const dlg = await screen.findByRole('dialog');
    const amount = await within(dlg).findByLabelText('Amount', {}, { timeout: 8000 });
    expect(amount).toHaveValue(7875);
    await u.clear(amount); await u.type(amount, '9999');
    await u.click(within(dlg).getByRole('button', { name: 'Record payment' }));
    await toastText(/Payment exceeds the invoice balance/);
    await u.clear(amount); await u.type(amount, '4000');
    await u.type(within(dlg).getByLabelText('Reference'), 'UPI-4000');
    await u.click(within(dlg).getByRole('button', { name: 'Record payment' }));
    await toastText(/RCT-00001 recorded\. Customer outstanding is now ₹3,875\.00/);
    await u.click(within(dlg).getByRole('button', { name: 'Close' }));

    await nav(u, 'Payments');
    const r = await rowOf('Retailer A');
    expect(within(r).getByText('₹3,875.00')).toBeInTheDocument();
    const onAccount = screen.getByRole('button', { name: 'Record payment' });
    expect(onAccount).toBeDisabled();                                                     // needs customer and amount
    await u.click(screen.getByRole('tab', { name: 'Payments received' }));
    expect(await screen.findByText('RCT-00001')).toBeInTheDocument();
    expect(screen.getByText('UPI-4000')).toBeInTheDocument();
    expect(await bal(FG)).toBe(88);
  });

  it('On-account payment: choose customer, amount, Record payment reduces the customer outstanding', async () => {
    const u = await openAs('admin', '/payments');
    await u.type(await screen.findByLabelText('Amount'), '100');
    const btn = screen.getByRole('button', { name: 'Record payment' });
    expect(btn).toBeDisabled();
    await choose(u, screen.getByLabelText('Customer'), 'Retailer A');
    await u.click(btn);
    await toastText(/Customer outstanding is now ₹3,775\.00/);
  });

  // ------------------------------------------------------------------ production costing
  it('Run: Save overheads gives cost per packet 31.14 and margin 18.86; runs list shows flags', async () => {
    const u = await openAs('prod');
    const row = await rowOf('RUN-00001');
    expect(within(row).getByText('-6.00%')).toBeInTheDocument();
    expect(within(row).getByText('2 material')).toBeInTheDocument();                      // oil +5% and cartons -10%
    await u.click(within(row).getByText('RUN-00001'));
    const dlg = await screen.findByRole('dialog');
    const labour = await within(dlg).findByLabelText('Labour', {}, { timeout: 8000 });
    await u.clear(labour); await u.type(labour, '1200');
    const power = within(dlg).getByLabelText('Power and gas');
    await u.clear(power); await u.type(power, '600');
    await u.click(within(dlg).getByRole('button', { name: 'Save overheads' }));
    await toastText(/Overheads saved/);
    expect(await within(dlg).findByText('₹5,855.00')).toBeInTheDocument();
    expect(within(dlg).getByText('₹31.14')).toBeInTheDocument();
    expect(within(dlg).getByText(/₹18\.86/)).toBeInTheDocument();
    await u.click(within(dlg).getByRole('button', { name: 'Close' }));
    await u.click(screen.getByRole('button', { name: 'Refresh' }));
  });

  // ------------------------------------------------------------------ stock
  it('Stock: balances, ledger Show, Adjust (validation, refusal, success)', async () => {
    const u = await openAs('prod', '/stock');
    const flour = await rowOf('Flour');
    expect(within(flour).getByText('120 KG')).toBeInTheDocument();
    expect(within(await rowOf('Murukku 200 g')).getByText('Below reorder level (100)')).toBeInTheDocument();

    await u.click(screen.getByRole('tab', { name: 'Stock ledger' }));
    await choose(u, await screen.findByLabelText('Item'), 'Murukku 200 g');
    await u.click(screen.getByRole('button', { name: 'Show' }));
    expect(await screen.findByText('INV/2026-27/0001', { selector: 'td' })).toBeInTheDocument();   // dispatch row names its invoice
    expect(screen.getAllByText('RUN-00001', { selector: 'td' }).length).toBeGreaterThan(0);

    await u.click(screen.getByRole('tab', { name: 'Adjust' }));
    const post = screen.getByRole('button', { name: 'Post adjustment' });
    expect(post).toBeDisabled();
    await choose(u, screen.getByLabelText('Item'), 'Flour (120 KG)');
    await u.type(screen.getByLabelText(/Quantity change/), '-1000');
    await u.type(screen.getByLabelText('Reason'), 'Spilled');
    await u.click(post);
    await toastText(/Not enough stock of Flour/);                                         // cannot go negative
    const q = screen.getByLabelText(/Quantity change/);
    await u.clear(q); await u.type(q, '-1');
    await u.click(post);
    await toastText(/Adjusted\. New balance 119/);
    expect(await bal('RM-FLOUR')).toBe(119);
    await choose(u, screen.getByLabelText('Item'), 'Flour (119 KG)');
    await u.type(screen.getByLabelText(/Quantity change/), '1');
    await u.type(screen.getByLabelText('Reason'), 'Found it');
    await u.click(screen.getByRole('button', { name: 'Post adjustment' }));
    await toastText(/New balance 120/);
  });

  // ------------------------------------------------------------------ masters
  it('Masters: customer (bad GSTIN refused, then added), price, item, supplier, recipe', async () => {
    const u = await openAs('admin', '/masters');
    await u.type(await screen.findByLabelText('Name'), 'Test Mart');
    await u.type(screen.getByLabelText(/GSTIN/), 'BADGSTIN');
    await u.click(screen.getByRole('button', { name: 'Add customer' }));
    await toastText(/GSTIN format is not valid/);
    await u.clear(screen.getByLabelText(/GSTIN/)); await u.type(screen.getByLabelText(/GSTIN/), '33FFFFF5555F1Z5');
    await u.click(screen.getByRole('button', { name: 'Add customer' }));
    await toastText(/Customer added/);
    expect(await screen.findByText('Test Mart', { selector: 'td' })).toBeInTheDocument();

    const save = screen.getByRole('button', { name: 'Save price' });
    expect(save).toBeDisabled();
    await choose(u, screen.getAllByLabelText('Customer')[0], 'Retailer A');
    await choose(u, screen.getByLabelText('Product'), /Murukku 200 g \(list/);
    await u.type(screen.getByLabelText('Price'), '48');
    await u.click(save);
    await toastText(/Price saved/);
    expect((await api('GET', `/masters/customer-prices/1`, admin)).data[0].price).toBe(48);

    await u.click(screen.getByRole('tab', { name: 'Items' }));
    await u.type(await screen.findByLabelText('Code'), 'RM-SUGAR');
    await u.type(screen.getByLabelText('Name'), 'Sugar');
    await u.type(screen.getByLabelText(/Opening quantity/), '25');
    await u.type(screen.getByLabelText(/Opening rate/), '44');
    await u.click(screen.getByRole('button', { name: 'Add item' }));
    await toastText(/Item added/);
    expect(await rowOf('Sugar')).toBeInTheDocument();
    expect(await bal('RM-SUGAR')).toBe(25);                                               // opening balance went through the ledger
    await choose(u, screen.getByLabelText('Type'), 'FINISHED');
    expect(screen.getByRole('button', { name: 'Add item' })).toBeDisabled();             // finished goods need a price

    await u.click(screen.getByRole('tab', { name: 'Suppliers' }));
    await u.type(await screen.findByLabelText('Name'), 'Test Supplier');
    await u.click(screen.getByRole('button', { name: 'Add supplier' }));
    await toastText(/Supplier added/);

    await u.click(screen.getByRole('tab', { name: 'Recipes (BOM)' }));
    expect(await screen.findByText(/one batch makes 200 packets/)).toBeInTheDocument();
    await choose(u, screen.getByLabelText('Product'), 'Murukku 200 g');
    expect(screen.getByLabelText('Expected packets per batch')).toHaveValue(200);
    await u.click(screen.getByRole('button', { name: 'Save recipe' }));
    await toastText(/Recipe saved/);
    const bom = (await api('GET', '/boms', admin)).data[0];
    expect(bom.lines).toHaveLength(5);
    expect(Number(bom.yield_packets)).toBe(200);
  });

  it('Customer price shows on the salesman screen; admin sets it back', async () => {
    let u = await openAs('salesA');
    await choose(u, await screen.findByLabelText('Customer'), 'Retailer A');
    expect(await screen.findByText(/₹48\.00 per packet/)).toBeInTheDocument();
    u = await openAs('admin', '/masters');
    await choose(u, (await screen.findAllByLabelText('Customer'))[0], 'Retailer A');
    await choose(u, screen.getByLabelText('Product'), /Murukku 200 g \(list/);
    await u.type(screen.getByLabelText('Price'), '50');
    await u.click(screen.getByRole('button', { name: 'Save price' }));
    await toastText(/Price saved/);
  });

  // ------------------------------------------------------------------ reports
  const REPORTS = [['sales-register', 'Sales register'], ['customer-sales', 'Customer-wise sales'], ['product-sales', 'Product-wise sales'],
    ['gst-summary', 'GST summary (GSTR-1 and 3B)'], ['purchase-register', 'Purchase register'], ['stock-summary', 'Stock summary'], ['stock-ledger', 'Stock ledger'],
    ['production', 'Production: planned vs actual'], ['cost-per-packet', 'Cost per packet'], ['collections', 'Payments and collections'],
    ['outstanding', 'Outstanding receivables'], ['ageing', 'Receivables ageing']];

  it('Reports: Show report works for all 12 reports, with the right numbers', async () => {
    const acc = await tokenFor('accountant', 'acc123');
    const u = await openAs('accountant');
    for (const [name, label] of REPORTS) {
      await choose(u, await screen.findByLabelText('Report'), label);
      await u.click(screen.getByRole('button', { name: 'Show report' }));
      const t = (await api('GET', `/reports/${name}`, acc)).data;
      await screen.findByText(t.title, { selector: 'div' }, { timeout: 8000 });
      expect(screen.queryByText(/Request failed|Something went wrong/)).not.toBeInTheDocument();
    }
    // spot-check the contents of a few
    await choose(u, screen.getByLabelText('Report'), 'GST summary (GSTR-1 and 3B)');
    await u.click(screen.getByRole('button', { name: 'Show report' }));
    const gst = await rowOf('Outward taxable supplies (GSTR-3B 3.1(a))');
    expect(within(gst).getByText('7,500.00')).toBeInTheDocument();
    expect(within(gst).getAllByText('187.50')).toHaveLength(2);
    await choose(u, screen.getByLabelText('Report'), 'Cost per packet');
    await u.click(screen.getByRole('button', { name: 'Show report' }));
    expect(await screen.findByText('31.14', { selector: 'td' })).toBeInTheDocument();
    await choose(u, screen.getByLabelText('Report'), 'Receivables ageing');
    await u.click(screen.getByRole('button', { name: 'Show report' }));
    expect(await screen.findByText('Total', { selector: 'td' })).toBeInTheDocument();
  });

  it('Reports: stock summary type filter and stock ledger item filter', async () => {
    const u = await openAs('accountant');
    await choose(u, await screen.findByLabelText('Report'), 'Stock summary');
    await choose(u, screen.getByLabelText('Type'), 'Raw materials');
    await u.click(screen.getByRole('button', { name: 'Show report' }));
    expect(await rowOf('Flour')).toBeInTheDocument();
    expect(screen.queryByText('Murukku 200 g', { selector: 'td' })).not.toBeInTheDocument();
    await choose(u, screen.getByLabelText('Report'), 'Stock ledger');
    await choose(u, screen.getByLabelText('Item'), 'Flour');
    await u.click(screen.getByRole('button', { name: 'Show report' }));
    expect(await screen.findByText('Balance brought forward')).toBeInTheDocument();
  });

  it('Reports: Export CSV, Excel and PDF buttons request the file with the chosen dates', async () => {
    const u = await openAs('accountant');
    await screen.findByLabelText('Report');
    const spy = vi.spyOn(globalThis, '__fetch');
    for (const [label, fmt] of [['Export CSV', 'csv'], ['Export Excel', 'xlsx'], ['Export PDF', 'pdf']]) {
      await u.click(screen.getByRole('button', { name: label }));
      await waitFor(() => expect(spy.mock.calls.some((c) => String(c[0]).includes(`/reports/sales-register?`) && String(c[0]).includes(`format=${fmt}`))).toBe(true));
    }
    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalledTimes(3));
    expect(screen.queryByText(/Request failed/)).not.toBeInTheDocument();
    spy.mockRestore();
  });

  it('Audit trail tab lists who did what, and the document filter works', async () => {
    const u = await openAs('accountant');
    await u.click(await screen.findByRole('tab', { name: 'Audit trail' }));
    expect((await screen.findAllByText('CANCEL', { selector: 'td' })).length).toBeGreaterThan(0);
    await choose(u, screen.getByLabelText('Document type'), 'Production runs');
    await waitFor(() => expect(screen.queryByText('CANCEL', { selector: 'td' })).not.toBeInTheDocument());
    expect(screen.getAllByText('OVERHEADS', { selector: 'td' }).length).toBeGreaterThan(0);
    await u.click(screen.getByRole('button', { name: 'Refresh' }));
  });

  // ------------------------------------------------------------------ dashboard
  it('Owner dashboard: figures, alerts, cost per packet, low stock; Refresh button', async () => {
    const u = await openAs('owner');
    await screen.findByRole('heading', { name: 'Today' });
    expect(await screen.findByText('₹3,775.00', { selector: 'strong' })).toBeInTheDocument();   // 7,875 - 4,000 - 100 on account
    const waiting = screen.getByText('Waiting for approval').parentElement;
    expect(within(waiting).getByText('1')).toBeInTheDocument();                                  // ORD-00005
    expect(screen.getAllByText('Cooking oil').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Yield').length).toBeGreaterThan(0);
    expect(screen.getByText('₹31.14', { selector: 'td' })).toBeInTheDocument();
    expect(screen.getByText('Below reorder level')).toBeInTheDocument();                       // finished goods 88 < reorder level 100
    await u.click(screen.getByRole('button', { name: 'Refresh' }));
  });

  // ------------------------------------------------------------------ navigation and roles
  it('Each role sees only its own screens', async () => {
    let u = await openAs('accountant');
    expect(screen.getByRole('link', { name: 'Reports' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Production' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Masters' })).not.toBeInTheDocument();
    await nav(u, 'Invoices');
    await u.click(await rowOf('INV/2026-27/0001'));
    const dlg = await screen.findByRole('dialog');
    await within(dlg).findByText('Share on WhatsApp');
    expect(within(dlg).queryByRole('button', { name: 'Cancel with credit note' })).not.toBeInTheDocument();   // read-only
    expect(within(dlg).queryByRole('button', { name: 'Record payment' })).not.toBeInTheDocument();

    u = await openAs('prod');
    expect(screen.getByRole('link', { name: 'Items and recipes' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Orders' })).not.toBeInTheDocument();
    await nav(u, 'Reports');
    const sel = await screen.findByLabelText('Report');
    expect(within(sel).getAllByRole('option')).toHaveLength(4);                                          // production sees 4 reports only
    expect(screen.queryByRole('tab', { name: 'Audit trail' })).not.toBeInTheDocument();

    u = await openAs('salesA');
    for (const name of ['New order', 'My orders', 'My customers']) expect(await screen.findByRole('link', { name })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Orders' })).not.toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument();
  });

  // ------------------------------------------------------------------ offline
  it('Offline: order is saved on the phone, shown as waiting, sent on reconnect, never duplicated', async () => {
    const before = (await api('GET', '/orders', salesA)).data.length;
    const u = await openAs('salesA');
    await screen.findByLabelText(/Quantity of Murukku/);
    const real = globalThis.__fetch;
    globalThis.__fetch = (url, opts) => (opts?.method === 'POST' && String(url).endsWith('/api/orders') ? Promise.reject(new TypeError('Failed to fetch')) : real(url, opts));
    await sendOrder(u, 'Retailer A', 3);
    expect(await screen.findByText('Saved on this phone')).toBeInTheDocument();
    const queued = JSON.parse(localStorage.getItem('pendingOrders'));
    expect(queued).toHaveLength(1);
    expect(screen.getByText(/1 order is saved on this phone/)).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Try now' }));                                     // still offline: stays queued
    await toastText(/Still offline/);
    expect(JSON.parse(localStorage.getItem('pendingOrders'))).toHaveLength(1);
    await nav(u, 'My orders');
    expect(await screen.findByText('Waiting to send')).toBeInTheDocument();

    globalThis.__fetch = real;                                                                          // signal is back
    window.dispatchEvent(new Event('online'));
    await toastText(/1 saved order sent to the factory/);
    expect(JSON.parse(localStorage.getItem('pendingOrders'))).toHaveLength(0);
    expect((await api('GET', '/orders', salesA)).data.length).toBe(before + 1);
    // the same order arriving twice (flaky network) must not create a second order
    const again = await api('POST', '/orders', salesA, { clientUuid: queued[0].clientUuid, customerId: queued[0].customerId, lines: queued[0].lines });
    expect(again.status).toBe(200);
    expect((await api('GET', '/orders', salesA)).data.length).toBe(before + 1);
  });

  it('Offline cache is per user: a second salesman never sees the first one\'s saved data', async () => {
    const { cached } = await import('../src/api.js');
    localStorage.setItem('user', JSON.stringify({ id: 1 }));
    await cached('demo', async () => ['A-private']);
    localStorage.setItem('user', JSON.stringify({ id: 1 }));
    expect(await cached('demo', async () => { throw new TypeError('Failed to fetch'); })).toEqual(['A-private']);
    localStorage.setItem('user', JSON.stringify({ id: 2 }));
    await expect(cached('demo', async () => { throw new TypeError('Failed to fetch'); })).rejects.toThrow();
  });

  // ------------------------------------------------------------------ the remaining buttons
  it('Shortage panel Reject, rejection form Cancel, then a real rejection', async () => {
    const fg = (await api('GET', '/masters/items?type=FINISHED', admin)).data[0].id;
    const created = await api('POST', '/orders', salesB, { clientUuid: 'extra-short', customerId: 2, lines: [{ itemId: fg, qty: 500 }] });
    const orderNo = created.data.order_no;
    const u = await openAs('admin', '/orders');
    await openOrder(u, orderNo);
    await u.click(screen.getByRole('button', { name: 'Approve' }));
    expect(await screen.findByText('Stock is short.')).toBeInTheDocument();                // the refusal panel itself
    await u.click(screen.getByRole('button', { name: 'Reject' }));                       // the Reject inside the shortage panel
    expect(screen.getByRole('button', { name: 'Confirm rejection' })).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Cancel' }));                       // changed my mind
    expect(screen.queryByRole('button', { name: 'Confirm rejection' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Approve as backorder' })).toBeInTheDocument();   // order untouched
    await u.click(screen.getByRole('button', { name: 'Reject' }));
    await u.type(screen.getByLabelText(/Reason \(the salesman/), 'Too large for current stock');
    await u.click(screen.getByRole('button', { name: 'Confirm rejection' }));
    await toastText(/Order rejected/);
    expect((await api('GET', `/orders/${created.data.id}`, admin)).data.status).toBe('REJECTED');
  });

  it('Keep invoice leaves the invoice posted', async () => {
    const u = await openAs('admin', '/orders');
    await openOrder(u, 'ORD-00005');
    await u.click(screen.getByRole('button', { name: 'Approve' }));
    await toastText(/Order approved/);
    await u.click(await screen.findByRole('button', { name: 'Raise GST invoice' }));
    await toastText(/GST invoice raised/);
    await u.click(await screen.findByRole('button', { name: 'Cancel with credit note' }));
    expect(screen.getByRole('button', { name: 'Confirm cancellation' })).toBeInTheDocument();
    await u.click(screen.getByRole('button', { name: 'Keep invoice' }));
    expect(screen.queryByRole('button', { name: 'Confirm cancellation' })).not.toBeInTheDocument();
    const inv = (await api('GET', '/invoices', admin)).data[0];                           // newest invoice = the one just raised
    expect(inv.status).toBe('POSTED');
    expect(Number(inv.total)).toBe(604.8);
  });

  it('Recipe editor: Add a line, validation, Remove', async () => {
    const u = await openAs('prod', '/masters');
    await u.click(await screen.findByRole('tab', { name: 'Recipes (BOM)' }));
    await choose(u, await screen.findByLabelText('Product'), 'Murukku 200 g');
    const rows = () => screen.queryAllByRole('button', { name: 'Remove' }).length;
    await waitFor(() => expect(rows()).toBe(5));                                          // the saved recipe loads into the editor
    await u.click(screen.getByRole('button', { name: 'Add a line' }));
    expect(rows()).toBe(6);
    expect(screen.getByRole('button', { name: 'Save recipe' })).toBeDisabled();           // the new line is empty
    await u.click(screen.getAllByRole('button', { name: 'Remove' })[5]);
    expect(rows()).toBe(5);
    expect(screen.getByRole('button', { name: 'Save recipe' })).toBeEnabled();
  });

  it('Dialogs close with Escape and by clicking outside', async () => {
    const u = await openAs('admin', '/invoices');
    await u.click(await rowOf('INV/2026-27/0001'));
    await screen.findByRole('dialog');
    await u.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await u.click(await rowOf('INV/2026-27/0001'));
    const dlg = await screen.findByRole('dialog');
    const { fireEvent } = await import('@testing-library/react');
    fireEvent.mouseDown(dlg.parentElement);                                               // click on the dark overlay
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('Ledger still reconciles after everything that was clicked', async () => {
    const r = await api('GET', '/admin/reconcile', admin);
    expect(r.data.ok).toBe(true);
  });
});
