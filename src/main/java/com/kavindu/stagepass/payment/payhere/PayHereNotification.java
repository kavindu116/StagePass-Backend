package com.kavindu.stagepass.payment.payhere;

import org.springframework.util.MultiValueMap;

import java.util.LinkedHashMap;
import java.util.Map;

/** What PayHere POSTs to notify_url (application/x-www-form-urlencoded). */
public record PayHereNotification(
        String merchantId,
        String orderId,
        String paymentId,
        String payhereAmount,
        String payhereCurrency,
        String statusCode,      // 2 success, 0 pending, -1 canceled, -2 failed, -3 charged back
        String md5sig,
        String method,          // VISA, MASTER, AMEX, EZCASH, MCASH, GENIE, FRIMI ...
        String statusMessage,
        String cardNo,          // already masked by PayHere, e.g. ************1292
        Map<String, String> raw // everything, for the audit table
) {
    public static final String SUCCESS = "2";
    public static final String PENDING = "0";
    public static final String CANCELED = "-1";
    public static final String FAILED = "-2";
    public static final String CHARGED_BACK = "-3";

    public static PayHereNotification from(MultiValueMap<String, String> form) {
        Map<String, String> raw = new LinkedHashMap<>();
        form.forEach((k, v) -> raw.put(k, v == null || v.isEmpty() ? null : v.get(0)));
        return new PayHereNotification(
                raw.get("merchant_id"), raw.get("order_id"), raw.get("payment_id"),
                raw.get("payhere_amount"), raw.get("payhere_currency"), raw.get("status_code"),
                raw.get("md5sig"), raw.get("method"), raw.get("status_message"), raw.get("card_no"),
                raw);
    }

    /** One delivery = one (payment, status) pair. A retry of the same delivery has the same key. */
    public String eventKey() {
        return paymentId + ":" + statusCode;
    }
}
