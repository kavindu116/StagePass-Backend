package com.kavindu.stagepass.notification;

import com.kavindu.stagepass.ticket.dto.TicketBundle;
import com.kavindu.stagepass.ticket.dto.TicketView;
import com.kavindu.stagepass.ticket.render.TicketPdfRenderer;

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Subject, plain-text and HTML body of the "your tickets" email. Pure functions: easy to test. */
final class TicketEmailComposer {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH).withZone(TicketPdfRenderer.ZONE);

    private TicketEmailComposer() {
    }

    static String subject(TicketBundle b) {
        return "Your tickets for " + b.eventTitle() + " (" + b.orderRef() + ")";
    }

    static String plainText(TicketBundle b, String bookingUrl) {
        StringBuilder sb = new StringBuilder()
                .append("Hi ").append(firstName(b.contactName())).append(",\n\n")
                .append("You're going to ").append(b.eventTitle()).append("!\n\n")
                .append("When:  ").append(WHEN.format(b.startsAt())).append('\n')
                .append("Where: ").append(b.venue()).append(", ").append(b.city()).append('\n')
                .append("Order: ").append(b.orderRef()).append('\n')
                .append("Total: ").append(money(b)).append("\n\nSeats:\n");
        for (TicketView t : b.tickets()) {
            sb.append("  - ").append(t.seat()).append(" (").append(t.tier()).append(")\n");
        }
        return sb.append("\nYour tickets are attached as a PDF - show the QR code at the entrance.\n")
                .append("View your booking: ").append(bookingUrl).append("\n\nStagepass").toString();
    }

    static String html(TicketBundle b, String bookingUrl) {
        String tint = b.tintColor() != null && b.tintColor().matches("#[0-9a-fA-F]{6}") ? b.tintColor() : "#4B2E83";
        StringBuilder rows = new StringBuilder();
        for (TicketView t : b.tickets()) {
            rows.append("""
                    <tr><td style="padding:8px 0;border-bottom:1px solid #eee;font-weight:700">%s</td>
                    <td style="padding:8px 0;border-bottom:1px solid #eee">%s</td>
                    <td style="padding:8px 0;border-bottom:1px solid #eee;color:#666">%s</td></tr>
                    """.formatted(esc(t.seat()), esc(t.tier()), esc(t.attendeeName() == null ? "" : t.attendeeName())));
        }
        return """
                <!doctype html>
                <html><body style="margin:0;background:#f4f4f7;font-family:Helvetica,Arial,sans-serif;color:#1a1a2e">
                <table width="100%%" cellpadding="0" cellspacing="0"><tr><td align="center" style="padding:24px">
                <table width="560" cellpadding="0" cellspacing="0" style="background:#fff;border-radius:12px;overflow:hidden">
                  <tr><td style="background:%s;color:#fff;padding:28px 32px">
                    <div style="font-size:12px;letter-spacing:2px;opacity:.8">STAGEPASS</div>
                    <div style="font-size:24px;font-weight:700;margin-top:6px">You're going!</div>
                    <div style="font-size:16px;margin-top:4px">%s</div>
                  </td></tr>
                  <tr><td style="padding:28px 32px">
                    <p style="margin:0 0 16px">Hi %s, your booking is confirmed.</p>
                    <p style="margin:0 0 4px"><b>When:</b> %s</p>
                    <p style="margin:0 0 4px"><b>Where:</b> %s, %s</p>
                    <p style="margin:0 0 20px"><b>Order:</b> %s &middot; %s</p>
                    <table width="100%%" cellpadding="0" cellspacing="0" style="font-size:14px">
                      <tr style="color:#888;font-size:11px;text-transform:uppercase"><td>Seat</td><td>Tier</td><td>Attendee</td></tr>
                      %s
                    </table>
                    <p style="margin:24px 0 0">Your tickets are attached as a PDF. Show the QR code at the entrance &mdash; each ticket can be scanned once.</p>
                    <p style="margin:24px 0 0"><a href="%s" style="background:%s;color:#fff;text-decoration:none;padding:12px 20px;border-radius:8px;display:inline-block">View booking</a></p>
                  </td></tr>
                </table>
                <p style="font-size:11px;color:#999">You received this because you booked on Stagepass.</p>
                </td></tr></table>
                </body></html>
                """.formatted(tint, esc(b.eventTitle()), esc(firstName(b.contactName())), esc(WHEN.format(b.startsAt())),
                esc(b.venue()), esc(b.city()), esc(b.orderRef()), esc(money(b)), rows, esc(bookingUrl), tint);
    }

    private static String money(TicketBundle b) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.ENGLISH);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return b.currency() + " " + f.format(b.total());
    }

    private static String firstName(String name) {
        if (name == null || name.isBlank()) return "there";
        return name.trim().split("\\s+")[0];
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
