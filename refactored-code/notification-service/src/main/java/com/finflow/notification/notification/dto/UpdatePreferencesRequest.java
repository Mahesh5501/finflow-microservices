package com.finflow.notification.notification.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdatePreferencesRequest(
        @NotEmpty @Size(max = 50) List<@Valid PreferenceUpdate> preferences
) {
}
