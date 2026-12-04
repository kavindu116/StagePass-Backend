package com.kavindu.stagepass.ticket.controller;

import com.kavindu.stagepass.ticket.dto.CheckInRequest;
import com.kavindu.stagepass.ticket.dto.CheckInResponse;
import com.kavindu.stagepass.ticket.dto.TicketBundle;
import com.kavindu.stagepass.ticket.render.QrCodeRenderer;
import com.kavindu.stagepass.ticket.render.TicketPdfRenderer;
import com.kavindu.stagepass.ticket.service.CheckInService;
import com.kavindu.stagepass.ticket.service.TicketBundleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

// TODO Phase 5: PDF/QR only for the order's owner; check-in only for ORGANIZER/STAFF roles
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Tickets", description = "E-ticket PDF, QR codes and gate check-in")
public class TicketController {

    private final TicketBundleService bundles;
    private final TicketPdfRenderer pdfRenderer;
    private final QrCodeRenderer qrRenderer;
    private final CheckInService checkInService;

    @GetMapping(value = "/orders/{orderRef}/tickets.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @Operation(summary = "All tickets of a confirmed order as a PDF (one page per ticket)")
    public ResponseEntity<byte[]> ticketsPdf(@PathVariable String orderRef) {
        TicketBundle bundle = bundles.forOrder(orderRef);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("stagepass-" + bundle.orderRef() + ".pdf").build().toString())
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .body(pdfRenderer.render(bundle));
    }

    @GetMapping(value = "/tickets/{code}/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    @Operation(summary = "The ticket's QR code (a signed token) as a PNG")
    public ResponseEntity<byte[]> qr(@PathVariable UUID code) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(qrRenderer.png(bundles.tokenFor(code), 360));
    }

    @PostMapping("/tickets/check-in")
    @Operation(summary = "Gate scanner: verify the QR and admit the ticket once (409 if already used)")
    public CheckInResponse checkIn(@Valid @RequestBody CheckInRequest request) {
        return checkInService.checkIn(request);
    }
}
