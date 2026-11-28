package com.nitt.orderaudit.web;

import static com.nitt.orderaudit.service.DbUtil.rows;

import com.nitt.orderaudit.service.ApiException;
import com.nitt.orderaudit.service.DashboardService;
import com.nitt.orderaudit.service.SeedService;
import com.nitt.orderaudit.service.SettingsService;
import com.nitt.orderaudit.service.StockService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AdminController {
    private final SeedService seed;
    private final SettingsService settings;
    private final StockService stock;
    private final DashboardService dashboard;
    private final JdbcClient db;
    private final boolean allowReset;

    public AdminController(SeedService seed, SettingsService settings, StockService stock, DashboardService dashboard, JdbcClient db,
                           @Value("${app.allow-reset}") boolean allowReset) {
        this.seed = seed; this.settings = settings; this.stock = stock; this.dashboard = dashboard; this.db = db; this.allowReset = allowReset;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    public Map<String, Object> dashboard() { return dashboard.summary(); }

    @PostMapping("/admin/reset")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> reset() {
        if (!allowReset) throw new ApiException(HttpStatus.FORBIDDEN, "Reset is disabled (app.allow-reset=false)");
        seed.reset();
        return Map.of("status", "Database reset to the benchmark master data");
    }

    @GetMapping("/admin/audit")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> audit(@RequestParam(required = false) String entityType, @RequestParam(defaultValue = "100") int limit) {
        int lim = Math.max(1, Math.min(limit, 500));
        String sql = "select id, entity_type, entity_id, action, details, username, created_at from audit_log "
                + (entityType == null || entityType.isBlank() ? "" : "where entity_type = :t ") + "order by id desc limit " + lim;
        return entityType == null || entityType.isBlank() ? rows(db, sql) : rows(db, sql, "t", entityType);
    }

    @GetMapping("/admin/reconcile")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT')")
    public Map<String, Object> reconcile() {
        List<Map<String, Object>> bad = stock.reconcile();
        return Map.of("ok", bad.isEmpty(), "mismatches", bad);
    }

    @GetMapping("/admin/settings")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT','PRODUCTION')")
    public Map<String, String> settings() { return settings.all(); }

    public record ToleranceReq(BigDecimal tolerancePct) {}

    @PutMapping("/admin/settings/tolerance")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> tolerance(@RequestBody ToleranceReq r) {
        if (r.tolerancePct() == null || r.tolerancePct().signum() < 0 || r.tolerancePct().compareTo(new BigDecimal("100")) > 0)
            throw ApiException.bad("Tolerance must be between 0 and 100");
        settings.put("variance_tolerance_pct", r.tolerancePct().toPlainString());
        return settings.all();
    }
}
