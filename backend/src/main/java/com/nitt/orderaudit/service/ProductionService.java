package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.core.CostingCalculator;
import com.nitt.orderaudit.core.Money;
import com.nitt.orderaudit.core.Unit;
import com.nitt.orderaudit.core.Units;
import com.nitt.orderaudit.core.VariancePolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductionService {
    private final JdbcClient db;
    private final StockService stock;
    private final SettingsService settings;
    private final AuditService audit;

    public ProductionService(JdbcClient db, StockService stock, SettingsService settings, AuditService audit) {
        this.db = db; this.stock = stock; this.settings = settings; this.audit = audit;
    }

    public record QtyReq(Long itemId, BigDecimal qty, String unit) {}
    public record StartReq(Long productId, BigDecimal batches, LocalDate runDate, List<QtyReq> issues, String notes) {}
    public record CompleteReq(BigDecimal goodPackets, BigDecimal damagedPouches, List<QtyReq> packaging, String notes) {}
    public record OverheadReq(BigDecimal labour, BigDecimal power, BigDecimal other) {}

    @Transactional
    public Map<String, Object> start(StartReq r, AuthUser u) {
        Map<String, Object> product = one(db, "Finished product", "select id, name from item where id = :i and item_type = 'FINISHED'", "i", r.productId());
        Map<String, Object> bom = opt(db, "select id, yield_packets from bom where product_id = :p", "p", r.productId())
                .orElseThrow(() -> ApiException.bad("This product has no BOM yet. Create the recipe first."));
        BigDecimal batches = r.batches() == null ? BigDecimal.ONE : r.batches();
        if (batches.signum() <= 0) throw ApiException.bad("Number of batches must be greater than zero");
        LocalDate date = r.runDate() == null ? LocalDate.now() : r.runDate();
        BigDecimal expected = dec(bom.get("yield_packets")).multiply(batches).setScale(3);

        long runId = insert(db, "insert into production_run(product_id, run_date, batches, expected_output, status, notes, created_by) "
                + "values (:p,:d,:b,:e,'OPEN',:n,:u)", "p", r.productId(), "d", date, "b", batches, "e", expected, "n", r.notes(), "u", u.username());
        String runNo = pad("RUN-", runId, 5);
        update(db, "update production_run set run_no = :n where id = :i", "n", runNo, "i", runId);

        Map<Long, BigDecimal> requested = toBaseMap(r.issues());
        List<Map<String, Object>> raw = bomLines(dec(bom.get("id")).longValue(), "RAW");
        if (raw.isEmpty()) throw ApiException.bad("The BOM has no raw materials");
        for (Map<String, Object> line : raw) {
            long itemId = lng(line.get("item_id"));
            BigDecimal planned = plannedQty(line, batches);
            BigDecimal actual = requested.containsKey(itemId) ? requested.remove(itemId) : planned;
            issueLine(runId, runNo, date, itemId, "ISSUE", "PRODUCTION_ISSUE", planned, actual, u);
        }
        for (Map.Entry<Long, BigDecimal> extra : requested.entrySet()) {
            Map<String, Object> item = one(db, "Item", "select item_type from item where id = :i", "i", extra.getKey());
            if (!"RAW".equals(item.get("item_type"))) throw ApiException.bad("Only raw materials can be issued at the start of a run");
            issueLine(runId, runNo, date, extra.getKey(), "ISSUE", "PRODUCTION_ISSUE", BigDecimal.ZERO, extra.getValue(), u);
        }
        recalc(runId);
        audit.log("PRODUCTION_RUN", runId, "START", runNo + " " + product.get("name") + " x" + batches, u.username());
        return get(runId);
    }

    @Transactional
    public Map<String, Object> complete(long runId, CompleteReq r, AuthUser u) {
        Map<String, Object> run = one(db, "Production run", "select * from production_run where id = :i for update", "i", runId);
        if (!"OPEN".equals(run.get("status"))) throw new ApiException(HttpStatus.CONFLICT, "This run is already completed");
        BigDecimal good = r.goodPackets(), damaged = r.damagedPouches() == null ? BigDecimal.ZERO : r.damagedPouches();
        if (good == null || good.signum() < 0) throw ApiException.bad("Good packets must be zero or more");
        if (damaged.signum() < 0) throw ApiException.bad("Damaged pouches cannot be negative");
        String runNo = (String) run.get("run_no");
        LocalDate date = date(run.get("run_date"));
        BigDecimal batches = dec(run.get("batches")), expected = dec(run.get("expected_output"));
        long productId = lng(run.get("product_id"));
        long bomId = lng(one(db, "BOM", "select id from bom where product_id = :p", "p", productId).get("id"));

        Map<Long, BigDecimal> requested = toBaseMap(r.packaging());
        for (Map<String, Object> line : bomLines(bomId, "PACKAGING")) {
            long itemId = lng(line.get("item_id"));
            BigDecimal planned = plannedQty(line, batches);
            boolean perPack = Boolean.TRUE.equals(line.get("per_pack"));
            BigDecimal dflt = perPack ? good.add(damaged) : planned;
            BigDecimal actual = requested.containsKey(itemId) ? requested.remove(itemId) : dflt;
            if (actual.signum() > 0) issueLine(runId, runNo, date, itemId, "PACKAGING", "PACKAGING_ISSUE", planned, actual, u);
        }
        if (!requested.isEmpty()) throw ApiException.bad("Packaging item is not part of this product's BOM");

        BigDecimal pct = VariancePolicy.pct(expected, good);
        boolean flagged = VariancePolicy.flagged(pct, good, settings.tolerancePct());
        update(db, "update production_run set good_output = :g, scrap_units = :s, yield_variance_pct = :v, yield_flagged = :f, status = 'COMPLETED', "
                + "completed_by = :u, completed_at = now(), notes = coalesce(:n, notes) where id = :i",
                "g", good, "s", damaged, "v", pct, "f", flagged, "u", u.username(), "n", r.notes(), "i", runId);
        recalc(runId);

        if (good.signum() > 0) {
            BigDecimal cpp = dec(one(db, "Run", "select cost_per_packet from production_run where id = :i", "i", runId).get("cost_per_packet"));
            stock.receive(productId, date, "PRODUCTION_OUTPUT", good, cpp, "PRODUCTION_RUN", runId, runNo, null, u.username());
        }
        audit.log("PRODUCTION_RUN", runId, "COMPLETE", runNo + " good " + good + " damaged " + damaged + " yield variance " + pct + "%", u.username());
        return get(runId);
    }

    @Transactional
    public Map<String, Object> setOverheads(long runId, OverheadReq r, AuthUser u) {
        Map<String, Object> run = one(db, "Production run", "select * from production_run where id = :i for update", "i", runId);
        BigDecimal labour = r.labour() == null ? dec(run.get("labour_cost")) : r.labour();
        BigDecimal power = r.power() == null ? dec(run.get("power_cost")) : r.power();
        BigDecimal other = r.other() == null ? dec(run.get("other_cost")) : r.other();
        if (labour.signum() < 0 || power.signum() < 0 || other.signum() < 0) throw ApiException.bad("Costs cannot be negative");
        update(db, "update production_run set labour_cost = :l, power_cost = :p, other_cost = :o where id = :i", "l", labour, "p", power, "o", other, "i", runId);
        recalc(runId);
        audit.log("PRODUCTION_RUN", runId, "OVERHEADS", "labour " + run.get("labour_cost") + "->" + labour + ", power " + run.get("power_cost") + "->" + power
                + ", other " + run.get("other_cost") + "->" + other, u.username());
        return get(runId);
    }

    public Map<String, Object> get(long runId) {
        Map<String, Object> run = new LinkedHashMap<>(one(db, "Production run",
                "select r.*, p.name as product_name, p.selling_price from production_run r join item p on p.id = r.product_id where r.id = :i", "i", runId));
        run.put("lines", rows(db, "select pl.*, i.name as item_name, i.base_unit as unit from production_line pl join item i on i.id = pl.item_id "
                + "where pl.run_id = :i order by pl.id", "i", runId));
        run.put("ledger", rows(db, "select l.id, l.txn_date, i.name as item_name, l.movement_type, l.qty_in, l.qty_out, l.rate, l.value_amount, l.balance_after "
                + "from stock_ledger l join item i on i.id = l.item_id where l.source_type = 'PRODUCTION_RUN' and l.source_id = :i order by l.id", "i", runId));
        run.put("tolerance_pct", settings.tolerancePct());
        BigDecimal good = run.get("good_output") == null ? null : dec(run.get("good_output"));
        if (good != null && run.get("selling_price") != null && run.get("cost_per_packet") != null) {
            BigDecimal margin = dec(run.get("selling_price")).subtract(dec(run.get("cost_per_packet")));
            run.put("margin_per_packet", Money.round2(margin));
            run.put("margin_pct", Money.round2(margin.multiply(Money.HUNDRED).divide(dec(run.get("selling_price")), 4, java.math.RoundingMode.HALF_UP)));
        }
        return run;
    }

    public List<Map<String, Object>> list() {
        return rows(db, "select r.id, r.run_no, r.run_date, p.name as product_name, r.status, r.batches, r.expected_output, r.good_output, "
                + "r.yield_variance_pct, r.yield_flagged, r.total_cost, r.cost_per_packet, "
                + "(select count(*) from production_line pl where pl.run_id = r.id and pl.flagged = true) as flagged_lines "
                + "from production_run r join item p on p.id = r.product_id order by r.id desc limit 100");
    }

    public List<Map<String, Object>> alerts() {
        return rows(db, "select r.run_no, r.run_date, i.name as what, 'Consumption' as kind, pl.planned_qty as planned, pl.actual_qty as actual, pl.variance_pct "
                + "from production_line pl join production_run r on r.id = pl.run_id join item i on i.id = pl.item_id where pl.flagged = true "
                + "union all "
                + "select r.run_no, r.run_date, p.name, 'Yield', r.expected_output, r.good_output, r.yield_variance_pct "
                + "from production_run r join item p on p.id = r.product_id where r.yield_flagged = true "
                + "order by run_date desc, run_no desc limit 20");
    }

    // ---------- internals ----------
    private void issueLine(long runId, String runNo, LocalDate date, long itemId, String phase, String movement,
                           BigDecimal planned, BigDecimal actual, AuthUser u) {
        if (actual.signum() < 0) throw ApiException.bad("Quantities cannot be negative");
        BigDecimal rate;
        if (actual.signum() == 0) {
            rate = dec(one(db, "Item", "select avg_rate from item where id = :i", "i", itemId).get("avg_rate"));
        } else {
            rate = stock.issue(itemId, date, movement, actual, "PRODUCTION_RUN", runId, runNo, null, u.username()).rate();
        }
        BigDecimal pct = VariancePolicy.pct(planned, actual);
        boolean flagged = VariancePolicy.flagged(pct, actual, settings.tolerancePct());
        insert(db, "insert into production_line(run_id, item_id, phase, planned_qty, actual_qty, variance_pct, flagged, rate, cost) "
                + "values (:r,:i,:ph,:p,:a,:v,:f,:rate,:c)", "r", runId, "i", itemId, "ph", phase, "p", planned, "a", actual,
                "v", pct, "f", flagged, "rate", rate, "c", Money.amount(actual, rate));
    }

    private List<Map<String, Object>> bomLines(long bomId, String type) {
        return rows(db, "select bl.item_id, bl.qty, bl.unit, bl.per_pack, i.base_unit, i.packs_per_carton from bom_line bl "
                + "join item i on i.id = bl.item_id where bl.bom_id = :b and i.item_type = :t order by bl.id", "b", bomId, "t", type);
    }

    private BigDecimal plannedQty(Map<String, Object> line, BigDecimal batches) {
        BigDecimal perBatch = Units.convert(dec(line.get("qty")), Units.parse((String) line.get("unit")),
                Unit.valueOf((String) line.get("base_unit")), ppc(line.get("packs_per_carton")));
        return perBatch.multiply(batches).setScale(3, java.math.RoundingMode.HALF_UP);
    }

    private Map<Long, BigDecimal> toBaseMap(List<QtyReq> list) {
        Map<Long, BigDecimal> m = new HashMap<>();
        if (list == null) return m;
        for (QtyReq q : list) {
            if (q.itemId() == null || q.qty() == null) continue;
            Map<String, Object> item = one(db, "Item " + q.itemId(), "select base_unit, packs_per_carton from item where id = :i", "i", q.itemId());
            Unit from = Units.parse(q.unit() == null ? (String) item.get("base_unit") : q.unit());
            m.merge(q.itemId(), Units.convert(q.qty(), from, Unit.valueOf((String) item.get("base_unit")), ppc(item.get("packs_per_carton"))), BigDecimal::add);
        }
        return m;
    }

    private static Integer ppc(Object o) { return o == null ? null : ((Number) o).intValue(); }

    private void recalc(long runId) {
        Map<String, Object> run = one(db, "Run", "select good_output, labour_cost, power_cost, other_cost from production_run where id = :i", "i", runId);
        BigDecimal material = dec(one(db, "Run", "select coalesce(sum(cost),0) as c from production_line where run_id = :i", "i", runId).get("c"));
        BigDecimal total = material.add(dec(run.get("labour_cost"))).add(dec(run.get("power_cost"))).add(dec(run.get("other_cost")));
        BigDecimal cpp = run.get("good_output") == null ? null : CostingCalculator.costPerPacket(total, dec(run.get("good_output")));
        update(db, "update production_run set material_cost = :m, total_cost = :t, cost_per_packet = :c where id = :i", "m", material, "t", total, "c", cpp, "i", runId);
    }
}
