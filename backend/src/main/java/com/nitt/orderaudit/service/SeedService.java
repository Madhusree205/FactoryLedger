package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class SeedService {
    private static final List<String> TABLES_IN_DELETE_ORDER = List.of("audit_log", "payment", "credit_note", "invoice_line", "invoice",
            "sales_order_line", "sales_order", "production_line", "production_run", "purchase_line", "purchase", "stock_ledger",
            "bom_line", "bom", "customer_price", "customer", "supplier", "item", "doc_counter", "setting", "app_user");

    private final JdbcClient db;
    private final StockService stock;
    private final PasswordEncoder encoder;

    public SeedService(JdbcClient db, StockService stock, PasswordEncoder encoder) {
        this.db = db; this.stock = stock; this.encoder = encoder;
    }

    public boolean isEmpty() {
        return ((Number) one(db, "Count", "select count(*) as n from app_user").get("n")).intValue() == 0;
    }

    public void reset() {
        for (String t : TABLES_IN_DELETE_ORDER) {
            update(db, "delete from " + t);
            update(db, "alter table " + t + " auto_increment = 1");
        }
        seed();
    }

    public void seed() {
        long salesA = user("salesA", "sales123", "Salesman A", "SALESMAN");
        long salesB = user("salesB", "sales123", "Salesman B", "SALESMAN");
        user("admin", "admin123", "Factory Admin", "ADMIN");
        user("prod", "prod123", "Production Supervisor", "PRODUCTION");
        user("accountant", "acc123", "Accountant", "ACCOUNTANT");
        user("owner", "owner123", "Owner", "OWNER");

        setting("company_name", "Madurai Murukku Works (Demo)");
        setting("company_gstin", "33AAAAA0000A1Z5");
        setting("company_state_code", "33");
        setting("company_address", "12 Industrial Estate, Tiruchirappalli, Tamil Nadu 620015");
        setting("variance_tolerance_pct", "3");

        long flour = item("RM-FLOUR", "Flour", "RAW", "KG", null, null, "0", null);
        long oil = item("RM-OIL", "Cooking oil", "RAW", "L", null, null, "0", null);
        long spice = item("RM-SPICE", "Salt and spice mix", "RAW", "KG", null, null, "0", null);
        long pouch = item("PK-POUCH200", "200 g pouch", "PACKAGING", "PCS", null, null, "0", null);
        long carton = item("PK-CARTON20", "Carton (holds 20 packets)", "PACKAGING", "PCS", null, null, "0", null);
        long murukku = item("FG-MURUKKU200", "Murukku 200 g", "FINISHED", "PACKET", 20, "21069099", "5", "50.00");
        update(db, "update item set reorder_level = 30 where id = :i", "i", flour);
        update(db, "update item set reorder_level = 10 where id = :i", "i", oil);
        update(db, "update item set reorder_level = 2 where id = :i", "i", spice);
        update(db, "update item set reorder_level = 200 where id = :i", "i", pouch);
        update(db, "update item set reorder_level = 10 where id = :i", "i", carton);
        update(db, "update item set reorder_level = 100 where id = :i", "i", murukku);

        LocalDate open = LocalDate.now().withDayOfMonth(1);
        opening(flour, open, "100", "42");
        opening(oil, open, "30", "140");
        opening(spice, open, "5", "200");
        opening(pouch, open, "500", "2.50");
        opening(carton, open, "30", "15");
        opening(murukku, open, "50", "30");

        long bom = insert(db, "insert into bom(product_id, yield_packets) values (:p, 200)", "p", murukku);
        bomLine(bom, flour, "40", "KG", false);
        bomLine(bom, oil, "10", "L", false);
        bomLine(bom, spice, "1.2", "KG", false);
        bomLine(bom, pouch, "200", "PCS", true);
        bomLine(bom, carton, "10", "PCS", false);

        insert(db, "insert into customer(name, customer_type, gstin, state_code, address, phone, salesman_id) values "
                + "('Retailer A', 'RETAILER', '33BBBBB1111B1Z5', '33', 'Trichy, Tamil Nadu', '9840000001', :a)", "a", salesA);
        insert(db, "insert into customer(name, customer_type, gstin, state_code, address, phone, salesman_id) values "
                + "('Distributor B', 'DISTRIBUTOR', '29CCCCC2222C1Z5', '29', 'Bengaluru, Karnataka', '9845000002', :b)", "b", salesB);
        insert(db, "insert into supplier(name, gstin, phone, address) values ('Sri Lakshmi Flour Mills', '33DDDDD3333D1Z5', '9840000010', 'Salem, Tamil Nadu')");
        insert(db, "insert into supplier(name, gstin, phone, address) values ('Annapoorna Oils and Spices', '33EEEEE4444E1Z5', '9840000011', 'Erode, Tamil Nadu')");
    }

    private long user(String username, String password, String fullName, String role) {
        return insert(db, "insert into app_user(username, password_hash, full_name, role) values (:u,:p,:f,:r)",
                "u", username, "p", encoder.encode(password), "f", fullName, "r", role);
    }

    private void setting(String k, String v) {
        update(db, "insert into setting(setting_key, setting_value) values (:k,:v)", "k", k, "v", v);
    }

    private long item(String code, String name, String type, String unit, Integer ppc, String hsn, String gst, String price) {
        return insert(db, "insert into item(code, name, item_type, base_unit, packs_per_carton, hsn_code, gst_rate, selling_price) values (:c,:n,:t,:u,:p,:h,:g,:sp)",
                "c", code, "n", name, "t", type, "u", unit, "p", ppc, "h", hsn, "g", new BigDecimal(gst), "sp", price == null ? null : new BigDecimal(price));
    }

    private void opening(long itemId, LocalDate date, String qty, String rate) {
        stock.receive(itemId, date, "OPENING", new BigDecimal(qty), new BigDecimal(rate), "OPENING", itemId, "OPENING", "Opening balance", "system");
    }

    private void bomLine(long bom, long item, String qty, String unit, boolean perPack) {
        insert(db, "insert into bom_line(bom_id, item_id, qty, unit, per_pack) values (:b,:i,:q,:u,:pp)",
                "b", bom, "i", item, "q", new BigDecimal(qty), "u", unit, "pp", perPack);
    }
}
