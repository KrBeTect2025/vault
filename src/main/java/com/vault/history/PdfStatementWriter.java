package com.vault.history;

import com.vault.common.Money;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

/** A printable statement, built with OpenPDF. */
@Component
class PdfStatementWriter implements StatementWriter {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM, HH:mm");
    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18);
    private static final Font BODY = FontFactory.getFont(FontFactory.HELVETICA, 9);
    private static final Font HEAD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
    private static final Color HEADER_FILL = new Color(31, 41, 55);

    @Override
    public String format() {
        return "pdf";
    }

    @Override
    public MediaType mediaType() {
        return MediaType.APPLICATION_PDF;
    }

    @Override
    public byte[] write(Statement s) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (Document document = new Document(PageSize.A4, 36, 36, 36, 36)) {
            PdfWriter.getInstance(document, bytes);
            document.open();
            String month = s.month().getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + s.month().getYear();
            document.add(new Paragraph("Vault statement", TITLE));
            document.add(new Paragraph(s.ownerName() + "  |  " + s.ownerEmail() + "  |  " + month, BODY));
            document.add(new Paragraph(" "));
            document.add(new Paragraph("Opening balance: " + Money.formatAscii(s.openingBalancePaise())
                    + "      Money in: " + Money.formatAscii(s.totalInPaise())
                    + "      Money out: " + Money.formatAscii(s.totalOutPaise())
                    + "      Closing balance: " + Money.formatAscii(s.closingBalancePaise()), BODY));
            document.add(new Paragraph(" "));

            PdfPTable table = new PdfPTable(new float[] {2.2f, 4.5f, 2.3f, 2.3f, 2.4f});
            table.setWidthPercentage(100);
            for (String heading : new String[] {"Date (IST)", "Description", "Debit", "Credit", "Balance"}) {
                PdfPCell cell = new PdfPCell(new Phrase(heading, HEAD));
                cell.setBackgroundColor(HEADER_FILL);
                cell.setPadding(5);
                table.addCell(cell);
            }
            for (Statement.Line line : s.lines()) {
                String description = line.note() == null ? line.description() : line.description() + "\n" + line.note();
                table.addCell(cell(line.at().format(WHEN), Element.ALIGN_LEFT));
                table.addCell(cell(description, Element.ALIGN_LEFT));
                table.addCell(cell(line.amountPaise() < 0 ? Money.formatAscii(-line.amountPaise()) : "", Element.ALIGN_RIGHT));
                table.addCell(cell(line.amountPaise() > 0 ? Money.formatAscii(line.amountPaise()) : "", Element.ALIGN_RIGHT));
                table.addCell(cell(Money.formatAscii(line.balanceAfterPaise()), Element.ALIGN_RIGHT));
            }
            if (s.lines().isEmpty()) {
                PdfPCell none = cell("No transactions this month.", Element.ALIGN_LEFT);
                none.setColspan(5);
                table.addCell(none);
            }
            document.add(table);
        }
        return bytes.toByteArray();
    }

    private static PdfPCell cell(String text, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, BODY));
        cell.setHorizontalAlignment(alignment);
        cell.setPadding(4);
        return cell;
    }
}
