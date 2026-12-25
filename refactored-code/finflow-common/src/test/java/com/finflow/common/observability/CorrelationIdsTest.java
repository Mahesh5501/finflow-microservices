package com.finflow.common.observability;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorrelationIdsTest {

    @AfterEach
    void clear() {
        CorrelationIds.clear();
    }

    @Test
    void keepsSafeInboundId() {
        assertEquals("order-42", CorrelationIds.sanitizeOrGenerate("  order-42  "));
    }

    @Test
    void replacesUnsafeInboundId() {
        String generated = CorrelationIds.sanitizeOrGenerate("bad id\n");
        assertNotEquals("bad id\n", generated);
        assertTrue(generated.length() > 10);
    }

    @Test
    @Disabled
    void currentOrNewReusesMdcValue() {
        CorrelationIds.set("cid-1");
        assertEquals("cid-1", CorrelationIds.currentOrNew());
    }
}
