package com.nitt.orderaudit.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

@Service
public class ExportService {

    public byte[] csv(ReportTable t) {
        StringBuilder sb = new StringBuilder("\uFEFF"); // BOM so Excel opens UTF-8 correctly
        sb.append(esc(t.title())).append("\n");
        sb.append(String.join(",", t.columns().stream().map(ExportService::esc).toList())).append("\n");
        for (List<Object> r : t.rows()) sb.append(String.join(",", r.stream().map(v -> esc(text(v))).toList())).append("\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public byte[] xlsx(ReportTable t) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Report");
            CellStyle bold = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font f = wb.createFont();
            f.setBold(true);
            bold.setFont(f);
            Row title = sheet.createRow(0);
            title.createCell(0).setCellValue(t.title());
            title.getCell(0).setCellStyle(bold);
            Row head = sheet.createRow(2);
            for (int c = 0; c < t.columns().size(); c++) {
                Cell cell = head.createCell(c);
                cell.setCellValue(t.columns().get(c));
                cell.setCellStyle(bold);
            }
            int r = 3;
            for (List<Object> data : t.rows()) {
                Row row = sheet.createRow(r++);
                for (int c = 0; c < data.size(); c++) {
                    Object v = data.get(c);
                    Cell cell = row.createCell(c);
                    if (v instanceof Number n) cell.setCellValue(new BigDecimal(n.toString()).doubleValue()); // numeric cells so the auditor can sum them
                    else cell.setCellValue(text(v));
                }
            }
            try { // auto-size needs system fonts; on a bare server just keep default widths
                for (int c = 0; c < t.columns().size(); c++) sheet.autoSizeColumn(c);
            } catch (Throwable ignored) { /* cosmetic only */ }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Could not build Excel file: " + e.getMessage(), e);
        }
    }

    public byte[] pdf(ReportTable t) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4.rotate(), 24, 24, 24, 24);
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(t.title(), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12)));
            doc.add(new Paragraph(" ", FontFactory.getFont(FontFactory.HELVETICA, 6)));
            PdfPTable table = new PdfPTable(t.columns().size());
            table.setWidthPercentage(100);
            Font hf = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 7);
            Font bf = FontFactory.getFont(FontFactory.HELVETICA, 7);
            for (String c : t.columns()) {
                PdfPCell h = new PdfPCell(new Phrase(c, hf));
                h.setBackgroundColor(new Color(230, 230, 230));
                table.addCell(h);
            }
            table.setHeaderRows(1);
            for (List<Object> r : t.rows()) {
                for (Object v : r) {
                    PdfPCell cell = new PdfPCell(new Phrase(text(v), bf));
                    if (v instanceof Number) cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                    table.addCell(cell);
                }
            }
            doc.add(table);
            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Could not build PDF: " + e.getMessage(), e);
        }
    }

    private static String text(Object v) {
        if (v == null) return "";
        if (v instanceof BigDecimal b) return b.toPlainString();
        return v.toString();
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }
}
