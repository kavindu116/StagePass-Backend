package com.kavindu.stagepass.payment.service;

/** What a payment notification did — logged and returned by the dev simulator. */
public enum WebhookResult {
    CONFIRMED,              // seats SOLD, tickets issued
    DUPLICATE,              // same delivery seen before -> nothing done
    PAYMENT_FAILED,         // customer's payment failed/cancelled; order stays PENDING so they can retry
    PAID_BUT_SEATS_GONE,    // money taken but someone else's order got the seats first -> refund needed
    DUPLICATE_PAYMENT,      // a second successful payment for an already confirmed order -> refund needed
    REJECTED,               // amount/currency doesn't match the order
    UNKNOWN_ORDER,
    IGNORED                 // pending / chargeback / order in a final state
}
