package com.finflow.identity.customer.api;

import com.finflow.identity.common.pagination.CursorPage;
import com.finflow.identity.customer.application.CustomerService;
import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.customer.dto.ChangeCustomerStatusRequest;
import com.finflow.identity.customer.dto.CustomerProfileResponse;
import com.finflow.identity.customer.dto.UpdateCustomerProfileRequest;
import com.finflow.identity.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer profile + lifecycle.
 *
 * <pre>
 * customer: GET/PUT /customers/me            (profile:read / profile:write)
 * staff:    GET /customers, GET /customers/{userId}   (customers:read)
 *           PUT /customers/{userId}/status   (kyc:review or customers:manage; CLOSED needs customers:manage)
 * </pre>
 */
@Tag(name = "Customers")
@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @Operation(summary = "Own customer profile")
    @GetMapping("/me")
    @PreAuthorize("hasAuthority('profile:read')")
    public CustomerProfileResponse me(Authentication authentication) {
        return customerService.getMine(caller(authentication).userId());
    }

    @Operation(summary = "Update own customer profile (tax id stored as hash + last 4)")
    @PutMapping("/me")
    @PreAuthorize("hasAuthority('profile:write')")
    public CustomerProfileResponse updateMe(Authentication authentication, @Valid @RequestBody UpdateCustomerProfileRequest request) {
        return customerService.updateMine(caller(authentication).userId(), request);
    }

    @Operation(summary = "List customers (cursor pagination, optional status filter)")
    @GetMapping
    @PreAuthorize("hasAuthority('customers:read')")
    public CursorPage<CustomerProfileResponse> list(
            @RequestParam(required = false) CustomerStatus status,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor
    ) {
        return customerService.list(status, limit, cursor);
    }

    @Operation(summary = "Customer profile by user id (staff)")
    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('customers:read')")
    public CustomerProfileResponse get(@PathVariable Long userId) {
        return customerService.getForStaff(userId);
    }

    @Operation(summary = "Change customer status with a reason (staff)")
    @PutMapping("/{userId}/status")
    @PreAuthorize("hasAnyAuthority('kyc:review', 'customers:manage')")
    public CustomerProfileResponse changeStatus(Authentication authentication, @PathVariable Long userId,
                                                @Valid @RequestBody ChangeCustomerStatusRequest request) {
        return customerService.changeStatus(caller(authentication), userId, request.status(), request.reason().trim());
    }

    private static AuthenticatedUser caller(Authentication authentication) {
        return (AuthenticatedUser) authentication.getPrincipal();
    }
}
