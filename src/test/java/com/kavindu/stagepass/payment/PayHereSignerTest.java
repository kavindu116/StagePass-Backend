package com.kavindu.stagepass.payment;

import com.kavindu.stagepass.payment.payhere.PayHereSigner;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Expected values were computed independently (Python hashlib) from the formulas in PayHere's docs,
 * so this test checks our implementation against the spec — not against itself.
 */
class PayHereSignerTest {

    private final PayHereSigner signer = new PayHereSigner("1211149", "testsecret");

    @Test
    void checkoutHash_matchesPayHereFormula() {
        assertThat(signer.checkoutHash("ItemNo12345", new BigDecimal("1000"), "LKR"))
                .isEqualTo("157365BBAF81B09B3FEC1749C1ED915D");
        assertThat(signer.checkoutHash("SP-7K3Q9X", new BigDecimal("16300.0"), "LKR"))
                .isEqualTo("BAA2F96DA62DCFA4A02E456EFBA80500");
    }

    @Test
    void amountIsAlwaysTwoDecimals() {
        assertThat(PayHereSigner.formatAmount(new BigDecimal("1000"))).isEqualTo("1000.00");
        assertThat(PayHereSigner.formatAmount(new BigDecimal("16300.5"))).isEqualTo("16300.50");
        assertThat(PayHereSigner.formatAmount(new BigDecimal("1E+3"))).isEqualTo("1000.00");   // no "1E+3"
    }

    @Test
    void verify_acceptsGenuineNotification() {
        assertThat(signer.verify("1211149", "ItemNo12345", "1000.00", "LKR", "2",
                "5A638B69DFE6FA6427CCE00B06B3EE2B")).isTrue();
        assertThat(signer.verify("1211149", "ItemNo12345", "1000.00", "LKR", "2",
                "5a638b69dfe6fa6427cce00b06b3ee2b")).isTrue();   // case-insensitive
    }

    @Test
    void verify_rejectsTampering() {
        String sig = "5A638B69DFE6FA6427CCE00B06B3EE2B";
        assertThat(signer.verify("1211149", "ItemNo12345", "1.00", "LKR", "2", sig)).isFalse();      // amount changed
        assertThat(signer.verify("1211149", "ItemNo12345", "1000.00", "LKR", "-2", sig)).isFalse();  // status changed
        assertThat(signer.verify("9999999", "ItemNo12345", "1000.00", "LKR", "2", sig)).isFalse();   // other merchant
        assertThat(signer.verify("1211149", "ItemNo12345", "1000.00", "LKR", "2", null)).isFalse();
    }

    @Test
    void missingCredentials_failFast() {
        assertThatThrownBy(() -> new PayHereSigner("", "x")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PayHereSigner("1", null)).isInstanceOf(IllegalStateException.class);
    }
}
