package com.finflow.notification.notification.template;

import com.fasterxml.jackson.databind.JsonNode;
import com.finflow.notification.common.Masking;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders {@code {{field}}} / {@code {{field|default}}} placeholders from the event payload.
 * Values are masked by field name (PAN/account/email/phone) and secrets are never rendered.
 * Money-like numeric fields are formatted with scale 2 / HALF_EVEN.
 */
@Component
public class TemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.]+)\\s*(?:\\|([^}]*))?}}");
    private static final Set<String> SECRET_KEYS = Set.of(
            "password", "otp", "pin", "cvv", "token", "secret", "accesstoken", "refreshtoken",
            "documentnumber", "pinhash", "firstpinhash"
    );
    private static final Pattern MONEY_KEY = Pattern.compile(
            ".*(amount|balance|due|limit|credit|principal|fee)$", Pattern.CASE_INSENSITIVE);
    private static final String MISSING = "-";

    public RenderedMessage render(NotificationTemplate template, JsonNode payload) {
        return new RenderedMessage(
                render(template.subjectTemplate(), payload).trim(),
                render(template.bodyTemplate(), payload).trim()
        );
    }

    public String render(String template, JsonNode payload) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String fallback = matcher.group(2);
            String value = resolve(payload, key);
            if (value == null) {
                value = fallback != null ? fallback.trim() : MISSING;
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString().replaceAll(" {2,}", " ").replace(" .", ".").replace(" ,", ",");
    }

    private static String resolve(JsonNode payload, String path) {
        if (payload == null) {
            return null;
        }
        JsonNode node = payload;
        for (String part : path.split("\\.")) {
            node = node == null ? null : node.get(part);
        }
        if (node == null || node.isNull() || node.isContainerNode()) {
            return null;
        }
        String leaf = path.contains(".") ? path.substring(path.lastIndexOf('.') + 1) : path;
        String raw = node.asText();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return format(leaf, node, raw.trim());
    }

    static String format(String key, JsonNode node, String raw) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (SECRET_KEYS.contains(lower)) {
            return "[redacted]";
        }
        if (lower.equals("pan") || lower.equals("cardnumber")) {
            return "XXXX" + Masking.last4(raw);
        }
        if (lower.equals("cardlast4")) {
            return Masking.last4(raw);
        }
        if (lower.startsWith("accountnumber")) {
            return Masking.account(raw);
        }
        if (lower.contains("email")) {
            return Masking.email(raw);
        }
        if (lower.contains("phone") || lower.contains("mobile")) {
            return Masking.phone(raw);
        }
        if (MONEY_KEY.matcher(key).matches()) {
            BigDecimal amount = toDecimal(node, raw);
            if (amount != null) {
                return amount.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
            }
        }
        return raw;
    }

    private static BigDecimal toDecimal(JsonNode node, String raw) {
        if (node.isNumber()) {
            return node.decimalValue();
        }
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
