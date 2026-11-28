package com.nitt.orderaudit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.service.ApiException;
import com.nitt.orderaudit.service.DbUtil;
import com.nitt.orderaudit.service.ProductionService;
import com.nitt.orderaudit.service.ProductionService.CompleteReq;
import com.nitt.orderaudit.service.ProductionService.OverheadReq;
import com.nitt.orderaudit.service.ProductionService.QtyReq;
import com.nitt.orderaudit.service.ProductionService.StartReq;
import com.nitt.orderaudit.service.PurchaseService;
import com.nitt.orderaudit.service.PurchaseService.LineReq;
import com.nitt.orderaudit.service.PurchaseService.PurchaseReq;
import com.nitt.orderaudit.service.SalesService;
import com.nitt.orderaudit.service.SalesService.OrderLineReq;
import com.nitt.orderaudit.service.SalesService.OrderReq;
import com.nitt.orderaudit.service.SalesService.PaymentReq;
import com.nitt.orderaudit.service.SeedService;
import com.nitt.orderaudit.service.StockService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The section 5 benchmark, run through the real services and a real MySQL database (the one in application.properties;
 * it is wiped and reseeded first). Start MySQL before running `mvn test`.
 */
@SpringBootTest
class BenchmarkScenarioTest {
    @Autowired SeedService seed;
    @Autowired StockService stock;
    @Autowired PurchaseService purchases;
    @Autowired ProductionService production;
    @Autowired SalesService sales;
    @Autowired JdbcClient db;

    private static BigDecimal d(String s) { return new BigDecimal(s); }
    private static void same(String what, String expected, Object actual) {
        assertEquals(0, d(expected).compareTo(new BigDecimal(actual.toString())), what + ": expected " + expected + " but was " + actual);
    }
    private long id(String sql, String key, String value) { return DbUtil.lng(DbUtil.one(db, key, sql, "v", value).get("id")); }

    @Test
    void sectionFiveBenchmark() {
        seed.reset();
        AuthUser admin = new AuthUser(id("select id from app_user where username = :v", "admin", "admin"), "admin", "ADMIN", "Admin");
        AuthUser prod = new AuthUser(id("select id from app_user where username = :v", "prod", "prod"), "prod", "PRODUCTION", "Production");
        AuthUser salesA = new AuthUser(id("select id from app_user where username = :v", "a", "salesA"), "salesA", "SALESMAN", "Salesman A");
        AuthUser salesB = new AuthUser(id("select id from app_user where username = :v", "b", "salesB"), "salesB", "SALESMAN", "Salesman B");
        long flour = id("select id from item where code = :v", "i", "RM-FLOUR"), oil = id("select id from item where code = :v", "i", "RM-OIL");
        long spice = id("select id from item where code = :v", "i", "RM-SPICE"), pouch = id("select id from item where code = :v", "i", "PK-POUCH200");
        long carton = id("select id from item where code = :v", "i", "PK-CARTON20"), fg = id("select id from item where code = :v", "i", "FG-MURUKKU200");
        long retailerA = id("select id from customer where name = :v", "c", "Retailer A"), distB = id("select id from customer where name = :v", "c", "Distributor B");

        // 1. purchase 60 kg flour at 45
        purchases.create(new PurchaseReq(1L, "SI-1", null, List.of(new LineReq(flour, d("60"), "KG", d("45"), d("0")))), prod);

        // 2. start the run; 3. record output
        Map<String, Object> run = production.start(new StartReq(fg, null, null, List.of(new QtyReq(flour, d("40"), "KG"),
                new QtyReq(oil, d("10.5"), "L"), new QtyReq(spice, d("1.2"), "KG")), null), prod);
        long runId = DbUtil.lng(run.get("id"));
        run = production.complete(runId, new CompleteReq(d("188"), d("6"), List.of(new QtyReq(carton, d("9"), "PCS")), null), prod);
        same("flour closing", "120", stock.balance(flour));
        same("oil closing", "19.5", stock.balance(oil));
        same("pouches closing", "306", stock.balance(pouch));
        same("finished goods after run", "238", stock.balance(fg));
        same("yield variance", "-6.00", run.get("yield_variance_pct"));
        assertEquals(Boolean.TRUE, run.get("yield_flagged"));

        // 4-5. Retailer A: order, approve, invoice, dispatch
        long orderA = DbUtil.lng(sales.createOrder(new OrderReq("t-A", retailerA, List.of(new OrderLineReq(fg, d("150"), null, null)), null), salesA).get("id"));
        sales.approve(orderA, false, admin);
        Map<String, Object> inv = sales.createInvoice(orderA, admin);
        same("taxable", "7500", inv.get("taxable_value"));
        same("CGST", "187.50", inv.get("cgst"));
        same("SGST", "187.50", inv.get("sgst"));
        same("invoice total", "7875", inv.get("total"));
        sales.dispatch(DbUtil.lng(inv.get("id")), admin);
        same("finished goods after dispatch", "88", stock.balance(fg));

        // 6. Distributor B: shortage of 32, IGST if invoiced, dispatch blocked
        long orderB = DbUtil.lng(sales.createOrder(new OrderReq("t-B", distB, List.of(new OrderLineReq(fg, d("120"), null, null)), null), salesB).get("id"));
        same("shortage", "32", sales.shortages(orderB).get(0).get("shortage"));
        assertThrows(ApiException.class, () -> sales.approve(orderB, false, admin));
        sales.approve(orderB, true, admin);
        Map<String, Object> invB = sales.createInvoice(orderB, admin);
        same("IGST", "300", invB.get("igst"));
        assertThrows(ApiException.class, () -> sales.dispatch(DbUtil.lng(invB.get("id")), admin));
        same("finished goods unchanged", "88", stock.balance(fg));

        // 7. payment of 4000
        Map<String, Object> pay = sales.recordPayment(new PaymentReq(null, DbUtil.lng(inv.get("id")), d("4000"), "UPI", null, null), admin);
        same("Retailer A outstanding", "3875", pay.get("customer_outstanding"));

        // 8. overheads and cost per packet
        run = production.setOverheads(runId, new OverheadReq(d("1200"), d("600"), null), prod);
        same("total cost", "5855", run.get("total_cost"));
        same("cost per packet", "31.1436", run.get("cost_per_packet"));

        assertTrue(stock.reconcile().isEmpty(), "every ledger balance must reconcile");
    }
}
