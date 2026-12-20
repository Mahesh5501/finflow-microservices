package com.finflow.notification.notification.application;

import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.exception.ApiException;
import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.RecipientContact;
import com.finflow.notification.notification.dto.PreferenceUpdate;
import com.finflow.notification.notification.dto.PreferencesResponse;
import com.finflow.notification.notification.persistence.NotificationPreferenceRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.finflow.notification.notification.domain.NotificationChannel.EMAIL;
import static com.finflow.notification.notification.domain.NotificationChannel.IN_APP;
import static com.finflow.notification.notification.domain.NotificationChannel.SMS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PreferenceServiceTest {

    private static final Set<NotificationChannel> ALL = EnumSet.of(EMAIL, SMS, IN_APP);
    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");

    private static RecipientContact fullContact() {
        RecipientContact contact = new RecipientContact(42L, NOW);
        contact.update("a@b.com", "+919876543210", "A B", NOW);
        return contact;
    }

    @Test
    void mandatoryCategoryIgnoresOptOuts() {
        Set<PreferenceService.OptOut> optOuts = Set.of(
                new PreferenceService.OptOut(EMAIL, NotificationCategory.TRANSACTION),
                new PreferenceService.OptOut(SMS, NotificationCategory.TRANSACTION));

        Set<NotificationChannel> channels = PreferenceService.planChannels(
                ALL, NotificationCategory.TRANSACTION, optOuts, fullContact(), true, true);

        assertThat(channels).containsExactlyInAnyOrder(EMAIL, SMS, IN_APP);
    }

    @Test
    void securityAlertsAreMandatoryToo() {
        Set<PreferenceService.OptOut> optOuts = Set.of(new PreferenceService.OptOut(SMS, NotificationCategory.SECURITY));

        Set<NotificationChannel> channels = PreferenceService.planChannels(
                ALL, NotificationCategory.SECURITY, optOuts, fullContact(), true, true);

        assertThat(channels).contains(SMS);
    }

    @Test
    void optionalCategoryRespectsOptOutWithoutFallback() {
        Set<PreferenceService.OptOut> optOuts = Set.of(new PreferenceService.OptOut(SMS, NotificationCategory.ORDER));

        Set<NotificationChannel> channels = PreferenceService.planChannels(
                ALL, NotificationCategory.ORDER, optOuts, fullContact(), true, true);

        assertThat(channels).containsExactlyInAnyOrder(EMAIL, IN_APP);
    }

    @Test
    void missingContactFallsBackToInAppOnly() {
        Set<NotificationChannel> channels = PreferenceService.planChannels(
                EnumSet.of(EMAIL, SMS), NotificationCategory.TRANSACTION, Set.of(), null, true, true);

        assertThat(channels).containsExactly(IN_APP);
    }

    @Test
    void disabledEmailChannelFallsBackToInApp() {
        Set<NotificationChannel> channels = PreferenceService.planChannels(
                EnumSet.of(EMAIL), NotificationCategory.ACCOUNT, Set.of(), fullContact(), false, true);

        assertThat(channels).containsExactly(IN_APP);
    }

    @Test
    void optionalCategoryFullyOptedOutProducesNothing() {
        Set<PreferenceService.OptOut> optOuts = Set.of(
                new PreferenceService.OptOut(EMAIL, NotificationCategory.ORDER),
                new PreferenceService.OptOut(IN_APP, NotificationCategory.ORDER));

        Set<NotificationChannel> channels = PreferenceService.planChannels(
                EnumSet.of(EMAIL, IN_APP), NotificationCategory.ORDER, optOuts, null, true, true);

        assertThat(channels).isEmpty();
    }

    @Test
    void updateRejectsDisablingMandatoryCategory() {
        NotificationPreferenceRepository repository = mock(NotificationPreferenceRepository.class);
        AuditService audit = mock(AuditService.class);
        PreferenceService service = new PreferenceService(
                repository, new NotificationProperties(), audit, Clock.fixed(NOW, ZoneOffset.UTC));

        assertThatThrownBy(() -> service.update(42L,
                List.of(new PreferenceUpdate(SMS, NotificationCategory.SECURITY, false))))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "MANDATORY_ALERT");
        verify(repository, never()).save(any());
    }

    @Test
    void getReportsMandatoryCategoriesAsEnabled() {
        NotificationPreferenceRepository repository = mock(NotificationPreferenceRepository.class);
        when(repository.findByCustomerUserId(42L)).thenReturn(List.of());
        PreferenceService service = new PreferenceService(
                repository, new NotificationProperties(), mock(AuditService.class), Clock.fixed(NOW, ZoneOffset.UTC));

        PreferencesResponse response = service.get(42L);

        assertThat(response.preferences())
                .hasSize(NotificationCategory.values().length * NotificationChannel.values().length)
                .filteredOn(p -> p.category() == NotificationCategory.SECURITY)
                .allSatisfy(p -> {
                    assertThat(p.enabled()).isTrue();
                    assertThat(p.mandatory()).isTrue();
                });
    }
}
