package com.kavindu.stagepass.payment.payhere;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.internal.util.StringUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class PayHereConfig {

    // Test-only credentials for the built-in simulator (no real PayHere account involved)
    private static final String SIMULATOR_MERCHANT_ID = "1234450";
    private static final String SIMULATOR_SECRET = "MjAzNjY0NjAyOTIxMjYzODMzNzUxMjU4NzM4MDc3Mjc4NDI3ODc0NQ==";

    @Bean
    public PayHereSigner payHereSigner(PayHereProperties properties) {
        boolean hasCredentials = StringUtils.hasText(properties.merchantId())
                && StringUtils.hasText(properties.merchantSecret());

        if (hasCredentials) {
            return new PayHereSigner(properties.merchantId(), properties.merchantSecret());
        }
        if (properties.mode() == PayHereProperties.Mode.SIMULATOR) {
            log.warn("PayHere credentials not set - using test credentials for the SIMULATOR");
            return new PayHereSigner(SIMULATOR_MERCHANT_ID, SIMULATOR_SECRET);
        }
        // SANDBOX (or prod) without credentials: refuse to start, and say exactly what to set
        throw new IllegalStateException(
                "PayHere mode is " + properties.mode() + " but PAYHERE_MERCHANT_ID / PAYHERE_MERCHANT_SECRET "
                        + "are empty. Set them in .env, or use app.payhere.mode=SIMULATOR for local testing.");
    }
}
