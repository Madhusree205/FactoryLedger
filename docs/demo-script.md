# Demo video script (8 minutes max)

Record two windows side by side: a phone-sized browser window for the salesman, a desktop window for everyone else. Reset first: `python3 scripts/benchmark.py` once, or `POST /api/admin/reset`, then reload.

| Time | Show | Say |
| --- | --- | --- |
| 0:00 | Login page, then Stock page as `prod` | The seed data: flour 100 kg, oil 30 L, pouches 500, finished 50 packets. |
| 0:30 | Purchases as `prod`: 60 kg flour at 45 | Purchase posts to the ledger. Flour average cost becomes 43.125. |
| 1:15 | Production, Start a run. Issue 40 kg flour, **10.5 L oil**, 1.2 kg spice | Oil is 0.5 L over, so the screen flags +5% before saving. |
| 2:00 | Open the run, Record output: 188 good, 6 damaged, 9 cartons | Expected 200, actual 188, -6%, flagged. Stock now: flour 120, oil 19.5, pouches 306, finished 238. |
| 3:00 | Stock ledger: open the finished-goods ledger | Every row names its source run. |
| 3:20 | **Phone view**, `salesA`: customer Retailer A, 150 packets, send | Under a minute; the salesman never types a price. Optionally switch the browser offline first to show "saved on this phone", then back online. |
| 4:00 | Admin, Orders: verify, approve, raise GST invoice, view PDF, dispatch | CGST 187.50 + SGST 187.50, total 7,875. Finished goods 88. |
| 5:00 | **Phone view**, `salesB`: Distributor B, 120 packets | Karnataka, so IGST. |
| 5:20 | Admin: the stock check shows **short by 32**; approve is refused | Options: reduce to 88, backorder, or reject. Show Approve as backorder, invoice with IGST, and Record dispatch being refused. |
| 6:00 | Payments: record 4,000 against Retailer A's invoice | Outstanding 3,875. |
| 6:20 | Production run: overheads labour 1,200, power 600 | Cost per packet 31.14, margin 18.86. Explain weighted average and the overhead rule. |
| 7:00 | Reports: sales register, GST summary, stock summary, production, outstanding; export one to Excel | Auditor view, logged in as `accountant`. Show the Audit trail tab. |
| 7:45 | Owner dashboard | Variance alerts, stock, cost per packet, dues. |
