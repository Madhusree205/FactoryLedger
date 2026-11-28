package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.core.GstCalculator;
import com.nitt.orderaudit.core.Money;
import com.nitt.orderaudit.core.TaxSplit;
import com.nitt.orderaudit.core.Unit;
import com.nitt.orderaudit.core.Units;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SalesService {
    private final JdbcClient db;
    private final StockService stock;
    private final SettingsService settings;
    private final AuditService audit;

    public SalesService(JdbcClient db, StockService stock, SettingsService settings, AuditService audit) {
        this.db = db; this.stock = stock; this.settings = settings; this.audit = audit;
    }

    public record OrderLineReq(Long itemId, BigDecimal qty, String unit, BigDecimal rate) {}
    public record OrderReq(String clientUuid, Long customerId, List<OrderLineReq> lines, String notes) {}
    public record EditReq(List<OrderLineReq> lines, String notes) {}

    // ================= orders =================

    @Transactional
    public Map<String, Object> createOrder(OrderReq r, AuthUser u) {
        if (r.clientUuid() != null && !r.clientUuid().isBlank()) {
            var existing = opt(db, "select id from sales_order where client_uuid = :c", "c", r.clientUuid());
            if (existing.isPresent()) return orderDetail(lng(existing.get().get("id")), u);
        }
        if (r.lines() == null || r.lines().isEmpty()) throw ApiException.bad("Add at least one product to the order");
        Map<String, Object> cust = one(db, "Customer", "select id, name, salesman_id from customer where id = :c and active = true", "c", r.customerId());
        long id = insert(db, "insert into sales_order(client_uuid, customer_id, salesman_id, status, notes) values (:cu,:c,:s,'SUBMITTED',:n)",
                "cu", blankToNull(r.clientUuid()), "c", r.customerId(), "s", u.id(), "n", r.notes());
        update(db, "update sales_order set order_no = :n where id = :i", "n", pad("ORD-", id, 5), "i", id);
        insertLines(id, r.customerId(), r.lines(), true);
        audit.log("ORDER", id, "CREATE", pad("ORD-", id, 5) + " for " + cust.get("name"), u.username());
        return orderDetail(id, u);
    }

    private void insertLines(long orderId, long customerId, List<OrderLineReq> lines, boolean priceFromList) {
        for (OrderLineReq l : lines) {
            if (l.qty() == null || l.qty().signum() <= 0) throw ApiException.bad("Quantities must be greater than zero");
            Map<String, Object> item = one(db, "Product " + l.itemId(), "select id, name, base_unit, packs_per_carton, selling_price from item where id = :i and item_type = 'FINISHED'", "i", l.itemId());
            Unit from = Units.parse(l.unit() == null ? (String) item.get("base_unit") : l.unit());
            BigDecimal qty = Units.convert(l.qty(), from, Unit.valueOf((String) item.get("base_unit")),
                    item.get("packs_per_carton") == null ? null : ((Number) item.get("packs_per_carton")).intValue());
            BigDecimal rate;
            if (l.rate() != null && !priceFromList) {
                rate = l.rate();
            } else {
                rate = opt(db, "select price from customer_price where customer_id = :c and item_id = :i", "c", customerId, "i", l.itemId())
                        .map(m -> dec(m.get("price"))).orElse(dec(item.get("selling_price")));
            }
            if (rate.signum() < 0) throw ApiException.bad("Rate cannot be negative");
            insert(db, "insert into sales_order_line(order_id, item_id, qty, rate) values (:o,:i,:q,:r)", "o", orderId, "i", l.itemId(), "q", qty, "r", rate);
        }
    }

    public List<Map<String, Object>> orders(AuthUser u, String status) {
        StringBuilder sql = new StringBuilder("select o.id, o.order_no, o.status, o.created_at, c.name as customer_name, s.full_name as salesman_name, "
                + "(select coalesce(sum(l.qty * l.rate),0) from sales_order_line l where l.order_id = o.id) as order_value, "
                + "(select i.invoice_no from invoice i where i.order_id = o.id order by i.id desc limit 1) as invoice_no "
                + "from sales_order o join customer c on c.id = o.customer_id join app_user s on s.id = o.salesman_id where 1=1 ");
        Object[] kv = new Object[0];
        if ("SALESMAN".equals(u.role())) { sql.append("and o.salesman_id = :u "); kv = new Object[]{"u", u.id()}; }
        if (status != null && !status.isBlank()) {
            sql.append("and o.status = :st ");
            kv = append(kv, "st", status);
        }
        sql.append("order by o.id desc limit 200");
        return rows(db, sql.toString(), kv);
    }

    public Map<String, Object> orderDetail(long id, AuthUser u) {
        Map<String, Object> o = new LinkedHashMap<>(one(db, "Order",
                "select o.*, c.name as customer_name, c.gstin, c.state_code, c.customer_type, s.full_name as salesman_name "
                + "from sales_order o join customer c on c.id = o.customer_id join app_user s on s.id = o.salesman_id where o.id = :i", "i", id));
        if ("SALESMAN".equals(u.role()) && lng(o.get("salesman_id")) != u.id()) throw new ApiException(HttpStatus.FORBIDDEN, "This is not your order");
        List<Map<String, Object>> lines = rows(db, "select l.id, l.item_id, i.name as item_name, i.base_unit as unit, l.qty, l.rate, round(l.qty * l.rate, 2) as amount "
                + "from sales_order_line l join item i on i.id = l.item_id where l.order_id = :o order by l.id", "o", id);
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> l : lines) {
            BigDecimal avail = stock.balance(lng(l.get("item_id")));
            l.put("available", avail);
            total = total.add(dec(l.get("amount")));
        }
        o.put("lines", lines);
        o.put("order_value", total);
        o.put("shortages", shortages(id));
        o.put("inter_state", !settings.companyState().equals(o.get("state_code")));
        o.put("invoice", opt(db, "select id, invoice_no, status, dispatch_status, total from invoice where order_id = :o order by id desc limit 1", "o", id).orElse(null));
        return o;
    }

    public List<Map<String, Object>> shortages(long orderId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows(db, "select l.item_id, i.name as item_name, sum(l.qty) as required from sales_order_line l "
                + "join item i on i.id = l.item_id where l.order_id = :o group by l.item_id, i.name", "o", orderId)) {
            BigDecimal avail = stock.balance(lng(r.get("item_id")));
            BigDecimal required = dec(r.get("required"));
            if (avail.compareTo(required) < 0) {
                Map<String, Object> m = new LinkedHashMap<>(r);
                m.put("available", avail);
                m.put("shortage", required.subtract(avail));
                out.add(m);
            }
        }
        return out;
    }

    @Transactional
    public Map<String, Object> editOrder(long id, EditReq r, AuthUser u) {
        Map<String, Object> o = lockOrder(id);
        String st = (String) o.get("status");
        if (!st.equals("SUBMITTED") && !st.equals("APPROVED")) throw new ApiException(HttpStatus.CONFLICT, "An order can only be edited before it is invoiced");
        if (r.lines() == null || r.lines().isEmpty()) throw ApiException.bad("An order needs at least one line");
        String before = rows(db, "select item_id, qty, rate from sales_order_line where order_id = :o", "o", id).toString();
        update(db, "delete from sales_order_line where order_id = :o", "o", id);
        insertLines(id, lng(o.get("customer_id")), r.lines(), false);
        if (r.notes() != null) update(db, "update sales_order set notes = :n where id = :i", "n", r.notes(), "i", id);
        audit.log("ORDER", id, "EDIT", "was " + before + " now " + rows(db, "select item_id, qty, rate from sales_order_line where order_id = :o", "o", id), u.username());
        return orderDetail(id, u);
    }

    @Transactional
    public Map<String, Object> approve(long id, boolean allowShortage, AuthUser u) {
        Map<String, Object> o = lockOrder(id);
        if (!"SUBMITTED".equals(o.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "Only a submitted order can be approved");
        List<Map<String, Object>> sh = shortages(id);
        if (!sh.isEmpty() && !allowShortage) {
            throw ApiException.conflict("Finished-goods stock does not cover this order", Map.of("shortages", sh));
        }
        update(db, "update sales_order set status = 'APPROVED', approved_by = :u, approved_at = now() where id = :i", "u", u.username(), "i", id);
        audit.log("ORDER", id, "APPROVE", sh.isEmpty() ? "stock ok" : "approved as backorder, shortage " + sh, u.username());
        return orderDetail(id, u);
    }

    @Transactional
    public Map<String, Object> reject(long id, String reason, AuthUser u) {
        Map<String, Object> o = lockOrder(id);
        if (!"SUBMITTED".equals(o.get("status")) && !"APPROVED".equals(o.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "This order can no longer be rejected");
        if (reason == null || reason.isBlank()) throw ApiException.bad("Give a reason so the salesman knows why");
        update(db, "update sales_order set status = 'REJECTED', reject_reason = :r where id = :i", "r", reason, "i", id);
        audit.log("ORDER", id, "REJECT", reason, u.username());
        return orderDetail(id, u);
    }

    // ================= invoices =================

    @Transactional
    public Map<String, Object> createInvoice(long orderId, AuthUser u) {
        Map<String, Object> o = lockOrder(orderId);
        if (!"APPROVED".equals(o.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "Approve the order before raising an invoice");
        Map<String, Object> cust = one(db, "Customer", "select * from customer where id = :c", "c", o.get("customer_id"));
        String pos = (String) cust.get("state_code");
        boolean inter = !settings.companyState().equals(pos);
        LocalDate today = LocalDate.now();
        String fy = GstCalculator.financialYear(today);
        int seq = nextNumber("INV", fy);
        String invNo = GstCalculator.documentNumber("INV", fy, seq);

        long invId = insert(db, "insert into invoice(invoice_no, fy, seq, order_id, customer_id, invoice_date, place_of_supply, inter_state, "
                + "taxable_value, cgst, sgst, igst, total, status, created_by) values (:no,:fy,:seq,:o,:c,:d,:pos,:inter,0,0,0,0,0,'POSTED',:u)",
                "no", invNo, "fy", fy, "seq", seq, "o", orderId, "c", o.get("customer_id"), "d", today, "pos", pos, "inter", inter, "u", u.username());

        BigDecimal taxable = BigDecimal.ZERO, cgst = BigDecimal.ZERO, sgst = BigDecimal.ZERO, igst = BigDecimal.ZERO;
        for (Map<String, Object> l : rows(db, "select l.item_id, l.qty, l.rate, i.hsn_code, i.gst_rate from sales_order_line l join item i on i.id = l.item_id where l.order_id = :o order by l.id", "o", orderId)) {
            BigDecimal qty = dec(l.get("qty")), rate = dec(l.get("rate")), gstRate = dec(l.get("gst_rate"));
            BigDecimal lineTaxable = Money.amount(qty, rate);
            TaxSplit t = GstCalculator.tax(lineTaxable, gstRate, inter);
            insert(db, "insert into invoice_line(invoice_id, item_id, hsn_code, qty, rate, taxable, gst_rate, cgst, sgst, igst, total) "
                    + "values (:inv,:i,:h,:q,:r,:t,:g,:cg,:sg,:ig,:tot)", "inv", invId, "i", l.get("item_id"), "h", l.get("hsn_code"), "q", qty, "r", rate,
                    "t", lineTaxable, "g", gstRate, "cg", t.cgst(), "sg", t.sgst(), "ig", t.igst(), "tot", lineTaxable.add(t.total()));
            taxable = taxable.add(lineTaxable); cgst = cgst.add(t.cgst()); sgst = sgst.add(t.sgst()); igst = igst.add(t.igst());
        }
        update(db, "update invoice set taxable_value = :t, cgst = :cg, sgst = :sg, igst = :ig, total = :tot where id = :i",
                "t", taxable, "cg", cgst, "sg", sgst, "ig", igst, "tot", taxable.add(cgst).add(sgst).add(igst), "i", invId);
        update(db, "update sales_order set status = 'INVOICED' where id = :i", "i", orderId);
        audit.log("INVOICE", invId, "CREATE", invNo + " total " + taxable.add(cgst).add(sgst).add(igst) + (inter ? " (IGST)" : " (CGST+SGST)"), u.username());
        return invoiceDetail(invId);
    }

    @Transactional
    public Map<String, Object> dispatch(long invoiceId, AuthUser u) {
        Map<String, Object> inv = one(db, "Invoice", "select * from invoice where id = :i for update", "i", invoiceId);
        if (!"POSTED".equals(inv.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "A cancelled invoice cannot be dispatched");
        if ("DISPATCHED".equals(inv.get("dispatch_status"))) throw new ApiException(HttpStatus.CONFLICT, "This invoice is already dispatched");
        List<Map<String, Object>> lines = rows(db, "select l.item_id, i.name as item_name, sum(l.qty) as qty from invoice_line l join item i on i.id = l.item_id "
                + "where l.invoice_id = :i group by l.item_id, i.name", "i", invoiceId);
        List<Map<String, Object>> short_ = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            BigDecimal avail = stock.balance(lng(l.get("item_id"))), need = dec(l.get("qty"));
            if (avail.compareTo(need) < 0) {
                Map<String, Object> m = new LinkedHashMap<>(l);
                m.put("available", avail); m.put("shortage", need.subtract(avail));
                short_.add(m);
            }
        }
        if (!short_.isEmpty()) throw ApiException.conflict("Cannot dispatch: finished-goods stock is short", Map.of("shortages", short_));
        for (Map<String, Object> l : lines) {
            stock.issue(lng(l.get("item_id")), LocalDate.now(), "DISPATCH", dec(l.get("qty")), "INVOICE", invoiceId, (String) inv.get("invoice_no"), null, u.username());
        }
        update(db, "update invoice set dispatch_status = 'DISPATCHED', dispatched_at = now() where id = :i", "i", invoiceId);
        update(db, "update sales_order set status = 'DISPATCHED' where id = :o", "o", inv.get("order_id"));
        audit.log("INVOICE", invoiceId, "DISPATCH", (String) inv.get("invoice_no"), u.username());
        return invoiceDetail(invoiceId);
    }

    @Transactional
    public Map<String, Object> cancelInvoice(long invoiceId, String reason, AuthUser u) {
        Map<String, Object> inv = one(db, "Invoice", "select * from invoice where id = :i for update", "i", invoiceId);
        if (!"POSTED".equals(inv.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "This invoice is already cancelled");
        if (reason == null || reason.isBlank()) throw ApiException.bad("A reason is required to cancel an invoice");
        String fy = GstCalculator.financialYear(LocalDate.now());
        int seq = nextNumber("CN", fy);
        String cnNo = GstCalculator.documentNumber("CN", fy, seq);
        insert(db, "insert into credit_note(cn_no, fy, seq, invoice_id, cn_date, reason, taxable_value, cgst, sgst, igst, total, created_by) "
                + "values (:no,:fy,:seq,:inv,:d,:r,:t,:cg,:sg,:ig,:tot,:u)", "no", cnNo, "fy", fy, "seq", seq, "inv", invoiceId, "d", LocalDate.now(), "r", reason,
                "t", inv.get("taxable_value"), "cg", inv.get("cgst"), "sg", inv.get("sgst"), "ig", inv.get("igst"), "tot", inv.get("total"), "u", u.username());
        if ("DISPATCHED".equals(inv.get("dispatch_status"))) {
            for (Map<String, Object> l : rows(db, "select item_id, qty_out, rate from stock_ledger where source_type = 'INVOICE' and source_id = :i and movement_type = 'DISPATCH'", "i", invoiceId)) {
                stock.receive(lng(l.get("item_id")), LocalDate.now(), "DISPATCH_REVERSAL", dec(l.get("qty_out")), dec(l.get("rate")),
                        "INVOICE", invoiceId, cnNo, "Credit note for " + inv.get("invoice_no"), u.username());
            }
        }
        update(db, "update invoice set status = 'CANCELLED' where id = :i", "i", invoiceId);
        update(db, "update sales_order set status = 'CANCELLED' where id = :o", "o", inv.get("order_id"));
        audit.log("INVOICE", invoiceId, "CANCEL", inv.get("invoice_no") + " -> " + cnNo + ": " + reason, u.username());
        return invoiceDetail(invoiceId);
    }

    public Map<String, Object> invoiceDetail(long id) {
        Map<String, Object> inv = new LinkedHashMap<>(one(db, "Invoice",
                "select i.*, c.name as customer_name, c.gstin as customer_gstin, c.address as customer_address, c.phone as customer_phone, o.order_no "
                + "from invoice i join customer c on c.id = i.customer_id join sales_order o on o.id = i.order_id where i.id = :i", "i", id));
        inv.put("lines", rows(db, "select l.*, p.name as item_name from invoice_line l join item p on p.id = l.item_id where l.invoice_id = :i order by l.id", "i", id));
        BigDecimal paid = dec(one(db, "Payments", "select coalesce(sum(amount),0) as s from payment where invoice_id = :i", "i", id).get("s"));
        inv.put("paid", paid);
        inv.put("balance", "CANCELLED".equals(inv.get("status")) ? BigDecimal.ZERO : dec(inv.get("total")).subtract(paid));
        inv.put("place_of_supply_name", GstStates.name((String) inv.get("place_of_supply")));
        inv.put("credit_note", opt(db, "select cn_no, cn_date, reason, total from credit_note where invoice_id = :i", "i", id).orElse(null));
        return inv;
    }

    public List<Map<String, Object>> invoices() {
        return rows(db, "select i.id, i.invoice_no, i.invoice_date, i.customer_id, c.name as customer_name, i.taxable_value, i.cgst, i.sgst, i.igst, i.total, i.status, i.dispatch_status, "
                + "(select coalesce(sum(p.amount),0) from payment p where p.invoice_id = i.id) as paid "
                + "from invoice i join customer c on c.id = i.customer_id order by i.id desc limit 200");
    }

    // ================= payments =================

    public record PaymentReq(Long customerId, Long invoiceId, BigDecimal amount, String mode, String reference, LocalDate payDate) {}

    @Transactional
    public Map<String, Object> recordPayment(PaymentReq r, AuthUser u) {
        if (r.amount() == null || r.amount().signum() <= 0) throw ApiException.bad("Payment amount must be greater than zero");
        if (!List.of("CASH", "UPI", "BANK", "CHEQUE").contains(r.mode())) throw ApiException.bad("Payment mode must be CASH, UPI, BANK or CHEQUE");
        Long customerId = r.customerId();
        if (r.invoiceId() != null) {
            Map<String, Object> inv = one(db, "Invoice", "select id, customer_id, status, total from invoice where id = :i for update", "i", r.invoiceId());
            if (!"POSTED".equals(inv.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "Cannot record a payment against a cancelled invoice");
            customerId = lng(inv.get("customer_id"));
            BigDecimal paid = dec(one(db, "Payments", "select coalesce(sum(amount),0) as s from payment where invoice_id = :i", "i", r.invoiceId()).get("s"));
            BigDecimal balance = dec(inv.get("total")).subtract(paid);
            if (r.amount().compareTo(balance) > 0) throw ApiException.bad("Payment exceeds the invoice balance of " + balance.toPlainString());
        }
        if (customerId == null) throw ApiException.bad("Choose a customer or an invoice");
        one(db, "Customer", "select id from customer where id = :c", "c", customerId);
        long id = insert(db, "insert into payment(customer_id, invoice_id, pay_date, amount, mode, reference, created_by) values (:c,:i,:d,:a,:m,:ref,:u)",
                "c", customerId, "i", r.invoiceId(), "d", r.payDate() == null ? LocalDate.now() : r.payDate(), "a", r.amount(), "m", r.mode(), "ref", r.reference(), "u", u.username());
        update(db, "update payment set receipt_no = :n where id = :i", "n", pad("RCT-", id, 5), "i", id);
        audit.log("PAYMENT", id, "CREATE", pad("RCT-", id, 5) + " " + r.amount() + " " + r.mode(), u.username());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("receipt_no", pad("RCT-", id, 5));
        out.put("customer_outstanding", customerOutstanding(customerId));
        return out;
    }

    public BigDecimal customerOutstanding(long customerId) {
        BigDecimal invoiced = dec(one(db, "Invoices", "select coalesce(sum(total),0) as s from invoice where customer_id = :c and status = 'POSTED'", "c", customerId).get("s"));
        BigDecimal paid = dec(one(db, "Payments", "select coalesce(sum(amount),0) as s from payment where customer_id = :c", "c", customerId).get("s"));
        return invoiced.subtract(paid);
    }

    public List<Map<String, Object>> payments() {
        return rows(db, "select p.id, p.receipt_no, p.pay_date, c.name as customer_name, i.invoice_no, p.amount, p.mode, p.reference "
                + "from payment p join customer c on c.id = p.customer_id left join invoice i on i.id = p.invoice_id order by p.id desc limit 200");
    }

    public List<Map<String, Object>> outstanding() {
        return rows(db, "select c.id, c.name, "
                + "coalesce((select sum(total) from invoice i where i.customer_id = c.id and i.status = 'POSTED'),0) as invoiced, "
                + "coalesce((select sum(amount) from payment p where p.customer_id = c.id),0) as paid "
                + "from customer c where c.active = true order by c.name").stream().peek(r ->
                        r.put("outstanding", dec(r.get("invoiced")).subtract(dec(r.get("paid"))))).toList();
    }

    public List<Map<String, Object>> mySales(AuthUser u) {
        return rows(db, "select c.name as customer_name, count(distinct o.id) as orders, coalesce(sum(l.qty * l.rate),0) as value "
                + "from sales_order o join customer c on c.id = o.customer_id join sales_order_line l on l.order_id = o.id "
                + "where o.salesman_id = :u and o.status not in ('REJECTED','CANCELLED') group by c.id, c.name order by value desc", "u", u.id());
    }

    // ================= helpers =================

    private Map<String, Object> lockOrder(long id) {
        return one(db, "Order", "select * from sales_order where id = :i for update", "i", id);
    }

    private int nextNumber(String type, String fy) {
        update(db, "insert ignore into doc_counter(doc_type, fy, last_no) values (:t,:f,0)", "t", type, "f", fy);
        int cur = ((Number) one(db, "Counter", "select last_no from doc_counter where doc_type = :t and fy = :f for update", "t", type, "f", fy).get("last_no")).intValue();
        update(db, "update doc_counter set last_no = :n where doc_type = :t and fy = :f", "n", cur + 1, "t", type, "f", fy);
        return cur + 1;
    }

    private static Object[] append(Object[] a, Object... more) {
        Object[] r = new Object[a.length + more.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(more, 0, r, a.length, more.length);
        return r;
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
