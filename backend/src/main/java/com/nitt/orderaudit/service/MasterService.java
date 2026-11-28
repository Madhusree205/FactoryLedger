package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.core.Unit;
import com.nitt.orderaudit.core.Units;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MasterService {
    private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
    private final JdbcClient db;
    private final StockService stock;
    private final AuditService audit;

    public MasterService(JdbcClient db, StockService stock, AuditService audit) {
        this.db = db; this.stock = stock; this.audit = audit;
    }

    public record CustomerReq(String name, String customerType, String gstin, String stateCode, String address, String phone, Long salesmanId) {}
    public record ItemReq(String code, String name, String itemType, String baseUnit, Integer packsPerCarton, String hsnCode,
                          BigDecimal gstRate, BigDecimal sellingPrice, BigDecimal reorderLevel, BigDecimal openingQty, BigDecimal openingRate) {}
    public record SupplierReq(String name, String gstin, String phone, String address) {}
    public record BomLineReq(Long itemId, BigDecimal qty, String unit, Boolean perPack) {}
    public record BomReq(Long productId, BigDecimal yieldPackets, List<BomLineReq> lines) {}

    // ---------- customers ----------
    public List<Map<String, Object>> customers(AuthUser u) {
        String base = "select c.*, s.full_name as salesman_name from customer c left join app_user s on s.id = c.salesman_id where c.active = true ";
        return "SALESMAN".equals(u.role())
                ? rows(db, base + "and (c.salesman_id = :u or c.salesman_id is null) order by c.name", "u", u.id())
                : rows(db, base + "order by c.name");
    }

    @Transactional
    public long createCustomer(CustomerReq r, AuthUser u) {
        require(r.name(), "Customer name");
        if (!"RETAILER".equals(r.customerType()) && !"DISTRIBUTOR".equals(r.customerType())) throw ApiException.bad("Customer type must be RETAILER or DISTRIBUTOR");
        String gstin = blankToNull(r.gstin());
        if (gstin != null) {
            gstin = gstin.toUpperCase();
            if (!GSTIN.matcher(gstin).matches()) throw ApiException.bad("GSTIN format is not valid");
            if (!gstin.substring(0, 2).equals(r.stateCode())) throw ApiException.bad("The first two digits of the GSTIN must match the state code");
        }
        require(r.stateCode(), "State code");
        long id = insert(db, "insert into customer(name, customer_type, gstin, state_code, address, phone, salesman_id) values (:n,:t,:g,:s,:a,:p,:sm)",
                "n", r.name().trim(), "t", r.customerType(), "g", gstin, "s", r.stateCode(), "a", r.address(), "p", r.phone(), "sm", r.salesmanId());
        audit.log("CUSTOMER", id, "CREATE", r.name(), u.username());
        return id;
    }

    public List<Map<String, Object>> salesmen() {
        return rows(db, "select id, full_name, username from app_user where role = 'SALESMAN' and active = true order by full_name");
    }

    @Transactional
    public void setCustomerPrice(long customerId, long itemId, BigDecimal price, AuthUser u) {
        if (price == null || price.signum() < 0) throw ApiException.bad("Price must be zero or more");
        update(db, "insert into customer_price(customer_id, item_id, price) values (:c,:i,:p) on duplicate key update price = :p",
                "c", customerId, "i", itemId, "p", price);
        audit.log("CUSTOMER_PRICE", customerId, "SET", "item " + itemId + " = " + price, u.username());
    }

    public List<Map<String, Object>> customerPrices(long customerId) {
        return rows(db, "select cp.item_id, i.name as item_name, i.selling_price as list_price, cp.price from customer_price cp "
                + "join item i on i.id = cp.item_id where cp.customer_id = :c", "c", customerId);
    }

    // ---------- items ----------
    public List<Map<String, Object>> items(String type) {
        return (type == null || type.isBlank())
                ? rows(db, "select * from item where active = true order by field(item_type,'FINISHED','RAW','PACKAGING'), name")
                : rows(db, "select * from item where active = true and item_type = :t order by name", "t", type);
    }

    @Transactional
    public long createItem(ItemReq r, AuthUser u) {
        require(r.code(), "Item code"); require(r.name(), "Item name");
        if (!List.of("RAW", "PACKAGING", "FINISHED").contains(r.itemType())) throw ApiException.bad("Item type must be RAW, PACKAGING or FINISHED");
        Units.parse(r.baseUnit());
        if ("FINISHED".equals(r.itemType()) && (r.sellingPrice() == null || r.gstRate() == null)) throw ApiException.bad("Finished goods need a selling price and GST rate");
        long id = insert(db, "insert into item(code, name, item_type, base_unit, packs_per_carton, hsn_code, gst_rate, selling_price, reorder_level) "
                + "values (:c,:n,:t,:u,:ppc,:h,:g,:sp,:rl)",
                "c", r.code().trim(), "n", r.name().trim(), "t", r.itemType(), "u", r.baseUnit().toUpperCase(), "ppc", r.packsPerCarton(),
                "h", r.hsnCode(), "g", r.gstRate() == null ? BigDecimal.ZERO : r.gstRate(), "sp", r.sellingPrice(),
                "rl", r.reorderLevel() == null ? BigDecimal.ZERO : r.reorderLevel());
        if (r.openingQty() != null && r.openingQty().signum() > 0) {
            stock.receive(id, LocalDate.now(), "OPENING", r.openingQty(), r.openingRate() == null ? BigDecimal.ZERO : r.openingRate(),
                    "OPENING", id, "OPENING", "Opening balance", u.username());
        }
        audit.log("ITEM", id, "CREATE", r.code() + " " + r.name(), u.username());
        return id;
    }

    // ---------- suppliers ----------
    public List<Map<String, Object>> suppliers() { return rows(db, "select * from supplier order by name"); }

    @Transactional
    public long createSupplier(SupplierReq r, AuthUser u) {
        require(r.name(), "Supplier name");
        long id = insert(db, "insert into supplier(name, gstin, phone, address) values (:n,:g,:p,:a)",
                "n", r.name().trim(), "g", blankToNull(r.gstin()), "p", r.phone(), "a", r.address());
        audit.log("SUPPLIER", id, "CREATE", r.name(), u.username());
        return id;
    }

    // ---------- BOM ----------
    public List<Map<String, Object>> boms() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> b : rows(db, "select b.id, b.product_id, p.name as product_name, b.yield_packets from bom b join item p on p.id = b.product_id order by p.name")) {
            Map<String, Object> m = new LinkedHashMap<>(b);
            m.put("lines", rows(db, "select bl.item_id, i.name as item_name, i.item_type, bl.qty, bl.unit, bl.per_pack from bom_line bl "
                    + "join item i on i.id = bl.item_id where bl.bom_id = :b order by field(i.item_type,'RAW','PACKAGING'), i.name", "b", b.get("id")));
            out.add(m);
        }
        return out;
    }

    /** Creates or replaces the BOM of a finished product. Replacing is audit-logged with the old recipe. */
    @Transactional
    public long saveBom(BomReq r, AuthUser u) {
        if (r.productId() == null || r.lines() == null || r.lines().isEmpty()) throw ApiException.bad("Choose a product and add at least one material");
        if (r.yieldPackets() == null || r.yieldPackets().signum() <= 0) throw ApiException.bad("Expected yield (packets per batch) must be greater than zero");
        one(db, "Finished product", "select id from item where id = :i and item_type = 'FINISHED'", "i", r.productId());
        String before = null;
        long bomId;
        var existing = opt(db, "select id, yield_packets from bom where product_id = :p", "p", r.productId());
        if (existing.isPresent()) {
            bomId = lng(existing.get().get("id"));
            before = "yield " + existing.get().get("yield_packets") + ", lines " + rows(db, "select item_id, qty, unit from bom_line where bom_id = :b", "b", bomId);
            update(db, "delete from bom_line where bom_id = :b", "b", bomId);
            update(db, "update bom set yield_packets = :y where id = :b", "y", r.yieldPackets(), "b", bomId);
        } else {
            bomId = insert(db, "insert into bom(product_id, yield_packets) values (:p,:y)", "p", r.productId(), "y", r.yieldPackets());
        }
        for (BomLineReq l : r.lines()) {
            Map<String, Object> item = one(db, "Item " + l.itemId(), "select item_type, base_unit, packs_per_carton from item where id = :i", "i", l.itemId());
            if ("FINISHED".equals(item.get("item_type"))) throw ApiException.bad("A finished product cannot be a BOM ingredient");
            // make sure the unit is convertible to the item's base unit now, not at production time
            Units.convert(BigDecimal.ONE, Units.parse(l.unit()), Unit.valueOf((String) item.get("base_unit")),
                    item.get("packs_per_carton") == null ? null : ((Number) item.get("packs_per_carton")).intValue());
            if (l.qty() == null || l.qty().signum() <= 0) throw ApiException.bad("BOM quantities must be greater than zero");
            insert(db, "insert into bom_line(bom_id, item_id, qty, unit, per_pack) values (:b,:i,:q,:u,:pp)",
                    "b", bomId, "i", l.itemId(), "q", l.qty(), "u", l.unit().toUpperCase(), "pp", Boolean.TRUE.equals(l.perPack()));
        }
        audit.log("BOM", bomId, before == null ? "CREATE" : "REPLACE", before == null ? "yield " + r.yieldPackets() : "was: " + before, u.username());
        return bomId;
    }

    public List<Map<String, Object>> states() { return GstStates.list(); }

    private static void require(String v, String what) {
        if (v == null || v.isBlank()) throw ApiException.bad(what + " is required");
    }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
