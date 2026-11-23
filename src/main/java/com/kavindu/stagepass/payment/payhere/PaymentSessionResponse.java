package com.kavindu.stagepass.payment.payhere;

import java.util.Map;

/**
 * What the browser needs to start paying.
 * SANDBOX:   build a <form method="post" action="{actionUrl}"> with these fields and submit it.
 * SIMULATOR: call POST /api/dev/payhere/simulate instead (fields are still filled, for inspection).
 */
public record PaymentSessionResponse(
        PayHereProperties.Mode mode,
        String actionUrl,
        Map<String, String> fields
) {
}
