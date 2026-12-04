package com.kavindu.stagepass.payment.controller;

import com.kavindu.stagepass.auth.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.order.dto.OrderResponse;
import com.kavindu.stagepass.order.service.OrderService;
import com.kavindu.stagepass.payment.payhere.PayHereNotification;
import com.kavindu.stagepass.payment.payhere.PayHereProperties;
import com.kavindu.stagepass.payment.payhere.PayHereSigner;
import com.kavindu.stagepass.payment.service.PaymentService;
import com.kavindu.stagepass.payment.service.WebhookResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.ThreadLocalRandom;

/**
 * DEV ONLY (profile "dev" + app.payhere.mode=SIMULATOR).
 * Pretends to be PayHere: builds the notification PayHere would send — signed with the merchant
 * secret — and runs it through the exact same handler as the real notify_url. No account, no ngrok.
 */
@Profile("dev")
@RestController
@RequestMapping("/api/dev/payhere")
@RequiredArgsConstructor
@Tag(name = "Dev: PayHere simulator")
public class PayHereSimulatorController {

    public enum Outcome { SUCCESS, FAILED, CANCELLED }

    public record SimulateRequest(@NotBlank String orderRef, @NotNull Outcome outcome) {
    }

    public record SimulateResponse(WebhookResult result, OrderResponse order) {
    }

    private final PayHereProperties payHere;
    private final PayHereSigner signer;
    private final PaymentService paymentService;
    private final OrderService orderService;

    @PostMapping("/simulate")
    @Operation(summary = "Simulate PayHere calling notify_url for an order (SUCCESS / FAILED / CANCELLED)")
    public SimulateResponse simulate(@Valid @RequestBody SimulateRequest request, @AuthenticationPrincipal Jwt jwt) {
        AuthUser me = AuthUser.from(jwt);
        if (payHere.mode() != PayHereProperties.Mode.SIMULATOR) {
            throw new ResourceNotFoundException("Endpoint", "/api/dev/payhere/simulate");
        }
        OrderResponse order = orderService.getOrder(request.orderRef(), me);

        String status = switch (request.outcome()) {
            case SUCCESS -> PayHereNotification.SUCCESS;
            case FAILED -> PayHereNotification.FAILED;
            case CANCELLED -> PayHereNotification.CANCELED;
        };
        String amount = PayHereSigner.formatAmount(order.total());

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("merchant_id", signer.merchantId());
        form.add("order_id", order.orderRef());
        form.add("payment_id", "SIM" + ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L));
        form.add("payhere_amount", amount);
        form.add("payhere_currency", order.currency());
        form.add("status_code", status);
        form.add("md5sig", signer.notificationSignature(order.orderRef(), amount, order.currency(), status));
        form.add("method", "VISA");
        form.add("status_message", request.outcome() == Outcome.SUCCESS ? "Successfully completed the payment." : "Payment declined (simulated)");
        form.add("card_no", "************4242");

        WebhookResult result = paymentService.handlePayHereNotification(PayHereNotification.from(form));
        return new SimulateResponse(result, orderService.getOrder(request.orderRef(), me));
    }
}
