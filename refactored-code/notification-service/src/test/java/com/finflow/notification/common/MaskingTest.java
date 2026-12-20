package com.finflow.notification.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MaskingTest {

    @Test
    void masksEmail() {
        assertThat(Masking.email("john.doe@domain.com")).isEqualTo("j***@d***.com");
        assertThat(Masking.email("bad")).isEqualTo("***");
    }

    @Test
    void masksPhoneToLast4() {
        assertThat(Masking.phone("+91 98765 43210")).isEqualTo("********3210");
    }

    @Test
    void masksAccountAndPan() {
        assertThat(Masking.account("501234567890")).isEqualTo("****7890");
        assertThat(Masking.pan("4111111111111111")).isEqualTo("411111******1111");
        assertThat(Masking.last4("12")).isEqualTo("****");
    }
}
