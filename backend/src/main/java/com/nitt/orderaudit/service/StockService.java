package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.core.CostingCalculator;
import com.nitt.orderaudit.core.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StockService {
    private final JdbcClient db;

    public StockService(JdbcClient db) { this.db = db; }

    public record Posting(long ledgerId, BigDecimal rate, BigDecimal balanceAfter) {}

    public BigDecimal balance(long itemId) {
        return db.sql("select coalesce(sum(qty_in - qty_out), 0) from stock_ledger where item_id = :i")
                 .param("i", itemId).query(BigDecimal.class).single();
    }

    private BigDecimal balanceForUpdate(long itemId) {
        return db.sql("select coalesce(sum(qty_in - qty_out), 0) from stock_ledger where item_id = :i for update")
                 .param("i", itemId).query(BigDecimal.class).single();
    }

    @Transactional
    public Posting receive(long itemId, LocalDate date, String type, BigDecimal qty, BigDecimal rate,
                           String sourceType, Long sourceId, String sourceRef, String remarks, String user) {
        requirePositive(qty);
        Map<String, Object> item = lockItem(itemId);
        BigDecimal cur = balanceForUpdate(itemId);
        BigDecimal newAvg = CostingCalculator.weightedAverage(cur, dec(item.get("avg_rate")), qty, rate);
        update(db, "update item set avg_rate = :r where id = :i", "r", newAvg, "i", itemId);
        return write(itemId, date, type, qty, BigDecimal.ZERO, rate, cur.add(qty), sourceType, sourceId, sourceRef, remarks, user);
    }

    @Transactional
    public Posting issue(long itemId, LocalDate date, String type, BigDecimal qty,
                         String sourceType, Long sourceId, String sourceRef, String remarks, String user) {
        requirePositive(qty);
        Map<String, Object> item = lockItem(itemId);
        BigDecimal cur = balanceForUpdate(itemId);
        if (cur.compareTo(qty) < 0) {
            throw ApiException.conflict("Not enough stock of " + item.get("name") + ": available " + cur.stripTrailingZeros().toPlainString()
                    + " " + item.get("base_unit") + ", needed " + qty.stripTrailingZeros().toPlainString(),
                    Map.of("itemId", itemId, "available", cur, "needed", qty));
        }
        return write(itemId, date, type, BigDecimal.ZERO, qty, dec(item.get("avg_rate")), cur.subtract(qty), sourceType, sourceId, sourceRef, remarks, user);
    }

    @Transactional
    public Posting adjust(long itemId, BigDecimal delta, String reason, String user) {
        if (reason == null || reason.isBlank()) throw ApiException.bad("A reason is required for a stock adjustment");
        if (delta.signum() == 0) throw ApiException.bad("Adjustment quantity cannot be zero");
        Map<String, Object> item = lockItem(itemId);
        Posting p = delta.signum() > 0
                ? receive(itemId, LocalDate.now(), "ADJUSTMENT", delta, dec(item.get("avg_rate")), "ADJUSTMENT", null, "ADJ", reason, user)
                : issue(itemId, LocalDate.now(), "ADJUSTMENT", delta.negate(), "ADJUSTMENT", null, "ADJ", reason, user);
        return p;
    }

    public List<Map<String, Object>> balances(String type) {
        String sql = "select i.id, i.code, i.name, i.item_type, i.base_unit, i.avg_rate, i.reorder_level, i.selling_price, "
                + "coalesce(sum(l.qty_in - l.qty_out), 0) as qty "
                + "from item i left join stock_ledger l on l.item_id = i.id where i.active = true "
                + (type == null || type.isBlank() ? "" : "and i.item_type = :t ")
                + "group by i.id order by field(i.item_type,'FINISHED','RAW','PACKAGING'), i.name";
        List<Map<String, Object>> rows = (type == null || type.isBlank()) ? rows(db, sql) : rows(db, sql, "t", type);
        for (Map<String, Object> r : rows) {
            BigDecimal qty = dec(r.get("qty"));
            r.put("value", Money.round2(qty.multiply(dec(r.get("avg_rate")))));
            r.put("low_stock", dec(r.get("reorder_level")).signum() > 0 && qty.compareTo(dec(r.get("reorder_level"))) <= 0);
        }
        return rows;
    }

    public List<Map<String, Object>> reconcile() {
        return rows(db, "select i.id, i.name, s.total, l.balance_after from item i "
                + "join (select item_id, sum(qty_in - qty_out) total, max(id) last_id from stock_ledger group by item_id) s on s.item_id = i.id "
                + "join stock_ledger l on l.id = s.last_id where l.balance_after <> s.total");
    }

    private Map<String, Object> lockItem(long itemId) {
        return one(db, "Item", "select id, name, base_unit, avg_rate from item where id = :i for update", "i", itemId);
    }

    private Posting write(long itemId, LocalDate date, String type, BigDecimal in, BigDecimal out, BigDecimal rate, BigDecimal after,
                          String sourceType, Long sourceId, String sourceRef, String remarks, String user) {
        BigDecimal qty = in.signum() > 0 ? in : out;
        long id = insert(db, "insert into stock_ledger(item_id, txn_date, movement_type, qty_in, qty_out, rate, value_amount, balance_after, "
                + "source_type, source_id, source_ref, remarks, created_by) values (:item,:d,:t,:in,:out,:rate,:val,:bal,:st,:sid,:sref,:rem,:u)",
                "item", itemId, "d", date, "t", type, "in", in, "out", out, "rate", rate, "val", Money.amount(qty, rate), "bal", after,
                "st", sourceType, "sid", sourceId, "sref", sourceRef, "rem", remarks, "u", user);
        return new Posting(id, rate, after);
    }

    private static void requirePositive(BigDecimal qty) {
        if (qty == null || qty.signum() <= 0) throw ApiException.bad("Quantity must be greater than zero");
    }
}
