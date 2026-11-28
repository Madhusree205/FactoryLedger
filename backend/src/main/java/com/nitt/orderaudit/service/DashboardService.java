package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {
    private final JdbcClient db;
    private final StockService stock;
    private final ProductionService production;
    private final SalesService sales;

    public DashboardService(JdbcClient db, StockService stock, ProductionService production, SalesService sales) {
        this.db = db; this.stock = stock; this.production = production; this.sales = sales;
    }

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orders_today", rows(db, "select status, count(*) as n from sales_order where date(created_at) = curdate() group by status"));
        m.put("orders_pending_approval", one(db, "Count", "select count(*) as n from sales_order where status = 'SUBMITTED'").get("n"));
        m.put("invoiced_today", one(db, "Sum", "select coalesce(sum(total),0) as s from invoice where invoice_date = curdate() and status = 'POSTED'").get("s"));
        m.put("stock", stock.balances(null));
        m.put("variance_alerts", production.alerts());
        m.put("cost_per_packet", rows(db, "select p.name as product, r.run_no, r.cost_per_packet, p.selling_price from production_run r join item p on p.id = r.product_id "
                + "where r.id in (select max(id) from production_run where status = 'COMPLETED' group by product_id)"));
        List<Map<String, Object>> out = sales.outstanding();
        BigDecimal total = out.stream().map(r -> dec(r.get("outstanding"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        m.put("outstanding_total", total);
        m.put("outstanding", out.stream().filter(r -> dec(r.get("outstanding")).signum() != 0).toList());
        return m;
    }
}
