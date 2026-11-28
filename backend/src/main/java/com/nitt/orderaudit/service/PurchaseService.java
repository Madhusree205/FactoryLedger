package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.core.Money;
import com.nitt.orderaudit.core.Unit;
import com.nitt.orderaudit.core.Units;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PurchaseService {
    private final JdbcClient db;
    private final StockService stock;
    private final AuditService audit;

    public PurchaseService(JdbcClient db, StockService stock, AuditService audit) {
        this.db = db; this.stock = stock; this.audit = audit;
    }

    public record LineReq(Long itemId, BigDecimal qty, String unit, BigDecimal rate, BigDecimal gstRate) {}
    public record PurchaseReq(Long supplierId, String supplierInvoiceNo, LocalDate purchaseDate, List<LineReq> lines) {}

    /** Records a purchase and posts one PURCHASE ledger receipt per line, converting to the item's base unit. */
    @Transactional
    public Map<String, Object> create(PurchaseReq r, AuthUser u) {
        if (r.lines() == null || r.lines().isEmpty()) throw ApiException.bad("Add at least one item to the purchase");
        one(db, "Supplier", "select id from supplier where id = :s", "s", r.supplierId());
        LocalDate date = r.purchaseDate() == null ? LocalDate.now() : r.purchaseDate();

        long id = insert(db, "insert into purchase(supplier_id, supplier_invoice_no, purchase_date, taxable_total, gst_total, total, created_by) "
                + "values (:s,:inv,:d,0,0,0,:u)", "s", r.supplierId(), "inv", r.supplierInvoiceNo(), "d", date, "u", u.username());
        String no = pad("PUR-", id, 5);
        update(db, "update purchase set purchase_no = :n where id = :i", "n", no, "i", id);

        BigDecimal taxableTotal = BigDecimal.ZERO, gstTotal = BigDecimal.ZERO;
        for (LineReq l : r.lines()) {
            if (l.qty() == null || l.qty().signum() <= 0 || l.rate() == null || l.rate().signum() < 0)
                throw ApiException.bad("Each line needs a quantity above zero and a valid rate");
            Map<String, Object> item = one(db, "Item " + l.itemId(), "select id, item_type, base_unit, packs_per_carton from item where id = :i", "i", l.itemId());
            if ("FINISHED".equals(item.get("item_type"))) throw ApiException.bad("Finished goods are produced, not purchased");
            Unit from = Units.parse(l.unit() == null ? (String) item.get("base_unit") : l.unit());
            Unit base = Unit.valueOf((String) item.get("base_unit"));
            Integer ppc = item.get("packs_per_carton") == null ? null : ((Number) item.get("packs_per_carton")).intValue();
            BigDecimal qtyBase = Units.convert(l.qty(), from, base, ppc);
            BigDecimal taxable = Money.amount(l.qty(), l.rate());
            BigDecimal gstRate = l.gstRate() == null ? BigDecimal.ZERO : l.gstRate();
            BigDecimal gst = Money.round2(taxable.multiply(gstRate).divide(Money.HUNDRED, 6, RoundingMode.HALF_UP));
            // rate per BASE unit, derived from the line value so unit conversion never changes the money
            BigDecimal rateBase = taxable.divide(qtyBase, 4, RoundingMode.HALF_UP);

            insert(db, "insert into purchase_line(purchase_id, item_id, qty, unit, qty_base, rate, taxable, gst_rate, gst_amount) "
                    + "values (:p,:i,:q,:u,:qb,:r,:t,:g,:ga)", "p", id, "i", l.itemId(), "q", l.qty(), "u", from.name(), "qb", qtyBase,
                    "r", l.rate(), "t", taxable, "g", gstRate, "ga", gst);
            stock.receive(l.itemId(), date, "PURCHASE", qtyBase, rateBase, "PURCHASE", id, no, null, u.username());
            taxableTotal = taxableTotal.add(taxable);
            gstTotal = gstTotal.add(gst);
        }
        update(db, "update purchase set taxable_total = :t, gst_total = :g, total = :tt where id = :i",
                "t", taxableTotal, "g", gstTotal, "tt", taxableTotal.add(gstTotal), "i", id);
        audit.log("PURCHASE", id, "CREATE", no + " total " + taxableTotal.add(gstTotal), u.username());
        return get(id);
    }

    public Map<String, Object> get(long id) {
        Map<String, Object> p = new LinkedHashMap<>(one(db, "Purchase",
                "select p.*, s.name as supplier_name from purchase p join supplier s on s.id = p.supplier_id where p.id = :i", "i", id));
        p.put("lines", rows(db, "select pl.*, i.name as item_name from purchase_line pl join item i on i.id = pl.item_id where pl.purchase_id = :i", "i", id));
        return p;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        out.addAll(rows(db, "select p.id, p.purchase_no, p.purchase_date, s.name as supplier_name, p.supplier_invoice_no, p.total "
                + "from purchase p join supplier s on s.id = p.supplier_id order by p.id desc limit 100"));
        return out;
    }
}
