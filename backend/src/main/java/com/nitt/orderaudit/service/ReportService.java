package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.core.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Auditor reports. Every report is a ReportTable so one code path serves the screen, CSV, Excel and PDF. */
@Service
public class ReportService {
    private final JdbcClient db;
    private final SettingsService settings;

    public ReportService(JdbcClient db, SettingsService settings) { this.db = db; this.settings = settings; }

    public static final List<String> NAMES = List.of("sales-register", "customer-sales", "product-sales", "gst-summary", "purchase-register",
            "stock-summary", "stock-ledger", "production", "cost-per-packet", "collections", "outstanding", "ageing");

    public ReportTable build(String name, LocalDate from, LocalDate to, Long itemId, String type) {
        return switch (name) {
            case "sales-register" -> salesRegister(from, to);
            case "customer-sales" -> customerSales(from, to);
            case "product-sales" -> productSales(from, to);
            case "gst-summary" -> gstSummary(from, to);
            case "purchase-register" -> purchaseRegister(from, to);
            case "stock-summary" -> stockSummary(from, to, type);
            case "stock-ledger" -> stockLedger(from, to, itemId);
            case "production" -> production(from, to);
            case "cost-per-packet" -> costPerPacket(from, to);
            case "collections" -> collections(from, to);
            case "outstanding" -> outstanding(to);
            case "ageing" -> ageing(to);
            default -> throw ApiException.notFound("Report " + name);
        };
    }

    // ---------------- sales ----------------
    private ReportTable salesRegister(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        BigDecimal tx = BigDecimal.ZERO, cg = tx, sg = tx, ig = tx, tot = tx;
        for (Map<String, Object> r : rows(db, "select i.invoice_no, i.invoice_date, c.name, c.gstin, i.place_of_supply, i.taxable_value, i.cgst, i.sgst, i.igst, i.total, i.status, i.dispatch_status "
                + "from invoice i join customer c on c.id = i.customer_id where i.invoice_date between :f and :t order by i.invoice_date, i.id", "f", f, "t", t)) {
            out.add(row(r.get("invoice_no"), date(r.get("invoice_date")).toString(), r.get("name"), nz(r.get("gstin")),
                    GstStates.code((String) r.get("place_of_supply")), r.get("taxable_value"), r.get("cgst"), r.get("sgst"), r.get("igst"), r.get("total"),
                    r.get("status"), r.get("dispatch_status")));
            if ("POSTED".equals(r.get("status"))) {
                tx = tx.add(dec(r.get("taxable_value"))); cg = cg.add(dec(r.get("cgst"))); sg = sg.add(dec(r.get("sgst")));
                ig = ig.add(dec(r.get("igst"))); tot = tot.add(dec(r.get("total")));
            }
        }
        out.add(row("Total (posted invoices)", "", "", "", "", tx, cg, sg, ig, tot, "", ""));
        return new ReportTable("Sales register " + f + " to " + t,
                List.of("Invoice no", "Date", "Customer", "GSTIN", "Place of supply", "Taxable value", "CGST", "SGST", "IGST", "Total", "Status", "Dispatch"), out);
    }

    private ReportTable customerSales(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows(db, "select c.name, count(*) as invoices, sum(i.taxable_value) as taxable, sum(i.cgst + i.sgst + i.igst) as tax, sum(i.total) as total "
                + "from invoice i join customer c on c.id = i.customer_id where i.status = 'POSTED' and i.invoice_date between :f and :t group by c.id, c.name order by total desc", "f", f, "t", t)) {
            out.add(row(r.get("name"), r.get("invoices"), r.get("taxable"), r.get("tax"), r.get("total")));
        }
        return new ReportTable("Customer-wise sales " + f + " to " + t, List.of("Customer", "Invoices", "Taxable value", "GST", "Total"), out);
    }

    private ReportTable productSales(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows(db, "select p.name, l.hsn_code, sum(l.qty) as qty, sum(l.taxable) as taxable, sum(l.cgst + l.sgst + l.igst) as tax, sum(l.total) as total "
                + "from invoice_line l join invoice i on i.id = l.invoice_id join item p on p.id = l.item_id "
                + "where i.status = 'POSTED' and i.invoice_date between :f and :t group by p.id, p.name, l.hsn_code order by total desc", "f", f, "t", t)) {
            out.add(row(r.get("name"), nz(r.get("hsn_code")), r.get("qty"), r.get("taxable"), r.get("tax"), r.get("total")));
        }
        return new ReportTable("Product-wise sales " + f + " to " + t, List.of("Product", "HSN", "Quantity", "Taxable value", "GST", "Total"), out);
    }

    /** Shaped like the GSTR-1 table 4 / 7 split (B2B vs B2C, rate-wise) with a GSTR-3B 3.1(a) total underneath. */
    private ReportTable gstSummary(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        BigDecimal tx = BigDecimal.ZERO, cg = tx, sg = tx, ig = tx;
        for (Map<String, Object> r : rows(db, "select case when c.gstin is null then 'B2C - unregistered (GSTR-1 table 7)' else 'B2B - registered (GSTR-1 table 4A)' end as supply, "
                + "l.gst_rate, count(distinct i.id) as invoices, sum(l.taxable) as taxable, sum(l.cgst) as cgst, sum(l.sgst) as sgst, sum(l.igst) as igst "
                + "from invoice_line l join invoice i on i.id = l.invoice_id join customer c on c.id = i.customer_id "
                + "where i.status = 'POSTED' and i.invoice_date between :f and :t group by supply, l.gst_rate order by supply, l.gst_rate", "f", f, "t", t)) {
            BigDecimal c1 = dec(r.get("cgst")), s1 = dec(r.get("sgst")), i1 = dec(r.get("igst"));
            out.add(row(r.get("supply"), r.get("gst_rate"), r.get("invoices"), r.get("taxable"), c1, s1, i1, c1.add(s1).add(i1)));
            tx = tx.add(dec(r.get("taxable"))); cg = cg.add(c1); sg = sg.add(s1); ig = ig.add(i1);
        }
        out.add(row("Outward taxable supplies (GSTR-3B 3.1(a))", "", "", tx, cg, sg, ig, cg.add(sg).add(ig)));
        for (Map<String, Object> r : rows(db, "select count(*) as n, coalesce(sum(taxable_value),0) as taxable, coalesce(sum(cgst),0) as cgst, coalesce(sum(sgst),0) as sgst, coalesce(sum(igst),0) as igst "
                + "from credit_note where cn_date between :f and :t", "f", f, "t", t)) {
            BigDecimal c1 = dec(r.get("cgst")), s1 = dec(r.get("sgst")), i1 = dec(r.get("igst"));
            out.add(row("For information: credit notes issued (cancelled invoices, not included above)", "", r.get("n"), r.get("taxable"), c1, s1, i1, c1.add(s1).add(i1)));
        }
        return new ReportTable("GST summary of outward supplies " + f + " to " + t,
                List.of("Section", "GST rate %", "Invoices", "Taxable value", "CGST", "SGST", "IGST", "Total tax"), out);
    }

    // ---------------- purchases ----------------
    private ReportTable purchaseRegister(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        BigDecimal taxable = BigDecimal.ZERO, gst = BigDecimal.ZERO;
        for (Map<String, Object> r : rows(db, "select p.purchase_no, p.purchase_date, s.name as supplier, s.gstin, p.supplier_invoice_no, i.name as item, pl.qty, pl.unit, pl.rate, pl.taxable, pl.gst_rate, pl.gst_amount "
                + "from purchase_line pl join purchase p on p.id = pl.purchase_id join supplier s on s.id = p.supplier_id join item i on i.id = pl.item_id "
                + "where p.purchase_date between :f and :t order by p.purchase_date, p.id, pl.id", "f", f, "t", t)) {
            out.add(row(r.get("purchase_no"), date(r.get("purchase_date")).toString(), r.get("supplier"), nz(r.get("gstin")), nz(r.get("supplier_invoice_no")),
                    r.get("item"), r.get("qty"), r.get("unit"), r.get("rate"), r.get("taxable"), r.get("gst_rate"), r.get("gst_amount")));
            taxable = taxable.add(dec(r.get("taxable"))); gst = gst.add(dec(r.get("gst_amount")));
        }
        out.add(row("Total", "", "", "", "", "", "", "", "", taxable, "", gst));
        return new ReportTable("Purchase register " + f + " to " + t,
                List.of("Purchase no", "Date", "Supplier", "GSTIN", "Supplier invoice", "Item", "Qty", "Unit", "Rate", "Taxable", "GST %", "GST"), out);
    }

    // ---------------- stock ----------------
    /** opening + receipts - issues +/- adjustments = closing, per item, for the period. */
    private ReportTable stockSummary(LocalDate f, LocalDate t, String type) {
        boolean filter = type != null && !type.isBlank();
        String sql = "select i.name, i.item_type, i.base_unit, i.avg_rate, "
                + "coalesce(sum(case when l.txn_date < :f and l.movement_type <> 'OPENING' then l.qty_in - l.qty_out "
                + "when l.movement_type = 'OPENING' and l.txn_date <= :t then l.qty_in - l.qty_out else 0 end),0) as opening, "
                + "coalesce(sum(case when l.txn_date between :f and :t and l.movement_type in ('PURCHASE','PRODUCTION_OUTPUT','DISPATCH_REVERSAL') then l.qty_in else 0 end),0) as receipts, "
                + "coalesce(sum(case when l.txn_date between :f and :t and l.movement_type in ('PRODUCTION_ISSUE','PACKAGING_ISSUE','DISPATCH') then l.qty_out else 0 end),0) as issues, "
                + "coalesce(sum(case when l.txn_date between :f and :t and l.movement_type = 'ADJUSTMENT' then l.qty_in - l.qty_out else 0 end),0) as adjustments, "
                + "coalesce(sum(case when l.txn_date <= :t then l.qty_in - l.qty_out else 0 end),0) as closing "
                + "from item i left join stock_ledger l on l.item_id = i.id where i.active = true " + (filter ? "and i.item_type = :ty " : "")
                + "group by i.id order by field(i.item_type,'RAW','PACKAGING','FINISHED'), i.name";
        List<Map<String, Object>> data = filter ? rows(db, sql, "f", f, "t", t, "ty", type) : rows(db, sql, "f", f, "t", t);
        List<List<Object>> out = new ArrayList<>();
        for (Map<String, Object> r : data) {
            BigDecimal closing = dec(r.get("closing"));
            out.add(row(r.get("name"), r.get("item_type"), r.get("base_unit"), r.get("opening"), r.get("receipts"), r.get("issues"), r.get("adjustments"),
                    closing, Money.round2(closing.multiply(dec(r.get("avg_rate"))))));
        }
        return new ReportTable("Stock summary " + f + " to " + t + (filter ? " (" + type + ")" : ""),
                List.of("Item", "Type", "Unit", "Opening", "Receipts", "Issues / sales", "Adjustments", "Closing", "Value at avg cost"), out);
    }

    private ReportTable stockLedger(LocalDate f, LocalDate t, Long itemId) {
        List<List<Object>> out = new ArrayList<>();
        if (itemId != null) {
            Map<String, Object> item = one(db, "Item", "select name from item where id = :i", "i", itemId);
            BigDecimal bf = dec(one(db, "Balance", "select coalesce(sum(qty_in - qty_out),0) as b from stock_ledger where item_id = :i and txn_date < :f", "i", itemId, "f", f).get("b"));
            out.add(row(f.toString(), item.get("name"), "Balance brought forward", "", "", "", bf, "", "", ""));
        }
        String sql = "select l.txn_date, i.name, l.movement_type, l.source_ref, l.qty_in, l.qty_out, l.balance_after, l.rate, l.value_amount, l.created_by "
                + "from stock_ledger l join item i on i.id = l.item_id where l.txn_date between :f and :t " + (itemId != null ? "and l.item_id = :i " : "") + "order by i.name, l.id";
        List<Map<String, Object>> data = itemId != null ? rows(db, sql, "f", f, "t", t, "i", itemId) : rows(db, sql, "f", f, "t", t);
        for (Map<String, Object> r : data) {
            out.add(row(date(r.get("txn_date")).toString(), r.get("name"), r.get("movement_type"), nz(r.get("source_ref")), r.get("qty_in"), r.get("qty_out"),
                    r.get("balance_after"), r.get("rate"), r.get("value_amount"), r.get("created_by")));
        }
        return new ReportTable("Stock ledger " + f + " to " + t, List.of("Date", "Item", "Movement", "Document", "In", "Out", "Balance", "Rate", "Value", "By"), out);
    }

    // ---------------- production ----------------
    private ReportTable production(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        BigDecimal tol = settings.tolerancePct();
        for (Map<String, Object> run : rows(db, "select r.id, r.run_no, r.run_date, p.name as product, r.status, r.expected_output, r.good_output, r.scrap_units, r.yield_variance_pct, r.yield_flagged "
                + "from production_run r join item p on p.id = r.product_id where r.run_date between :f and :t order by r.id", "f", f, "t", t)) {
            String runNo = (String) run.get("run_no"), d = date(run.get("run_date")).toString(), prod = (String) run.get("product");
            for (Map<String, Object> l : rows(db, "select i.name, i.base_unit, pl.planned_qty, pl.actual_qty, pl.variance_pct, pl.flagged, pl.cost "
                    + "from production_line pl join item i on i.id = pl.item_id where pl.run_id = :r order by pl.id", "r", run.get("id"))) {
                out.add(row(runNo, d, prod, l.get("name"), l.get("base_unit"), l.get("planned_qty"), l.get("actual_qty"),
                        l.get("variance_pct") == null ? "n/a" : l.get("variance_pct"), Boolean.TRUE.equals(l.get("flagged")) ? "FLAGGED" : "ok", l.get("cost")));
            }
            if (run.get("good_output") != null) {
                out.add(row(runNo, d, prod, "Finished packets (yield)", "PACKET", run.get("expected_output"), run.get("good_output"),
                        run.get("yield_variance_pct") == null ? "n/a" : run.get("yield_variance_pct"), Boolean.TRUE.equals(run.get("yield_flagged")) ? "FLAGGED" : "ok", ""));
                out.add(row(runNo, d, prod, "Damaged packaging written off (scrap)", "PCS", "", run.get("scrap_units"), "", "", ""));
            } else {
                out.add(row(runNo, d, prod, "Run still open: output not recorded", "", run.get("expected_output"), "", "", "OPEN", ""));
            }
        }
        return new ReportTable("Production: planned vs actual " + f + " to " + t + " (tolerance " + tol.stripTrailingZeros().toPlainString() + "%)",
                List.of("Run", "Date", "Product", "Item", "Unit", "Planned", "Actual", "Variance %", "Flag", "Cost"), out);
    }

    private ReportTable costPerPacket(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows(db, "select r.run_no, r.run_date, p.name, r.good_output, r.material_cost, r.labour_cost, r.power_cost, r.other_cost, r.total_cost, r.cost_per_packet, p.selling_price "
                + "from production_run r join item p on p.id = r.product_id where r.status = 'COMPLETED' and r.run_date between :f and :t order by r.id", "f", f, "t", t)) {
            Object margin = "", marginPct = "";
            if (r.get("cost_per_packet") != null && r.get("selling_price") != null) {
                BigDecimal sp = dec(r.get("selling_price")), m = sp.subtract(dec(r.get("cost_per_packet")));
                margin = Money.round2(m);
                marginPct = m.multiply(Money.HUNDRED).divide(sp, 2, RoundingMode.HALF_UP);
            }
            out.add(row(r.get("run_no"), date(r.get("run_date")).toString(), r.get("name"), r.get("good_output"), r.get("material_cost"), r.get("labour_cost"),
                    r.get("power_cost"), r.get("other_cost"), r.get("total_cost"), r.get("cost_per_packet") == null ? "" : Money.round2(dec(r.get("cost_per_packet"))),
                    r.get("selling_price"), margin, marginPct));
        }
        return new ReportTable("Cost per packet " + f + " to " + t + " (materials at weighted-average cost; overheads absorbed by good packets of the run)",
                List.of("Run", "Date", "Product", "Good packets", "Materials", "Labour", "Power / gas", "Other", "Total cost", "Cost per packet", "Selling price", "Margin per packet", "Margin %"), out);
    }

    // ---------------- receivables ----------------
    private ReportTable collections(LocalDate f, LocalDate t) {
        List<List<Object>> out = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> r : rows(db, "select p.receipt_no, p.pay_date, c.name, i.invoice_no, p.mode, p.reference, p.amount from payment p join customer c on c.id = p.customer_id "
                + "left join invoice i on i.id = p.invoice_id where p.pay_date between :f and :t order by p.pay_date, p.id", "f", f, "t", t)) {
            out.add(row(r.get("receipt_no"), date(r.get("pay_date")).toString(), r.get("name"), nz(r.get("invoice_no")), r.get("mode"), nz(r.get("reference")), r.get("amount")));
            total = total.add(dec(r.get("amount")));
        }
        out.add(row("Total collected", "", "", "", "", "", total));
        return new ReportTable("Payments and collections " + f + " to " + t, List.of("Receipt", "Date", "Customer", "Invoice", "Mode", "Reference", "Amount"), out);
    }

    private ReportTable outstanding(LocalDate asOn) {
        List<List<Object>> out = new ArrayList<>();
        BigDecimal ti = BigDecimal.ZERO, tp = BigDecimal.ZERO;
        for (Map<String, Object> r : rows(db, "select c.name, "
                + "coalesce((select sum(i.total) from invoice i where i.customer_id = c.id and i.status = 'POSTED' and i.invoice_date <= :t),0) as invoiced, "
                + "coalesce((select sum(p.amount) from payment p where p.customer_id = c.id and p.pay_date <= :t),0) as paid "
                + "from customer c where c.active = true order by c.name", "t", asOn)) {
            BigDecimal inv = dec(r.get("invoiced")), paid = dec(r.get("paid"));
            if (inv.signum() == 0 && paid.signum() == 0) continue;
            out.add(row(r.get("name"), inv, paid, inv.subtract(paid)));
            ti = ti.add(inv); tp = tp.add(paid);
        }
        out.add(row("Total", ti, tp, ti.subtract(tp)));
        return new ReportTable("Outstanding receivables as on " + asOn, List.of("Customer", "Invoiced", "Received", "Outstanding"), out);
    }

    /** Ageing by invoice date. Payments tied to an invoice reduce that invoice; on-account payments reduce the oldest invoices first. */
    private ReportTable ageing(LocalDate asOn) {
        Map<Long, List<Map<String, Object>>> open = new LinkedHashMap<>();
        for (Map<String, Object> r : rows(db, "select i.customer_id, i.invoice_date, i.total - coalesce((select sum(p.amount) from payment p where p.invoice_id = i.id and p.pay_date <= :t),0) as balance "
                + "from invoice i where i.status = 'POSTED' and i.invoice_date <= :t order by i.invoice_date, i.id", "t", asOn)) {
            open.computeIfAbsent(lng(r.get("customer_id")), k -> new ArrayList<>()).add(r);
        }
        Map<Long, BigDecimal> credit = new LinkedHashMap<>();
        for (Map<String, Object> r : rows(db, "select p.customer_id, sum(p.amount) as amt from payment p left join invoice i on i.id = p.invoice_id "
                + "where p.pay_date <= :t and (p.invoice_id is null or i.status <> 'POSTED') group by p.customer_id", "t", asOn)) {
            credit.put(lng(r.get("customer_id")), dec(r.get("amt")));
        }
        Map<Long, String> names = new LinkedHashMap<>();
        for (Map<String, Object> c : rows(db, "select id, name from customer order by name")) names.put(lng(c.get("id")), (String) c.get("name"));

        List<List<Object>> out = new ArrayList<>();
        BigDecimal[] grand = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        for (Map.Entry<Long, String> c : names.entrySet()) {
            List<Map<String, Object>> invs = open.get(c.getKey());
            if (invs == null) continue;
            BigDecimal cr = credit.getOrDefault(c.getKey(), BigDecimal.ZERO);
            BigDecimal[] b = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
            for (Map<String, Object> inv : invs) {
                BigDecimal bal = dec(inv.get("balance"));
                BigDecimal use = cr.min(bal.max(BigDecimal.ZERO));
                bal = bal.subtract(use); cr = cr.subtract(use);
                if (bal.signum() <= 0) continue;
                long days = ChronoUnit.DAYS.between(date(inv.get("invoice_date")), asOn);
                int idx = days <= 30 ? 0 : days <= 60 ? 1 : days <= 90 ? 2 : 3;
                b[idx] = b[idx].add(bal);
            }
            BigDecimal sum = b[0].add(b[1]).add(b[2]).add(b[3]);
            if (sum.signum() == 0) continue;
            out.add(row(c.getValue(), b[0], b[1], b[2], b[3], sum));
            for (int i = 0; i < 4; i++) grand[i] = grand[i].add(b[i]);
        }
        out.add(row("Total", grand[0], grand[1], grand[2], grand[3], grand[0].add(grand[1]).add(grand[2]).add(grand[3])));
        return new ReportTable("Receivables ageing as on " + asOn, List.of("Customer", "0-30 days", "31-60 days", "61-90 days", "Over 90 days", "Total outstanding"), out);
    }

    /** Null-tolerant row builder (List.of rejects nulls). */
    private static List<Object> row(Object... v) { return java.util.Arrays.asList(v); }

    private static String nz(Object o) { return o == null ? "" : o.toString(); }
}
