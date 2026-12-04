package com.kavindu.stagepass.ticket;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.kavindu.stagepass.entity.Enums.TicketStatus;
import com.kavindu.stagepass.ticket.dto.TicketBundle;
import com.kavindu.stagepass.ticket.dto.TicketView;
import com.kavindu.stagepass.ticket.render.QrCodeRenderer;
import com.kavindu.stagepass.ticket.render.TicketPdfRenderer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TicketRenderingTest {

    private final QrCodeRenderer qr = new QrCodeRenderer();
    private final TicketPdfRenderer pdf = new TicketPdfRenderer(qr);

    @Test
    void qrCode_decodesBackToTheToken() throws Exception {
        String token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI0MiJ9.c2lnbmF0dXJl";
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(qr.image(token, 300))));

        assertThat(new QRCodeReader().decode(bitmap).getText()).isEqualTo(token);
    }

    @Test
    void pdf_hasOnePagePerTicket_withSeatAndOrderRef() throws Exception {
        TicketBundle bundle = new TicketBundle("SP-TEST01", "Jazz Night - සිංහල title", "#4B2E83", "Night 1",
                Instant.parse("2026-12-14T13:30:00Z"), Instant.parse("2026-12-14T12:30:00Z"),
                "Nelum Pokuna", "Colombo 07", "Colombo", "Kavindu Lakshan", "k@example.com",
                new BigDecimal("7300.00"), "LKR",
                List.of(ticket("C7", TicketStatus.VALID), ticket("C8", TicketStatus.USED)));

        byte[] bytes = pdf.render(bundle);

        try (PDDocument doc = PDDocument.load(bytes)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("SP-TEST01", "C7", "C8", "Mon 14 Dec 2026, 7:00 PM", "USED");
        }
    }

    private static TicketView ticket(String seat, TicketStatus status) {
        return new TicketView(UUID.randomUUID(), seat, "MAIN", "Gold", "#FFB02E", null,
                new BigDecimal("3500.00"), status, "token-" + seat);
    }
}
