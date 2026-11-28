package com.nitt.orderaudit.web;

import com.nitt.orderaudit.config.AuthUser;
import com.nitt.orderaudit.service.ApiException;
import com.nitt.orderaudit.service.ExportService;
import com.nitt.orderaudit.service.ReportService;
import com.nitt.orderaudit.service.ReportTable;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasAnyRole('ADMIN','ACCOUNTANT','OWNER','PRODUCTION')")
public class ReportController {
    private static final List<String> PRODUCTION_CAN_SEE = List.of("stock-summary", "stock-ledger", "production", "cost-per-packet");
    private final ReportService reports;
    private final ExportService export;

    public ReportController(ReportService reports, ExportService export) { this.reports = reports; this.export = export; }

    @GetMapping
    public List<String> names() { return ReportService.NAMES; }

    /** format = json (default) | csv | xlsx | pdf. Dates default to the current month. */
    @GetMapping("/{name}")
    public ResponseEntity<?> report(@PathVariable String name,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @RequestParam(required = false) Long itemId,
                                    @RequestParam(required = false) String type,
                                    @RequestParam(defaultValue = "json") String format,
                                    @AuthenticationPrincipal AuthUser u) {
        if ("PRODUCTION".equals(u.role()) && !PRODUCTION_CAN_SEE.contains(name)) throw new ApiException(HttpStatus.FORBIDDEN, "Your role cannot open this report");
        LocalDate today = LocalDate.now();
        LocalDate f = from != null ? from : today.withDayOfMonth(1);
        LocalDate t = to != null ? to : today;
        if (t.isBefore(f)) throw ApiException.bad("The end date is before the start date");
        ReportTable table = reports.build(name, f, t, itemId, type);
        String file = name + "_" + f + "_" + t;
        return switch (format) {
            case "csv" -> file(export.csv(table), file + ".csv", "text/csv; charset=utf-8");
            case "xlsx" -> file(export.xlsx(table), file + ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "pdf" -> file(export.pdf(table), file + ".pdf", MediaType.APPLICATION_PDF_VALUE);
            default -> ResponseEntity.ok(table);
        };
    }

    private static ResponseEntity<byte[]> file(byte[] data, String name, String type) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType(type))
                .body(data);
    }
}
