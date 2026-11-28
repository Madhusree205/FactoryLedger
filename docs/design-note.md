# Design note

## 1. Data model

```mermaid
erDiagram
    ITEM ||--o{ STOCK_LEDGER : "every movement"
    ITEM ||--o| BOM : "finished product has one"
    BOM ||--|{ BOM_LINE : contains
    ITEM ||--o{ BOM_LINE : "ingredient"
    SUPPLIER ||--o{ PURCHASE : supplies
    PURCHASE ||--|{ PURCHASE_LINE : has
    ITEM ||--o{ PRODUCTION_RUN : "product"
    PRODUCTION_RUN ||--|{ PRODUCTION_LINE : "planned vs actual"
    CUSTOMER ||--o{ SALES_ORDER : places
    APP_USER ||--o{ SALES_ORDER : "taken by"
    SALES_ORDER ||--|{ SALES_ORDER_LINE : has
    SALES_ORDER ||--o| INVOICE : "becomes"
    INVOICE ||--|{ INVOICE_LINE : has
    INVOICE ||--o| CREDIT_NOTE : "cancelled by"
    CUSTOMER ||--o{ PAYMENT : pays
    INVOICE ||--o{ PAYMENT : "settled by"
    STOCK_LEDGER }o--|| PURCHASE : "source"
    STOCK_LEDGER }o--|| PRODUCTION_RUN : "source"
    STOCK_LEDGER }o--|| INVOICE : "source"
```

`item` holds raw materials, packaging and finished goods (type column), so the ledger has one clean foreign key and a new pack size is just a new item. `stock_ledger` rows point to their source document by `source_type`, `source_id` and the readable `source_ref` (for example `RUN-00001`, `INV/2026-27/0001`). `audit_log` is append-only. `doc_counter` gives gap-free numbers per document type and financial year.

Money is `DECIMAL(14,2)`, rates `DECIMAL(14,4)`, quantities `DECIMAL(14,3)`, and Java uses `BigDecimal` throughout. Nothing is a float.

## 2. How stock and BOM consumption are computed

**Stock is the ledger.** A balance is always `SUM(qty_in - qty_out)` over `stock_ledger` for the item. Nobody overwrites a number. All movements go through one class (`StockService`), which locks the item row, reads the balance with a locking read, refuses to go negative, and inserts an immutable row. `balance_after` is stored on each row only for readability, and `/api/admin/reconcile` checks it still agrees with the sum.

| Event | Ledger movement |
| --- | --- |
| Purchase | `PURCHASE` in, at the purchase rate converted to the item's base unit |
| Start of run | `PRODUCTION_ISSUE` out for each raw material, at weighted-average cost |
| Completion | `PACKAGING_ISSUE` out per packaging item; `PRODUCTION_OUTPUT` in for good packets |
| Dispatch | `DISPATCH` out per invoice line |
| Cancelled invoice | `DISPATCH_REVERSAL` in, at the original dispatch cost, if goods had left |
| Count difference | `ADJUSTMENT` in or out, reason required |

**BOM and variance.** A BOM is the recipe for one batch plus the expected yield. For a run of *n* batches, planned quantity = BOM quantity (converted to the item's base unit) × *n*, and expected output = yield × *n*. The supervisor enters what was really issued; the run stores planned and actual per line. `variance % = (actual - planned) / planned × 100`, and a line is flagged when its absolute value is strictly greater than the tolerance (default 3%). Yield is checked the same way against good packets. The whole run and its ledger rows are written in one database transaction.

**Units.** Each item has a base unit. Quantities entered in another unit of the same family (kg/g, L/ml) are converted on the way in; CARTON and PACKET convert through the product's packets-per-carton. Converting between unrelated units (kg to L) is rejected.

## 3. Costing and valuation

- **Method: moving weighted average** per item, recalculated on each receipt (`new avg = (old qty × old avg + received qty × rate) / total qty`). Issues leave at the current average. This is simple, suits bulk materials, and is not skewed by one unusual purchase.
- **Run cost** = sum of issued materials and packaging (quantity × average rate at the moment of issue) + labour + power/gas + other overheads.
- **Overhead rule:** overheads are entered per run and absorbed fully by that run's good packets, so **cost per packet = run cost / good packets**. Margin = selling price - cost per packet.
- Finished goods enter stock at the run's cost per packet at completion and then follow the same weighted average.
- Worked example (benchmark): flour 43.125 average, run cost 4,055.00 materials + 1,800.00 overheads = 5,855.00; / 188 = 31.1436.

## 4. Audit trail and controls

Posted invoices are never edited or deleted; cancelling issues a credit note and, if needed, a stock reversal. Order edits, approvals, rejections, invoices, dispatches, payments, production starts and completions, overhead changes, recipe changes, stock adjustments and master-data creation write an audit row with user, time and a plain-language detail. Roles are enforced per endpoint on the server.

## 5. Extending it (the interview change)

*"Add a 500 g pack sharing the same BOM"*: create the 500 g item (finished, its own price and HSN) and let it reference the existing recipe. The smallest change is to drop the `UNIQUE` on `bom.product_id`, add `item.bom_id`, and make a run's expected yield scale by pack size; production, ledger, invoicing and reports already work per item.
