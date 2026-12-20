package com.finflow.identity.customer.dto;

import com.finflow.identity.customer.domain.CustomerStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Employee/admin status transition; a reason is mandatory for the audit trail. */
public record ChangeCustomerStatusRequest(
        @NotNull CustomerStatus status,
        @NotBlank @Size(max = 255) String reason
) {
}
