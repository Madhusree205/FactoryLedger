package com.nitt.orderaudit.web;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.service.MasterService;
import com.nitt.orderaudit.service.MasterService.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class MasterController {
    private final MasterService m;

    public MasterController(MasterService m) { this.m = m; }

    @GetMapping("/masters/customers")
    public List<Map<String, Object>> customers(@AuthenticationPrincipal AuthUser u) { return m.customers(u); }

    @PostMapping("/masters/customers")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> createCustomer(@RequestBody CustomerReq r, @AuthenticationPrincipal AuthUser u) { return Map.of("id", m.createCustomer(r, u)); }

    @GetMapping("/masters/salesmen")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    public List<Map<String, Object>> salesmen() { return m.salesmen(); }

    public record PriceReq(Long customerId, Long itemId, BigDecimal price) {}

    @PostMapping("/masters/customer-prices")
    @PreAuthorize("hasRole('ADMIN')")
    public void setPrice(@RequestBody PriceReq r, @AuthenticationPrincipal AuthUser u) { m.setCustomerPrice(r.customerId(), r.itemId(), r.price(), u); }

    @GetMapping("/masters/customer-prices/{customerId}")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT','SALESMAN')")
    public List<Map<String, Object>> prices(@PathVariable long customerId) { return m.customerPrices(customerId); }

    @GetMapping("/masters/items")
    public List<Map<String, Object>> items(@RequestParam(required = false) String type) { return m.items(type); }

    @PostMapping("/masters/items")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> createItem(@RequestBody ItemReq r, @AuthenticationPrincipal AuthUser u) { return Map.of("id", m.createItem(r, u)); }

    @GetMapping("/masters/suppliers")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> suppliers() { return m.suppliers(); }

    @PostMapping("/masters/suppliers")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> createSupplier(@RequestBody SupplierReq r, @AuthenticationPrincipal AuthUser u) { return Map.of("id", m.createSupplier(r, u)); }

    @GetMapping("/masters/states")
    public List<Map<String, Object>> states() { return m.states(); }

    @GetMapping("/boms")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> boms() { return m.boms(); }

    @PostMapping("/boms")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION')")
    public Map<String, Object> saveBom(@RequestBody BomReq r, @AuthenticationPrincipal AuthUser u) { return Map.of("id", m.saveBom(r, u)); }
}
