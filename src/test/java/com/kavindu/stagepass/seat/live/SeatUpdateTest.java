package com.kavindu.stagepass.seat.live;

import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatState;
import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Plain unit tests for the message formats (no Redis, no Spring). */
class SeatUpdateTest {

    @Test
    void encodeDecode_roundTrip() {
        SeatUpdate update = new SeatUpdate(12L, SeatState.HELD, List.of(621L, 622L));
        assertThat(update.encode()).isEqualTo("12|HELD|621,622");
        assertThat(SeatUpdate.decode("12|HELD|621,622")).isEqualTo(update);
    }

    @Test
    void decode_rejectsGarbage() {
        assertThat(SeatUpdate.decode("hello")).isNull();
        assertThat(SeatUpdate.decode("1|NOT_A_STATE|5")).isNull();
        assertThat(SeatUpdate.decode("x|HELD|5")).isNull();
    }

    @Test
    void parseSeatKey_onlyAcceptsSeatKeys() {
        assertThat(SeatHoldStore.parseSeatKey("stagepass:seat:3:621")).isEqualTo(new SeatHoldStore.SeatKey(3L, 621L));
        assertThat(SeatHoldStore.parseSeatKey("stagepass:hold:7b1f4f0e-2c55")).isNull();   // hold record expiring
        assertThat(SeatHoldStore.parseSeatKey("someone:else:key")).isNull();
        assertThat(SeatHoldStore.parseSeatKey("stagepass:seat:abc:1")).isNull();
    }
}
