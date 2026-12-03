package com.readyroad.readyroadbackend.payment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.stripe.StripeClient;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConfirmedPaymentTest {
    final StripeClient client = mock(StripeClient.class, RETURNS_DEEP_STUBS);
    final Session session = mock(Session.class);
    final Purchase purchase = new Purchase();
    final StripeCheckoutGateway gateway = new StripeCheckoutGateway(client,
            new PaymentConfiguration.PaymentSettings("offline", "offline", Map.of(), "https://rijvia.example"));

    @BeforeEach void setup() throws Exception {
        purchase.setId(UUID.randomUUID());
        purchase.setUserId(42L);
        purchase.setPlan(PaymentPlan.RIJVIA_1_WEEK);
        purchase.setStatus(PurchaseStatus.PAID);
        purchase.setCheckoutSessionId("cs_offline");
        when(client.v1().checkout().sessions().retrieve(eq("cs_offline"), any(RequestOptions.class))).thenReturn(session);
        when(session.getId()).thenReturn("cs_offline");
        when(session.getPaymentStatus()).thenReturn("paid");
        when(session.getCurrency()).thenReturn("eur");
        when(session.getAmountTotal()).thenReturn(399L);
        when(session.getMetadata()).thenReturn(Map.of("purchase_id", purchase.getId().toString(), "user_id", "42", "plan", "RIJVIA_1_WEEK"));
    }

    @ParameterizedTest @ValueSource(longs = {699L, 399L})
    void returnsActualAmount(long amount) {
        when(session.getAmountTotal()).thenReturn(amount);
        var result = gateway.confirmedPayment(purchase);
        assertThat(result).isNotNull();
        assertThat(result.amountMinor()).isEqualTo(amount);
        assertThat(result.currency()).isEqualTo("EUR");
    }

    @Test void rejectsUnpaidSession() {
        when(session.getPaymentStatus()).thenReturn("unpaid");
        assertThat(gateway.confirmedPayment(purchase)).isNull();
    }

    @Test void rejectsWrongOwner() {
        when(session.getMetadata()).thenReturn(Map.of("purchase_id", purchase.getId().toString(), "user_id", "99", "plan", "RIJVIA_1_WEEK"));
        assertThat(gateway.confirmedPayment(purchase)).isNull();
    }

    @Test void ignoresPendingPurchase() {
        purchase.setStatus(PurchaseStatus.PENDING);
        assertThat(gateway.confirmedPayment(purchase)).isNull();
    }

    @Test void providerFailureDoesNotChangePaidStatus() throws Exception {
        when(client.v1().checkout().sessions().retrieve(eq("cs_offline"), any(RequestOptions.class))).thenThrow(new IllegalStateException("offline"));
        assertThat(gateway.confirmedPayment(purchase)).isNull();
        assertThat(purchase.getStatus()).isEqualTo(PurchaseStatus.PAID);
    }
}
