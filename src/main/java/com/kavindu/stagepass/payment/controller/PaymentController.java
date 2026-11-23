package com.kavindu.stagepass.payment.controller;

import com.kavindu.stagepass.payment.payhere.PayHereNotification;
import com.kavindu.stagepass.payment.payhere.PaymentSessionResponse;
import com.kavindu.stagepass.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "PayHere checkout + payment notifications")
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping("/orders/{orderRef}/payment-session")
    @Operation(summary = "Signed PayHere checkout fields for a PENDING order")
    public PaymentSessionResponse createSession(@PathVariable String orderRef) {
        return paymentService.createSession(orderRef);
    }

    /**
     * PayHere -> us (server to server), form-encoded. Must be reachable from the internet.
     * Returns 200 for anything we handled (including duplicates) so PayHere stops retrying;
     * a bad signature gets 400.
     */
    @PostMapping(value = "/payments/payhere/notify", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @Operation(summary = "PayHere notify_url (called by PayHere, not by the browser)")
    public ResponseEntity<String> payHereNotify(@RequestParam MultiValueMap<String, String> form) {
        paymentService.handlePayHereNotification(PayHereNotification.from(form));
        return ResponseEntity.ok("OK");
    }
}
