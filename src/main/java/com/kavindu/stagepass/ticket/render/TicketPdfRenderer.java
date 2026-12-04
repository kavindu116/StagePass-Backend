package com.kavindu.stagepass.ticket.render;

import com.kavindu.stagepass.entity.Enums.TicketStatus;
import com.kavindu.stagepass.ticket.dto.TicketBundle;
import com.kavindu.stagepass.ticket.dto.TicketView;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One A6 page per ticket: coloured event header, show details, seat, and the signed QR code.
 * Plain PDFBox drawing (no HTML-to-PDF engine) — small, fast and has no browser dependency.
 */
@Component
public class TicketPdfRenderer {

    public static final ZoneId ZONE = ZoneId.of("Asia/Colombo");   // all venues are in Sri Lanka
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("EEE d MMM yyyy, h:mm a", Locale.ENGLISH).withZone(ZONE);
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(ZONE);

    private static final PDFont BOLD = PDType1Font.HELVETICA_BOLD;
    private static final PDFont REGULAR = PDType1Font.HELVETICA;
    private static final Color INK = new Color(0x1A, 0x1A, 0x2E);
    private static final Color MUTED = new Color(0x6B, 0x6B, 0x80);
    private static final Color FALLBACK_TINT = new Color(0x4B, 0x2E, 0x83);
    private static final float MARGIN = 20;
    private static final float HEADER = 104;
    private static final float QR_SIZE = 132;

    private final QrCodeRenderer qr;

    public TicketPdfRenderer(QrCodeRenderer qr) {
        this.qr = qr;
    }

    public byte[] render(TicketBundle bundle) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.getDocumentInformation().setTitle(bundle.eventTitle() + " - " + bundle.orderRef());
            doc.getDocumentInformation().setAuthor("Stagepass");
            List<TicketView> tickets = bundle.tickets();
            for (int i = 0; i < tickets.size(); i++) {
                drawTicket(doc, bundle, tickets.get(i), i + 1, tickets.size());
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not render tickets for " + bundle.orderRef(), e);
        }
    }

    private void drawTicket(PDDocument doc, TicketBundle b, TicketView t, int number, int count) throws IOException {
        PDPage page = new PDPage(PDRectangle.A6);
        doc.addPage(page);
        float w = page.getMediaBox().getWidth();
        float h = page.getMediaBox().getHeight();
        float inner = w - 2 * MARGIN;

        Color tint = parseColor(b.tintColor(), FALLBACK_TINT);
        Color onTint = luminance(tint) > 0.6 ? INK : Color.WHITE;
        PDImageXObject qrImage = LosslessFactory.createFromImage(doc, qr.image(t.qrToken(), 400));

        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            // ---- header band
            fillRect(cs, tint, 0, h - HEADER, w, HEADER);
            text(cs, BOLD, 7.5f, onTint, MARGIN, h - 22, "STAGEPASS  •  E-TICKET");
            text(cs, BOLD, 7.5f, onTint, w - MARGIN - width(BOLD, 7.5f, number + " / " + count),
                    h - 22, number + " / " + count);

            List<String> title = wrap(BOLD, 16, safe(BOLD, b.eventTitle()), inner, 2);
            float y = h - 46;
            for (String line : title) {
                text(cs, BOLD, 16, onTint, MARGIN, y, line);
                y -= 19;
            }
            if (b.showLabel() != null) {
                text(cs, REGULAR, 9, onTint, MARGIN, h - HEADER + 12, fit(REGULAR, 9, safe(REGULAR, b.showLabel()), inner));
            }

            // ---- details
            y = h - HEADER - 24;
            label(cs, MARGIN, y, "DATE & TIME");
            label(cs, w - MARGIN - 70, y, "DOORS OPEN");
            value(cs, MARGIN, y - 13, 10.5f, format(DATE_TIME, b.startsAt()), inner - 80);
            value(cs, w - MARGIN - 70, y - 13, 10.5f, format(TIME, b.doorsOpenAt()), 70);

            y -= 36;
            label(cs, MARGIN, y, "VENUE");
            value(cs, MARGIN, y - 13, 10.5f, join(b.venue(), b.city()), inner);

            y -= 36;
            float col = inner / 3;
            label(cs, MARGIN, y, "SEAT");
            label(cs, MARGIN + col, y, "TIER");
            label(cs, MARGIN + 2 * col, y, "ATTENDEE");
            text(cs, BOLD, 18, INK, MARGIN, y - 19, safe(BOLD, t.seat()));
            fillRect(cs, parseColor(t.tierColor(), MUTED), MARGIN + col, y - 15, 7, 7);
            value(cs, MARGIN + col + 11, y - 15, 10.5f, t.tier(), col - 14);
            value(cs, MARGIN + 2 * col, y - 15, 10.5f,
                    t.attendeeName() == null || t.attendeeName().isBlank() ? b.contactName() : t.attendeeName(), col);

            // ---- perforation
            float cut = y - 34;
            cs.setStrokingColor(new Color(0xC8, 0xC8, 0xD4));
            cs.setLineWidth(0.8f);
            cs.setLineDashPattern(new float[]{3, 3}, 0);
            cs.moveTo(MARGIN, cut);
            cs.lineTo(w - MARGIN, cut);
            cs.stroke();
            cs.setLineDashPattern(new float[]{}, 0);

            // ---- QR + footer
            float qrY = 46;
            cs.drawImage(qrImage, (w - QR_SIZE) / 2, qrY, QR_SIZE, QR_SIZE);
            String ref = "Order " + b.orderRef();
            text(cs, BOLD, 8, INK, (w - width(BOLD, 8, ref)) / 2, qrY - 13, ref);
            String code = t.code().toString().toUpperCase(Locale.ROOT);
            text(cs, REGULAR, 6, MUTED, (w - width(REGULAR, 6, code)) / 2, qrY - 23, code);
            String hint = "Show this QR at the entrance. One scan per ticket.";
            text(cs, REGULAR, 6.5f, MUTED, (w - width(REGULAR, 6.5f, hint)) / 2, 12, hint);

            if (t.status() != null && t.status() != TicketStatus.VALID) {
                String stamp = t.status().name();
                Color red = new Color(0xD3, 0x2F, 0x2F);
                float sw = width(BOLD, 22, stamp);
                fillRect(cs, Color.WHITE, (w - sw) / 2 - 8, qrY + QR_SIZE / 2 - 16, sw + 16, 30);
                text(cs, BOLD, 22, red, (w - width(BOLD, 22, stamp)) / 2, qrY + QR_SIZE / 2 - 8, stamp);
            }
        }
    }

    // ------------------------------------------------------------------ drawing helpers

    private static void label(PDPageContentStream cs, float x, float y, String s) throws IOException {
        text(cs, BOLD, 6.5f, MUTED, x, y, s);
    }

    private static void value(PDPageContentStream cs, float x, float y, float size, String s, float maxWidth)
            throws IOException {
        text(cs, BOLD, size, INK, x, y, fit(BOLD, size, safe(BOLD, s == null ? "-" : s), maxWidth));
    }

    private static void text(PDPageContentStream cs, PDFont font, float size, Color color, float x, float y, String s)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.setNonStrokingColor(color);
        cs.newLineAtOffset(x, y);
        cs.showText(s);
        cs.endText();
    }

    private static void fillRect(PDPageContentStream cs, Color color, float x, float y, float w, float h)
            throws IOException {
        cs.setNonStrokingColor(color);
        cs.addRect(x, y, w, h);
        cs.fill();
    }

    static float width(PDFont font, float size, String s) throws IOException {
        return font.getStringWidth(s) / 1000 * size;
    }

    /** Shortens with "..." until it fits. */
    static String fit(PDFont font, float size, String s, float maxWidth) throws IOException {
        if (width(font, size, s) <= maxWidth) return s;
        String cut = s;
        while (cut.length() > 1 && width(font, size, cut + "...") > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut.trim() + "...";
    }

    /** Word-wraps into at most maxLines lines; the last line is shortened if needed. */
    static List<String> wrap(PDFont font, float size, String s, float maxWidth, int maxLines) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        String[] words = s.split("\\s+");
        for (int i = 0; i < words.length; i++) {
            String candidate = line.isEmpty() ? words[i] : line + " " + words[i];
            if (width(font, size, candidate) <= maxWidth || line.isEmpty()) {
                line = new StringBuilder(candidate);
            } else {
                lines.add(line.toString());
                if (lines.size() == maxLines - 1) {
                    String rest = String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length));
                    lines.add(fit(font, size, rest, maxWidth));
                    return lines;
                }
                line = new StringBuilder(words[i]);
            }
        }
        if (!line.isEmpty()) lines.add(fit(font, size, line.toString(), maxWidth));
        return lines;
    }

    /** The 14 standard PDF fonts only cover Latin-1-ish text; anything else (e.g. Sinhala) becomes '?'. */
    static String safe(PDFont font, String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        s.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                sb.append(ch);
            } catch (IOException | IllegalArgumentException e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    private static String format(DateTimeFormatter f, Instant instant) {
        return instant == null ? "-" : f.format(instant);
    }

    private static String join(String a, String b) {
        if (a == null) return b;
        if (b == null || a.contains(b)) return a;
        return a + ", " + b;
    }

    static Color parseColor(String hex, Color fallback) {
        if (hex == null || !hex.matches("#?[0-9a-fA-F]{6}")) return fallback;
        return new Color(Integer.parseInt(hex.replace("#", ""), 16));
    }

    private static double luminance(Color c) {
        return (0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue()) / 255;
    }
}
