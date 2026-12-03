package com.readyroad.readyroadbackend.payment;

import static org.assertj.core.api.Assertions.*;

import com.stripe.StripeClient;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StripeCheckoutGatewayTest {

    @ParameterizedTest
    @CsvSource({"open, unpaid, true, expired, true, 1", "expired, unpaid, true, expired, true, 0", "complete, paid, true, expired, false, 0", "complete, unpaid, true, expired, false, 0", "open, unpaid, false, expired, false, 0", "open, unpaid, true, open, false, 1"})
    void validatesSafeLocaleExpiration(String status, String paymentStatus, boolean matchingMetadata, String expiryStatus, boolean expected, int expectedPosts) throws Exception {
        Purchase purchase = new Purchase();
        purchase.setId(UUID.randomUUID());
        purchase.setUserId(42L);
        purchase.setPlan(PaymentPlan.RIJVIA_1_WEEK);
        purchase.setStatus(PurchaseStatus.PENDING);
        purchase.setCheckoutSessionId("cs_locale_fixture");
        var posts = new java.util.concurrent.atomic.AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/checkout/sessions/cs_locale_fixture", exchange -> {
            boolean expire = "POST".equals(exchange.getRequestMethod());
            if (expire) posts.incrementAndGet();
            String body = String.format("{\"id\":\"cs_locale_fixture\",\"object\":\"checkout.session\",\"status\":\"%s\",\"payment_status\":\"%s\",\"metadata\":{\"purchase_id\":\"%s\",\"user_id\":\"%s\",\"plan\":\"RIJVIA_1_WEEK\"}}", expire ? expiryStatus : status, paymentStatus, purchase.getId(), matchingMetadata ? "42" : "99");
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            StripeClient client = StripeClient.builder().setApiKey("sk_test_offline_fixture_not_a_real_key").setApiBase("http://127.0.0.1:" + server.getAddress().getPort()).build();
            var settings = new PaymentConfiguration.PaymentSettings("unused", "unused", Map.of(), "https://rijvia.example");
            assertThat(new StripeCheckoutGateway(client, settings).expireForLocaleChange(purchase)).isEqualTo(expected);
            assertThat(posts.get()).isEqualTo(expectedPosts);
        } finally { server.stop(0); }
    }

    @ParameterizedTest
    @CsvSource({"en, /checkout/, RIJVIA_1_WEEK, false, false", "ar, /ar/checkout/, RIJVIA_1_WEEK, false, false", "nl, /nl/checkout/, RIJVIA_1_WEEK, false, false", "fr, /fr/checkout/, RIJVIA_1_WEEK, false, false", "en, /checkout/, RIJVIA_1_WEEK, true, false", "ar, /ar/checkout/, RIJVIA_1_WEEK, true, false", "nl, /nl/checkout/, RIJVIA_1_WEEK, true, false", "fr, /fr/checkout/, RIJVIA_1_WEEK, true, false", "en, /checkout/, RIJVIA_2_WEEKS, true, false", "ar, /ar/checkout/, RIJVIA_2_WEEKS, true, false", "nl, /nl/checkout/, RIJVIA_2_WEEKS, true, false", "fr, /fr/checkout/, RIJVIA_2_WEEKS, true, false", "en, /checkout/, RIJVIA_4_WEEKS, true, false", "ar, /ar/checkout/, RIJVIA_4_WEEKS, true, false", "nl, /nl/checkout/, RIJVIA_4_WEEKS, true, false", "fr, /fr/checkout/, RIJVIA_4_WEEKS, true, false", "en, /checkout/, RIJVIA_1_WEEK, false, true", "ar, /ar/checkout/, RIJVIA_1_WEEK, false, true", "nl, /nl/checkout/, RIJVIA_1_WEEK, false, true", "fr, /fr/checkout/, RIJVIA_1_WEEK, false, true"})
    void sendsOneTimePriceValidatedReturnUrlsOwnershipMetadataAndStableStripeIdempotencyKey(String locale, String returnPath, PaymentPlan plan, boolean localized, boolean beforeCutover) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> idempotency = new AtomicReference<>();
        server.createContext("/v1/checkout/sessions", exchange -> {
            requestBody.set(URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), StandardCharsets.UTF_8));
            idempotency.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            byte[] response = "{\"id\":\"cs_offline_fixture\",\"object\":\"checkout.session\",\"url\":\"https://checkout.stripe.com/c/pay/offline\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            StripeClient client = StripeClient.builder().setApiKey("sk_test_offline_fixture_not_a_real_key")
                    .setApiBase("http://127.0.0.1:" + server.getAddress().getPort()).build();
            var settings = new PaymentConfiguration.PaymentSettings("unused", "unused",
                    Map.of(plan, "price_configured_week"), "https://rijvia.example", (localized || beforeCutover) ? Map.of(plan.name() + "." + locale, "price_localized_" + plan.name() + "_" + locale) : Map.of(), (localized || beforeCutover) ? java.time.Instant.parse("2026-12-03T20:00:00Z") : null);
            Purchase purchase = new Purchase();
            purchase.setId(UUID.randomUUID()); purchase.setPlan(plan);
            purchase.setUserId(42L);
            purchase.setCheckoutLocale(locale); purchase.setClientRequestId("stable-request"); purchase.setCreatedAt(java.time.Instant.parse(beforeCutover ? "2026-12-03T19:59:59Z" : "2026-12-03T20:00:00Z"));
            assertThat(new StripeCheckoutGateway(client, settings).create(purchase, "student@example.com").getId()).isEqualTo("cs_offline_fixture");
            assertThat(idempotency.get()).isEqualTo("stable-request");

            String expectedStripeLocale = switch (locale) {
                case "nl" -> "nl";
                case "fr" -> "fr";
                case "en" -> "en";
                default -> localized ? "en" : "auto";
            };

            assertThat(requestBody.get()).contains(
                    "mode=payment",
                    "line_items[0][price]=" + (localized ? "price_localized_" + plan.name() + "_" + locale : "price_configured_week"),
                    "line_items[0][quantity]=1",
                    "integration_identifier=rijvia_paywall_v1_qnvcptaz",
                    "managed_payments[enabled]=false",
                    "customer_email=student@example.com",
                    "branding_settings[display_name]=Rijvia",
                    "branding_settings[background_color]=#FFFFFF",
                    "branding_settings[button_color]=#BC3D1A",
                    "branding_settings[border_style]=rounded",
                    "branding_settings[font_family]=default",
                    "custom_text[submit][message]=",
                    "locale=" + expectedStripeLocale,
                    "success_url=https://rijvia.example" + returnPath + "success?purchaseId=" + purchase.getId() + "&session_id={CHECKOUT_SESSION_ID}",
                    "cancel_url=https://rijvia.example" + returnPath + "cancel?purchaseId=" + purchase.getId(),
                    "metadata[purchase_id]=" + purchase.getId(), "metadata[user_id]=42", "metadata[plan]=" + plan.name())
                    .doesNotContain("payment_method_types", "mode=subscription", "price_data", "/en/checkout/");
        } finally { server.stop(0); }
    }
}
