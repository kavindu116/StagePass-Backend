package com.kavindu.stagepass.payment.payhere;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * app.payhere.* — credentials come from .env, never from code.
 *
 * mode SIMULATOR: no PayHere account needed. The "Pay" button calls a dev-only endpoint that builds a
 *                 correctly signed PayHere notification and feeds it through the SAME webhook code.
 * mode SANDBOX:   real PayHere sandbox. notifyUrl must be reachable from the internet (e.g. ngrok).
 */
@ConfigurationProperties(prefix = "app.payhere")
public record PayHereProperties(
        @DefaultValue("SANDBOX") Mode mode,
        String merchantId,
        String merchantSecret,
        @DefaultValue("https://sandbox.payhere.lk/pay/checkout") String checkoutUrl,
        String notifyUrl,
        @DefaultValue("http://localhost:3000") String frontendUrl
) {
    public enum Mode { SIMULATOR, SANDBOX }
}
