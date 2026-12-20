package com.finflow.notification.notification.dto;

import java.util.List;

public record PreferencesResponse(Long customerUserId, List<PreferenceItem> preferences) {
}
