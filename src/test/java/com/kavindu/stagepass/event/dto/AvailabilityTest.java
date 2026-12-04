package com.kavindu.stagepass.event.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Plain unit test — no Spring, runs in milliseconds. */
class AvailabilityTest {

    @Test
    void noSeatsLeft_isSoldOut() {
        assertThat(Availability.of(160, 0)).isEqualTo(Availability.SOLD_OUT);
        assertThat(Availability.of(0, 0)).isEqualTo(Availability.SOLD_OUT);
    }

    @Test
    void twentyPercentOrLess_isSellingFast() {
        assertThat(Availability.of(100, 20)).isEqualTo(Availability.SELLING_FAST);
        assertThat(Availability.of(100, 1)).isEqualTo(Availability.SELLING_FAST);
    }

    @Test
    void moreThanTwentyPercent_isAvailable() {
        assertThat(Availability.of(100, 21)).isEqualTo(Availability.AVAILABLE);
        assertThat(Availability.of(160, 160)).isEqualTo(Availability.AVAILABLE);
    }
}
