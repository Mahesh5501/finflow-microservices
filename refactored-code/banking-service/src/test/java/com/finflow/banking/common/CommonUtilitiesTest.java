package com.finflow.banking.common;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonUtilitiesTest {

    @Test
    void masksAccountPanAndEmail() {
        assertThat(Masking.account("501234567890")).isEqualTo("********7890");
        assertThat(Masking.pan("4111111111111111")).isEqualTo("411111******1111");
        assertThat(Masking.email("john@domain.com")).isEqualTo("j***@d***.com");
        assertThat(Masking.account("12")).isEqualTo("****");
    }

    @Test
    void cursorRoundTripsAndPagesKeyset() {
        Instant ts = Instant.parse("2026-12-18T06:00:00.123Z");
        CursorCodec.Position position = CursorCodec.decode(CursorCodec.encode(ts, 42L));
        assertThat(position.createdAt()).isEqualTo(ts);
        assertThat(position.id()).isEqualTo(42L);

        record Row(Instant createdAt, long id) {
        }
        List<Row> rows = List.of(new Row(ts, 3), new Row(ts, 2), new Row(ts, 1));
        CursorPage<Long> page = CursorCodec.page(rows, 2, Row::createdAt, Row::id, Row::id);
        assertThat(page.items()).containsExactly(3L, 2L);
        assertThat(page.hasMore()).isTrue();
        assertThat(CursorCodec.decode(page.nextCursor()).id()).isEqualTo(2L);

        CursorPage<Long> last = CursorCodec.page(rows.subList(0, 1), 2, Row::createdAt, Row::id, Function.<Long>identity()
                .compose(Row::id));
        assertThat(last.hasMore()).isFalse();
        assertThat(last.nextCursor()).isNull();
    }

    @Test
    void invalidCursorAndLimitAreRejected() {
        assertThatThrownBy(() -> CursorCodec.decode("not-a-cursor!!")).extracting("code").isEqualTo("INVALID_CURSOR");
        assertThatThrownBy(() -> CursorCodec.limit(0)).extracting("code").isEqualTo("INVALID_LIMIT");
        assertThatThrownBy(() -> CursorCodec.limit(101)).extracting("code").isEqualTo("INVALID_LIMIT");
    }

    @Test
    void moneyUsesScaleFourAndRejectsNonPositive() {
        assertThat(Money.positive(new BigDecimal("10.5"), "amount")).isEqualTo(new BigDecimal("10.5000"));
        assertThatThrownBy(() -> Money.positive(BigDecimal.ZERO, "amount")).extracting("code").isEqualTo("INVALID_AMOUNT");
        assertThatThrownBy(() -> Money.positive(new BigDecimal("1.00001"), "amount")).extracting("code")
                .isEqualTo("INVALID_AMOUNT");
    }
}
