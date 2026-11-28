package com.nitt.orderaudit.service;

import static com.nitt.orderaudit.service.DbUtil.*;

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
import com.nitt.orderaudit.core.AmountInWords;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Renders a GST tax invoice. Amounts are written as "Rs." because the built-in PDF fonts have no rupee glyph. */
@Service
public class InvoicePdfService {
    private final SalesService sales;
    private final SettingsService settings;

    public InvoicePdfService(SalesService sales, SettingsService settings) { this.sales = sales; this.settings = settings; }

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
    private static final Font BOLD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9);
    private static final Font NORMAL = FontFactory.getFont(FontFactory.HELVETICA, 9);
    private static final Font SMALL = FontFactory.getFont(FontFactory.HELVETICA, 8);
    private static final Font RED = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, Color.RED);

    public byte[] render(long invoiceId) {
        Map<String, Object> inv = sales.invoiceDetail(invoiceId);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) inv.get("lines");
        boolean inter = Boolean.TRUE.equals(inv.get("inter_state")) || (inv.get("inter_state") instanceof Number n && n.intValue() == 1);
        Map<String, String> co = settings.all();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4, 32, 32, 32, 32);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Paragraph title = new Paragraph("TAX INVOICE", TITLE);
            title.setAlignment(Element.ALIGN_CENTER);
            doc.add(title);
            if ("CANCELLED".equals(inv.get("status"))) {
                @SuppressWarnings("unchecked") Map<String, Object> cn = (Map<String, Object>) inv.get("credit_note");
                Paragraph c = new Paragraph("CANCELLED" + (cn == null ? "" : " - Credit note " + cn.get("cn_no")), RED);
                c.setAlignment(Element.ALIGN_CENTER);
                doc.add(c);
            }
            doc.add(new Paragraph(" ", SMALL));

            PdfPTable head = new PdfPTable(2);
            head.setWidthPercentage(100);
            head.addCell(box("Seller\n" + co.getOrDefault("company_name", "") + "\n" + co.getOrDefault("company_address", "")
                    + "\nGSTIN: " + co.getOrDefault("company_gstin", "") + "\nState: " + GstStates.code(co.getOrDefault("company_state_code", "33"))));
            head.addCell(box("Invoice No: " + inv.get("invoice_no") + "\nDate: " + date(inv.get("invoice_date"))
                    + "\nOrder: " + inv.get("order_no") + "\nPlace of supply: " + inv.get("place_of_supply") + " - " + inv.get("place_of_supply_name")));
            head.addCell(box("Bill to\n" + inv.get("customer_name") + "\n" + nz(inv.get("customer_address"))
                    + "\nGSTIN: " + (inv.get("customer_gstin") == null ? "Unregistered" : inv.get("customer_gstin"))));
            head.addCell(box("Supply type: " + (inter ? "Inter-state (IGST)" : "Intra-state (CGST + SGST)") + "\nPayment status: Balance Rs. " + inv.get("balance")));
            doc.add(head);
            doc.add(new Paragraph(" ", SMALL));

            String[] cols = inter
                    ? new String[]{"#", "Description", "HSN", "Qty", "Rate", "Taxable", "GST %", "IGST", "Total"}
                    : new String[]{"#", "Description", "HSN", "Qty", "Rate", "Taxable", "GST %", "CGST", "SGST", "Total"};
            PdfPTable t = new PdfPTable(cols.length);
            t.setWidthPercentage(100);
            for (String c : cols) {
                PdfPCell h = new PdfPCell(new Phrase(c, BOLD));
                h.setBackgroundColor(new Color(235, 235, 235));
                h.setHorizontalAlignment(Element.ALIGN_CENTER);
                t.addCell(h);
            }
            int i = 1;
            for (Map<String, Object> l : lines) {
                t.addCell(cell(String.valueOf(i++), Element.ALIGN_CENTER));
                t.addCell(cell(String.valueOf(l.get("item_name")), Element.ALIGN_LEFT));
                t.addCell(cell(nz(l.get("hsn_code")), Element.ALIGN_CENTER));
                t.addCell(cell(dec(l.get("qty")).stripTrailingZeros().toPlainString(), Element.ALIGN_RIGHT));
                t.addCell(cell(dec(l.get("rate")).toPlainString(), Element.ALIGN_RIGHT));
                t.addCell(cell(dec(l.get("taxable")).toPlainString(), Element.ALIGN_RIGHT));
                t.addCell(cell(dec(l.get("gst_rate")).stripTrailingZeros().toPlainString() + "%", Element.ALIGN_RIGHT));
                if (inter) {
                    t.addCell(cell(dec(l.get("igst")).toPlainString(), Element.ALIGN_RIGHT));
                } else {
                    t.addCell(cell(dec(l.get("cgst")).toPlainString(), Element.ALIGN_RIGHT));
                    t.addCell(cell(dec(l.get("sgst")).toPlainString(), Element.ALIGN_RIGHT));
                }
                t.addCell(cell(dec(l.get("total")).toPlainString(), Element.ALIGN_RIGHT));
            }
            doc.add(t);
            doc.add(new Paragraph(" ", SMALL));

            PdfPTable totals = new PdfPTable(2);
            totals.setWidthPercentage(45);
            totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
            row(totals, "Taxable value", dec(inv.get("taxable_value")), false);
            if (inter) {
                row(totals, "IGST", dec(inv.get("igst")), false);
            } else {
                row(totals, "CGST", dec(inv.get("cgst")), false);
                row(totals, "SGST", dec(inv.get("sgst")), false);
            }
            row(totals, "Invoice total", dec(inv.get("total")), true);
            doc.add(totals);

            doc.add(new Paragraph("Amount in words: " + AmountInWords.rupees(dec(inv.get("total"))), NORMAL));
            doc.add(new Paragraph(" ", SMALL));
            doc.add(new Paragraph("This is a computer-generated invoice. Goods once sold will not be taken back except against a credit note.", SMALL));
            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Could not render invoice PDF: " + e.getMessage(), e);
        }
    }

    private static PdfPCell box(String text) {
        PdfPCell c = new PdfPCell(new Phrase(text, NORMAL));
        c.setPadding(6);
        return c;
    }

    private static PdfPCell cell(String text, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text, NORMAL));
        c.setHorizontalAlignment(align);
        c.setPadding(4);
        return c;
    }

    private static void row(PdfPTable t, String label, BigDecimal v, boolean bold) {
        t.addCell(cell(label, Element.ALIGN_LEFT));
        PdfPCell c = new PdfPCell(new Phrase("Rs. " + v.toPlainString(), bold ? BOLD : NORMAL));
        c.setHorizontalAlignment(Element.ALIGN_RIGHT);
        c.setPadding(4);
        t.addCell(c);
    }

    private static String nz(Object o) { return o == null ? "" : o.toString(); }
}
