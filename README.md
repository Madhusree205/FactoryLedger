# Order to Audit: a small food factory, from salesman's order to the auditor's report

One system where every transaction is entered once, at its source, and flows into stock, production, costing and accounts.
Built for the CDI NIT Tiruchirappalli internship shortlisting task.

```
SALES      salesman order -> admin verifies (stock check) -> GST invoice -> dispatch -> payments
PRODUCTION purchase -> raw stock -> issued per BOM -> production run -> finished goods -> variance + cost per packet
                                   all of it posts to ONE stock ledger -> monthly reports
```

## Run it (localhost)

You need Java 17+, Maven, Node 18+, MySQL 8 and (for the benchmark script) Python 3.

```bash
# 1. MySQL. Either use your own (default login root/root, database is created automatically)
#    or: docker compose up -d db
#    Different login?  export DB_USER=... DB_PASSWORD=...

# 2. Backend (http://localhost:8080). First start loads the section 5 master data.
cd backend && mvn spring-boot:run

# 3. Frontend (http://localhost:5173), in a second terminal
cd frontend && npm install && npm run dev
```

To try the salesman screen on a real phone, open `http://<your-laptop-ip>:5173` on the same Wi-Fi.

| Role | Login | Password |
| --- | --- | --- |
| Factory admin | `admin` | `admin123` |
| Salesman A (Retailer A) | `salesA` | `sales123` |
| Salesman B (Distributor B) | `salesB` | `sales123` |
| Production supervisor | `prod` | `prod123` |
| Accountant (read-only) | `accountant` | `acc123` |
| Owner | `owner` | `owner123` |

**Re-run the benchmark yourself**

```bash
python3 scripts/benchmark.py        # resets to the seed data, runs steps 1-9 over the real HTTP API, checks every expected number
cd backend && mvn test              # unit tests + the same scenario against your MySQL (wipes and reseeds the dev database)
cd frontend && npm test             # clicks through every screen and button in a simulated browser against the RUNNING backend (wipes and reseeds the database; set API_BASE if it is not http://localhost:8080)
```

You can also reset at any time with `POST /api/admin/reset` (admin only), which reloads the seed. Set `app.allow-reset=false` to switch that off.

## Stack, and why

Spring Boot 3 (Java 17) + MySQL + React (Vite, installable PWA). MySQL because the problem is relational (ledger, documents, joined reports) and needs real transactions: a production run must move raw stock, finished goods and the run record together or not at all. Spring JDBC with plain SQL instead of JPA so every stock and report query is visible and easy to explain or change. React PWA because one codebase serves the phone-first salesman and the desktop screens, and it can queue orders offline.

## What is built (against section 6)

**Must have: all done.** Login with five roles (JWT, enforced on the server per endpoint, not just hidden in the UI). Item, customer, supplier and BOM masters. Mobile order entry and admin approval. GST invoice as PDF. Production runs that update raw, packaging and finished stock automatically. Planned vs actual consumption and yield with variance. Stock summary and stock ledger. Sales register and stock report, exportable to CSV, Excel and PDF.

**Should have: all done.** Purchases and suppliers. Payments, outstanding and ageing. Cost per packet with overheads and margin. GST summary shaped like GSTR-1 (B2B/B2C, rate-wise) with the GSTR-3B 3.1(a) totals. Variance alerts against a configurable tolerance (default 3%). Owner dashboard.

**Stretch, done:** offline order capture with sync (orders are saved on the phone and sent when the network returns; the server ignores duplicates); reorder levels with low-stock flags; customer-specific prices; stock adjustments with mandatory reason; unit conversion (kg/g, L/ml, pieces, packets, cartons).
**Not done:** batch/expiry and FEFO, WIP, production planning from orders, GPS visit log, Tally export, e-invoice, Tamil interface.

Other things worth knowing: invoice numbers are `INV/2026-27/0001` (16 characters, the GST limit) and gap-free per financial year; posted invoices are never deleted, only cancelled with a credit note, which also puts dispatched goods back in stock; every create/edit/cancel/approve is written to an audit log with user and time (Reports, Audit trail).

## Benchmark results (section 5)

Every expected figure matches.

| Check | Expected | This system |
| --- | --- | --- |
| Flour closing balance | 120 kg | **120 kg** |
| Oil closing balance | 19.5 L | **19.5 L** |
| Pouches closing balance | 306 | **306** (188 used + 6 damaged) |
| Finished goods after run | 238 | **238** |
| Finished goods after Retailer A dispatch | 88 | **88** |
| Yield variance | -6%, flagged | **-6.00%, flagged** |
| Oil consumption variance | +5%, flagged | **+5.00%, flagged** |
| Retailer A invoice | 7,500 + 187.50 + 187.50 = 7,875 | **7,500.00 + 187.50 CGST + 187.50 SGST = 7,875.00** |
| Retailer A outstanding | 3,875 | **3,875.00** |
| Distributor B order | shortage of 32, IGST if invoiced | **short by 32; approval blocked until the admin reduces, backorders or rejects; invoice shows IGST 300.00 on 6,000.00 = 6,300.00; dispatch blocked** |
| Cost per packet | own figure | **Rs 31.14** (5,855.00 / 188), see below |

Other results from the same run, so nothing is hidden: spice mix closes at 3.8 kg and cartons at 21. Pouches used 194 against 200 planned is -3.00%, exactly at the tolerance, so it is **not** flagged (flagging is strictly *beyond* tolerance). Cartons used 9 against 10 planned is -10.00% and **is** flagged.

**Cost per packet: valuation method and overhead rule**

- *Raw material and packaging:* **weighted average**, recalculated on every receipt. Flour is 100 kg at 42 plus 60 kg at 45, so the average is 43.125 and the 40 kg issued costs 1,725.00. Materials in the run: flour 1,725 + oil 1,470 + spice 240 + pouches 485 + cartons 135 = **4,055.00**. I chose it because flour, oil and spice are bulk goods mixed in stores, so tracking individual layers adds effort without making the cost more true, and it is not distorted by the last purchase price the way "last price" is. For comparison the same run costs Rs 31.54 per packet at last price and Rs 30.90 at FIFO.
- *Overheads:* labour 1,200 + power/gas 600 are entered against the run and **absorbed entirely by that run's good packets**. Total 5,855.00 / 188 good packets = **31.1436, shown as Rs 31.14**, margin Rs 18.86 (37.7%) against the Rs 50 price. Good packets, not expected packets, so wastage makes each good packet dearer, which is the point.

## Assumptions

- The brief gives no cost for the 50 opening finished packets; I assumed Rs 30 each. It only affects the valuation of finished stock, not the cost per packet of the run.
- Opening stock is dated the 1st of the current month so month reports show it as the opening balance.
- Pouches are consumed one per packet made *including* damaged ones (BOM flag "one per packet"); cartons default to the BOM quantity and are overridden with what was really used (9).
- "Wastage" is recorded two ways: damaged pouches written off (6) and the yield shortfall against expected output (12 packets, -6%).
- Stock is held in each item's base unit (kg, L, pieces, packets). Other units are converted when entered. Carton-to-packet uses the product's packets-per-carton.
- GST: 5% on murukku, HSN 21069099 (the brief says assume 5%). The factory is in Tamil Nadu (state 33), so any other state is inter-state and gets IGST. Tax is rounded once per line; CGST takes the rounded half and SGST the remainder so the two always add up to the tax.
- An order with a shortage cannot be approved silently. The admin chooses: reduce to what is in stock, approve as a backorder (which can be invoiced but not dispatched), or reject.
- Variance tolerance is 3% and strictly-greater-than triggers a flag. It can be changed (`PUT /api/admin/settings/tolerance`).
- Salesmen never type prices: the price comes from the customer-specific price if one exists, otherwise the price list. The admin can override when verifying.

## Known gaps

- **Overheads entered after a run is completed** update that run's cost per packet and the cost reports, but the finished-goods ledger keeps the cost known at completion (ledger rows are immutable). Entering overheads before completing avoids the difference. The benchmark deliberately enters them after.
- No partial dispatch or sales returns. The only reversal is cancelling the invoice with a credit note.
- No batch numbers, expiry or FEFO, and no work-in-progress stage.
- Offline works for taking orders only. Approvals, invoices and everything else need a connection. The customer and product lists are cached on the phone after the first online visit.
- Invoice PDF writes "Rs." because the built-in PDF fonts have no rupee glyph.
- No user-management screen (users are seeded) and no password change.
- Concurrency is handled with row locks inside transactions, but I only tested it single-user.
- Change `JWT_SECRET` and set `app.allow-reset=false` before any real deployment.

## How this was checked, honestly

Checked and passing:
- 24 unit tests for the money, GST, unit-conversion, variance and costing maths, and the MySQL schema on MySQL 8.
- The whole service layer, SQL included, through a 44-check run of the section 5 scenario against a real MySQL database.
- **Every screen and button**: 31 click-through tests (`frontend/tests`) drive the real React screens in a simulated browser (type, select, click) through the whole journey: login and sign-out, purchase, start and complete a production run, salesman order entry (steppers, carton button, offline save and resend), order verification, shortage handling (reduce, backorder, reject), GST invoice, PDF/WhatsApp/email buttons, dispatch, credit-note cancellation with stock reversal, payments, overheads and cost per packet, stock adjustments, masters, all 12 reports and their CSV/Excel/PDF export buttons, audit trail, owner dashboard, and what each role can and cannot see. They were run repeatedly against the real services and MySQL, with the role rules read straight from the controllers' `@PreAuthorize` annotations.
- A clean production build of the frontend.

**Not run in the environment this was written in:** the Maven build and the Spring wiring itself (security filter, JWT, controllers, and the PDF and Excel file contents), because Maven Central was not reachable there. The UI tests used a small stand-in HTTP server around the real services instead of Spring. If `mvn spring-boot:run` stops with a compile error on first run, that is where it will be; the fix should be small. Running `python3 scripts/benchmark.py` and `npm test` against the real backend closes this gap.

## Layout

```
backend/   Spring Boot. core/ = pure maths (no framework), service/ = business logic and SQL, web/ = REST + roles, db/migration/V1__schema.sql
frontend/  React PWA. pages/ per role, api.js = server calls + offline queue
scripts/   benchmark.py
docs/      design-note.md, demo-script.md
```
