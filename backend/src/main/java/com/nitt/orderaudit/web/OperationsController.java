package com.nitt.orderaudit.web;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.service.ProductionService;
import com.nitt.orderaudit.service.ProductionService.CompleteReq;
import com.nitt.orderaudit.service.ProductionService.OverheadReq;
import com.nitt.orderaudit.service.ProductionService.StartReq;
import com.nitt.orderaudit.service.PurchaseService;
import com.nitt.orderaudit.service.PurchaseService.PurchaseReq;
import com.nitt.orderaudit.service.StockService;

@RestController
@RequestMapping("/api")
public class OperationsController {
    private final PurchaseService purchases;
    private final ProductionService production;
    private final StockService stock;

    public OperationsController(PurchaseService purchases, ProductionService production, StockService stock) {
        this.purchases = purchases; this.production = production; this.stock = stock;
    }

    @GetMapping("/purchases")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> purchaseList() { return purchases.list(); }

    @GetMapping("/purchases/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','ACCOUNTANT','OWNER')")
    public Map<String, Object> purchase(@PathVariable long id) { return purchases.get(id); }

    @PostMapping("/purchases")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> createPurchase(@RequestBody PurchaseReq r, @AuthenticationPrincipal AuthUser u) { return purchases.create(r, u); }

    @GetMapping("/production/runs")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','OWNER','ACCOUNTANT')")
    public List<Map<String, Object>> runs() { return production.list(); }

    @GetMapping("/production/runs/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','OWNER','ACCOUNTANT')")
    public Map<String, Object> run(@PathVariable long id) { return production.get(id); }

    @PostMapping("/production/runs")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> start(@RequestBody StartReq r, @AuthenticationPrincipal AuthUser u) { return production.start(r, u); }

    @PostMapping("/production/runs/{id}/complete")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> complete(@PathVariable long id, @RequestBody CompleteReq r, @AuthenticationPrincipal AuthUser u) { return production.complete(id, r, u); }

    @PutMapping("/production/runs/{id}/overheads")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> overheads(@PathVariable long id, @RequestBody OverheadReq r, @AuthenticationPrincipal AuthUser u) { return production.setOverheads(id, r, u); }

    @GetMapping("/stock/balances")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> balances(@RequestParam(required = false) String type) { return stock.balances(type); }

    public record AdjustReq(Long itemId, BigDecimal qty, String reason) {}

    @PostMapping("/stock/adjust")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> adjust(@RequestBody AdjustReq r, @AuthenticationPrincipal AuthUser u) {
        var p = stock.adjust(r.itemId(), r.qty(), r.reason(), u.username());
        return Map.of("balance", p.balanceAfter());
    }
}
