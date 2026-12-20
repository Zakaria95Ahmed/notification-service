package com.example.notificationservice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateRenderingTests {

    private TemplateEngine templateEngine;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        SpringTemplateEngine springTemplateEngine = new SpringTemplateEngine();
        springTemplateEngine.setTemplateResolver(resolver);
        this.templateEngine = springTemplateEngine;
    }

    @Test
    void welcomeTemplateRendersFieldsAndEscapesScriptTagInName() {
        Context context = new Context();
        context.setVariable("firstName", "<script>alert(1)</script>");
        context.setVariable("lastName", "Doe");
        context.setVariable("email", "alice@novabank.local");
        context.setVariable("accountNumber", "0010000001");
        context.setVariable("bankName", "NOVA BANK");

        String html = templateEngine.process("welcome-email", context);

        assertThat(html)
                .contains("NOVA BANK")
                .contains("0010000001")
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
                .doesNotContain("<script>alert(1)</script>");
    }

    @Test
    void creditAlertTemplateRendersCurrencyAmountAsPlainTextAndEscapesScriptTagInName() {
        Context context = new Context();
        context.setVariable("name", "<script>xss()</script>");
        context.setVariable("bankName", "NOVA BANK");
        context.setVariable("currency", "EUR");
        context.setVariable("amount", new BigDecimal("125.50"));
        context.setVariable("reference", "DEP-123");
        context.setVariable("accountNumber", "0010000001");
        context.setVariable("description", "Deposit");
        context.setVariable("date", "2026-12-20T12:00:00Z");
        context.setVariable("balance", new BigDecimal("1125.50"));

        String html = templateEngine.process("credit-alert", context);

        assertThat(html)
                .contains("EUR 125.50")
                .contains("DEP-123")
                .contains("&lt;script&gt;xss()&lt;/script&gt;")
                .doesNotContain("<script>xss()</script>");
    }

    @Test
    void debitAlertTemplateRendersCurrencyAmountAsPlainTextAndEscapesScriptTagInName() {
        Context context = new Context();
        context.setVariable("name", "<script>bad()</script>");
        context.setVariable("bankName", "NOVA BANK");
        context.setVariable("currency", "USD");
        context.setVariable("amount", new BigDecimal("55.25"));
        context.setVariable("reference", "WID-456");
        context.setVariable("accountNumber", "0010000001");
        context.setVariable("description", "ATM");
        context.setVariable("date", "2026-12-20T12:00:00Z");
        context.setVariable("balance", new BigDecimal("944.75"));

        String html = templateEngine.process("debit-alert", context);

        assertThat(html)
                .contains("USD 55.25")
                .contains("WID-456")
                .contains("&lt;script&gt;bad()&lt;/script&gt;")
                .doesNotContain("<script>bad()</script>");
    }
}