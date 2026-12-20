package com.finflow.notification.notification.template;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TemplateRendererTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TemplateRenderer renderer = new TemplateRenderer();
    private final TemplateRegistry registry = new TemplateRegistry();

    @Test
    void rendersTransactionPostedWithMoneyFormatting() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"transactionId":"TXN-1","accountId":"ACC-9","type":"DEPOSIT","direction":"CREDIT",
                 "amount":1500.5,"currency":"INR","balanceAfter":"10250.125","reference":"REF-77"}
                """);
        NotificationTemplate template = registry.find("banking.transaction.posted", 1).orElseThrow();

        RenderedMessage message = renderer.render(template, payload);

        assertThat(message.subject()).isEqualTo("CREDIT alert: INR 1500.50");
        assertThat(message.body())
                .contains("DEPOSIT CREDIT of INR 1500.50")
                .contains("account ACC-9")
                .contains("Balance: INR 10250.12")
                .contains("Ref: REF-77.");
    }

    @Test
    void usesDefaultsForMissingFields() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"userId\":42}");
        NotificationTemplate template = registry.find("identity.kyc.rejected", 1).orElseThrow();

        RenderedMessage message = renderer.render(template, payload);

        assertThat(message.body()).contains("Reason: not specified.");
    }

    @Test
    void missingFieldWithoutDefaultRendersDash() throws Exception {
        String rendered = renderer.render("Status {{status}} now", objectMapper.readTree("{}"));

        assertThat(rendered).isEqualTo("Status - now");
    }

    @Test
    void masksAccountNumbersCardsAndContactData() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"accountNumberMasked":"501234567890","cardLast4":"4111111111111111",
                 "cardNumber":"4111111111111111","email":"john.doe@example.com","phone":"+919876543210"}
                """);

        String rendered = renderer.render(
                "{{accountNumberMasked}} {{cardLast4}} {{cardNumber}} {{email}} {{phone}}", payload);

        assertThat(rendered).isEqualTo("****7890 1111 XXXX1111 j***@e***.com ********3210");
        assertThat(rendered).doesNotContain("4111111111111111").doesNotContain("501234567890");
    }

    @Test
    void neverRendersSecrets() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"otp\":\"123456\",\"pin\":\"9999\",\"password\":\"p@ss\"}");

        String rendered = renderer.render("{{otp}} {{pin}} {{password}}", payload);

        assertThat(rendered).isEqualTo("[redacted] [redacted] [redacted]");
    }

    @Test
    void rendersStatementWithCardLast4() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"statementId":"ST-1","cardLast4":"4242","totalDue":12000,"minimumDue":600,"dueDate":"2027-01-07"}
                """);
        NotificationTemplate template = registry.find("credit.statement.generated", 1).orElseThrow();

        RenderedMessage message = renderer.render(template, payload);

        assertThat(message.body()).isEqualTo(
                "Statement for card ending 4242: total due INR 12000.00, minimum due INR 600.00, payable by 2027-01-07.");
    }
}
