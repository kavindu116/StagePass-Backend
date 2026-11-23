package com.kavindu.stagepass.payment.payhere;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * PayHere's two signatures (from the PayHere Checkout API docs):
 *
 *   hash   = UPPER(MD5(merchant_id + order_id + amount(2dp) + currency + UPPER(MD5(merchant_secret))))
 *   md5sig = UPPER(MD5(merchant_id + order_id + payhere_amount + payhere_currency + status_code
 *                      + UPPER(MD5(merchant_secret))))
 *
 * The secret never leaves the server: the browser only ever sees the final hash.
 * Plain JDK, no Spring — easy to unit test.
 */
public final class PayHereSigner {

    private final String merchantId;
    private final String hashedSecret;   // UPPER(MD5(secret)), computed once

    public PayHereSigner(String merchantId, String merchantSecret) {
        if (merchantId == null || merchantId.isBlank() || merchantSecret == null || merchantSecret.isBlank()) {
            throw new IllegalStateException("PayHere merchant id and secret must be configured");
        }
        this.merchantId = merchantId;
        this.hashedSecret = md5Upper(merchantSecret);
    }

    /** "1500" -> "1500.00", like PHP number_format($amount, 2, '.', '') in PayHere's samples. */
    public static String formatAmount(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** The "hash" field sent with the checkout form. */
    public String checkoutHash(String orderId, BigDecimal amount, String currency) {
        return md5Upper(merchantId + orderId + formatAmount(amount) + currency + hashedSecret);
    }

    /** What md5sig must be for a notification with these values. */
    public String notificationSignature(String orderId, String payhereAmount, String currency, String statusCode) {
        return md5Upper(merchantId + orderId + payhereAmount + currency + statusCode + hashedSecret);
    }

    /** Constant-time comparison, so response timing can't leak how much of a forged signature was right. */
    public boolean verify(String notifyMerchantId, String orderId, String payhereAmount, String currency,
                          String statusCode, String md5sig) {
        if (md5sig == null || !merchantId.equals(notifyMerchantId)) {
            return false;
        }
        String expected = notificationSignature(orderId, payhereAmount, currency, statusCode);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                md5sig.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    public String merchantId() {
        return merchantId;
    }

    static String md5Upper(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
