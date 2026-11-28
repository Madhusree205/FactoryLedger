package com.nitt.orderaudit.web;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.service.InvoicePdfService;
import com.nitt.orderaudit.service.SalesService;
import com.nitt.orderaudit.service.SalesService.*;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class SalesController {
    private final SalesService sales;
    private final InvoicePdfService pdf;

    public SalesController(SalesService sales, InvoicePdfService pdf) { this.sales = sales; this.pdf = pdf; }

    // ----- orders -----
    @PostMapping("/orders")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN')")
    public Map<String, Object> create(@RequestBody OrderReq r, @AuthenticationPrincipal AuthUser u) { return sales.createOrder(r, u); }

    @GetMapping("/orders")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER')")
    public List<Map<String, Object>> list(@RequestParam(required = false) String status, @AuthenticationPrincipal AuthUser u) { return sales.orders(u, status); }

    @GetMapping("/orders/my-sales")
    @PreAuthorize("hasRole('SALESMAN')")
    public List<Map<String, Object>> mySales(@AuthenticationPrincipal AuthUser u) { return sales.mySales(u); }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER')")
    public Map<String, Object> get(@PathVariable long id, @AuthenticationPrincipal AuthUser u) { return sales.orderDetail(id, u); }

    @PutMapping("/orders/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> edit(@PathVariable long id, @RequestBody EditReq r, @AuthenticationPrincipal AuthUser u) { return sales.editOrder(id, r, u); }

    @PostMapping("/orders/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> approve(@PathVariable long id, @RequestParam(defaultValue = "false") boolean allowShortage, @AuthenticationPrincipal AuthUser u) {
        return sales.approve(id, allowShortage, u);
    }

    public record ReasonReq(String reason) {}

    @PostMapping("/orders/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> reject(@PathVariable long id, @RequestBody ReasonReq r, @AuthenticationPrincipal AuthUser u) { return sales.reject(id, r.reason(), u); }

    @PostMapping("/orders/{id}/invoice")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> invoice(@PathVariable long id, @AuthenticationPrincipal AuthUser u) { return sales.createInvoice(id, u); }

    // ----- invoices -----
    @GetMapping("/invoices")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> invoices() { return sales.invoices(); }

    @GetMapping("/invoices/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER')")
    public Map<String, Object> invoice(@PathVariable long id) { return sales.invoiceDetail(id); }

    @GetMapping("/invoices/{id}/pdf")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER')")
    public ResponseEntity<byte[]> invoicePdf(@PathVariable long id) {
        Map<String, Object> inv = sales.invoiceDetail(id);
        String file = String.valueOf(inv.get("invoice_no")).replace('/', '-') + ".pdf";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + file + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf.render(id));
    }

    @PostMapping("/invoices/{id}/dispatch")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> dispatch(@PathVariable long id, @AuthenticationPrincipal AuthUser u) { return sales.dispatch(id, u); }

    @PostMapping("/invoices/{id}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> cancel(@PathVariable long id, @RequestBody ReasonReq r, @AuthenticationPrincipal AuthUser u) { return sales.cancelInvoice(id, r.reason(), u); }

    // ----- payments -----
    @PostMapping("/payments")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> pay(@RequestBody PaymentReq r, @AuthenticationPrincipal AuthUser u) { return sales.recordPayment(r, u); }

    @GetMapping("/payments")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> payments() { return sales.payments(); }

    @GetMapping("/payments/outstanding")
    @PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER')")
    public List<Map<String, Object>> outstanding() { return sales.outstanding(); }
}
