package com.finflow.commerce.returns.application;

import com.finflow.commerce.audit.AuditService;
import com.finflow.commerce.security.CallerContext;
import com.finflow.commerce.order.application.PaymentSettlementService;
import com.finflow.commerce.returns.dto.ReturnRequestBody;
import com.finflow.commerce.returns.dto.ReturnResponse;
import com.finflow.commerce.order.domain.CommerceOrder;
import com.finflow.commerce.order.domain.OrderItem;
import com.finflow.commerce.order.domain.OrderStatus;
import com.finflow.commerce.catalogue.domain.Product;
import com.finflow.commerce.returns.domain.ReturnRequest;
import com.finflow.commerce.returns.domain.ReturnStatus;
import com.finflow.commerce.integration.event.CommerceEventPublisher;
import com.finflow.commerce.integration.event.CommerceEventType;
import com.finflow.commerce.order.application.CommerceEvents;
import com.finflow.commerce.exception.ApiException;
import com.finflow.commerce.order.persistence.CommerceOrderRepository;
import com.finflow.commerce.catalogue.persistence.ProductRepository;
import com.finflow.commerce.returns.persistence.ReturnRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Handles post-fulfilment product returns.
 *
 * The return workflow includes:
 * 1. Requesting a return.
 * 2. Approving or rejecting the request.
 * 3. Completing an approved return.
 *
 * Completion triggers a refund and restores product stock.
 *
 * Returns application layer called by CustomerReturnController and
 * MerchantReturnController. It loads return/order repositories, checks owner or seller membership, calls PaymentSettlementService for refunds, and restores Product stock.
 * Constructor injection makes all repositories, transaction coordination and event publication explicit; no wallet database or ledger is owned here.
 *
 * @Service enables discovery. @Transactional REQUIRED groups request/approve/reject state changes; readOnly keeps lazy reads within a unit of work. 
 * Without those boundaries multi-step persistence loses its shared transaction. 
 * complete deliberately uses TransactionTemplate after the external refund; an encompassing transaction would hold local resources across HTTP and still could not roll back wallet money.
 *
 * Flow: customer of FULFILLED order -> REQUESTED row -> seller approve/reject -> refund
 * -> local restock/COMPLETED -> event. The original order remains FULFILLED. Domain transition errors become RETURN_STATE conflicts. 
 * The merchant's token is forwarded for refund; the wallet's owner-only API may reject it. No service-to-service refund authority, return uniqueness/window or durable refund recovery is implemented.
 */
@Service
public class ReturnService {

    
    private final ReturnRequestRepository returnRequestRepository; // Stores and retrieves return requests.
    private final CommerceOrderRepository orderRepository; // Used to load the original order.
    private final ProductRepository productRepository; // Used to retrieve products and restore stock.
    private final PaymentSettlementService paymentSettlementService; // Reuses the existing payment refund workflow.
    private final TransactionTemplate transactionTemplate; // Allows the final database operation to be executed programmatically inside a transaction. This is useful here because the external refund is performed separately from the database finalisation.
    private final CommerceEventPublisher eventPublisher; // Publishes return.approved and order.refunded events.
    private final AuditService auditService; // Audits every return state change.

    // Constructor injection. Spring provides the required dependencies.
    public ReturnService(
            ReturnRequestRepository returnRequestRepository,
            CommerceOrderRepository orderRepository,
            ProductRepository productRepository,
            PaymentSettlementService paymentSettlementService,
            TransactionTemplate transactionTemplate,
            CommerceEventPublisher eventPublisher,
            AuditService auditService
    ) {
        this.auditService = auditService;
        this.returnRequestRepository = returnRequestRepository;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.paymentSettlementService = paymentSettlementService;
        this.transactionTemplate = transactionTemplate;
        this.eventPublisher = eventPublisher;
    }

    // STEP 1: CUSTOMER REQUESTS A RETURN A return can only be requested for an order that has been fulfilled.
    @Transactional
    public ReturnResponse requestReturn(Long orderId, Long callerUserId, List<Long> callerOrgIds, ReturnRequestBody body) {
        CommerceOrder order = requireOrder(orderId, callerUserId, callerOrgIds);
        // Only the customer who placed the order can request its return.
        if (!order.getCustomerUserId().equals(callerUserId)) {
            throw ApiException.forbidden("Only the customer can request a return");
        }
        if (order.getStatus() != OrderStatus.FULFILLED) {
            throw ApiException.conflict("RETURN_NOT_ALLOWED", "Only FULFILLED orders can be returned"); // The return process begins only after fulfilment.
        }

        ReturnRequest created = returnRequestRepository.save(new ReturnRequest(orderId, callerUserId, body.reason().trim())); // trim() removes unnecessary leading and trailing spaces.
        auditService.record("RETURN_REQUESTED", AuditService.RETURN, created.getReturnId(), "orderId=" + orderId);
        return ReturnResponse.from(created);
    }

    // STEP 2A: APPROVE RETURN The organisation approves a customer's return request.
    @Transactional
    public ReturnResponse approve(Long returnId, List<Long> callerOrgIds) {

        ReturnRequest request = requireReturn(returnId); // Load the return request.
        CommerceOrder order = requireOrder(request.getOrderId(), null, callerOrgIds); // Verify that the caller can access the organisation associated with the original order.
        try {
            request.approve(); // Delegate the state transition to the domain entity.
        } catch (IllegalStateException ex) {
            throw ApiException.conflict("RETURN_STATE", ex.getMessage()); // Convert an invalid domain transition into an API conflict.
        }
        ReturnRequest saved = returnRequestRepository.save(request);
        eventPublisher.publish(CommerceEvents.of(order, CommerceEventType.RETURN_APPROVED).withReturn(returnId));
        auditService.record("RETURN_APPROVED", AuditService.RETURN, returnId, "orderId=" + order.getOrderId());
        return ReturnResponse.from(saved); // Convert the saved entity to an API response.
    }

    // STEP 2B: REJECT RETURN The organisation rejects the return request.
    @Transactional
    public ReturnResponse reject(Long returnId, List<Long> callerOrgIds) {
        ReturnRequest request = requireReturn(returnId); // Load the return request.
        requireOrder(request.getOrderId(), null, callerOrgIds); // Verify organisation access using the original order.
        try {
            request.reject(); // Apply the domain-level rejection transition.
        } catch (IllegalStateException ex) {
            throw ApiException.conflict("RETURN_STATE", ex.getMessage()); // Convert an invalid domain transition into an API conflict.
        }
        auditService.record("RETURN_REJECTED", AuditService.RETURN, returnId, "orderId=" + request.getOrderId());
        return ReturnResponse.from(returnRequestRepository.save(request)); // Convert the saved entity to an API response.
    }

    // STEP 3: COMPLETE APPROVED RETURN This method has two distinct stages: 1. Perform the external refund. 2. Finalise the database changes in a transaction. External payment operations should not be assumed to participate in the local database transaction.
    public ReturnResponse complete(Long returnId, List<Long> callerOrgIds, String accessToken) {
        ReturnRequest request = requireReturn(returnId); // Load the return request.
        CommerceOrder order = requireOrder(request.getOrderId(), null, callerOrgIds); // Verify organisation access using the original order.
        if (request.getStatus() != ReturnStatus.APPROVED) {
            throw ApiException.conflict("RETURN_STATE", "Only APPROVED returns can be completed"); // Only APPROVED returns can be completed.
        }
        paymentSettlementService.settleRefund(order, accessToken); // Attempt the refund through the existing payment service.
        // Stock restoration, COMPLETED status, the commerce.order.refunded outbox row and the audit entry commit together.
        return transactionTemplate.execute(status -> finalizeComplete(returnId));
    }

    // INTERNAL FINALISATION This method is called from the TransactionTemplate callback. It restores the stock for each item in the original order and changes the return request to COMPLETED.
    private ReturnResponse finalizeComplete(Long returnId) {
        ReturnRequest request = requireReturn(returnId);
        CommerceOrder order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> ApiException.notFound(
                        "ORDER_NOT_FOUND",
                        "Order not found"
                ));

        // Iterate over every item in the original order.
        for (OrderItem item : order.getItems()) {
            Product product = productRepository.findById(item.getProductId())
                    .orElseThrow(() -> ApiException.notFound(
                            "PRODUCT_NOT_FOUND",
                            "Product missing"
                    ));
            product.releaseStock(item.getQuantity()); // Restore the quantity that was returned.
        }

        try {
            request.complete(); // Move the return request to COMPLETED.
        } catch (IllegalStateException ex) {
            throw ApiException.conflict("RETURN_STATE", ex.getMessage()); // Convert an invalid domain transition into an API conflict.
        }
        ReturnRequest saved = returnRequestRepository.save(request);
        eventPublisher.publish(CommerceEvents.of(order, CommerceEventType.RETURN_COMPLETED).withReturn(returnId));
        auditService.record("RETURN_COMPLETED", AuditService.RETURN, returnId,
                "orderId=" + order.getOrderId() + " refunded=" + order.getTotalAmount());
        return ReturnResponse.from(saved); // Convert the saved entity to an API response.
    }

    // LIST RETURNS FOR AN ORDER Returns are sorted by creation time, newest first.
    @Transactional(readOnly = true)
    public List<ReturnResponse> listForOrder(Long orderId, Long callerUserId, List<Long> callerOrgIds) {

        requireOrder(orderId, callerUserId, callerOrgIds);

        // Retrieve the return requests and map them to response DTOs.
        return returnRequestRepository
                .findByOrderIdOrderByCreatedAtDesc(orderId)
                .stream()
                .map(ReturnResponse::from)
                .toList();
    }

    // COMMON ORDER LOOKUP AND ORGANISATION AUTHORISATION
    private CommerceOrder requireOrder(Long orderId, Long callerUserId, List<Long> callerOrgIds) {

        CommerceOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> ApiException.notFound(
                        "ORDER_NOT_FOUND",
                        "Order not found: " + orderId
                ));

        requireOrderVisible(order, callerUserId, callerOrgIds);
        return order;
    }

    private static void requireOrderVisible(CommerceOrder order, Long callerUserId, List<Long> callerOrgIds) {
        if (callerUserId != null && callerUserId.equals(order.getCustomerUserId())) {
            return;
        }
        if (callerOrgIds != null && callerOrgIds.contains(order.getOrganisationId())) {
            return;
        }
        if (CallerContext.isAdmin()) {
            return;
        }
        throw ApiException.forbidden("No access to order " + order.getOrderId());
    }

    // COMMON RETURN REQUEST LOOKUP
    private ReturnRequest requireReturn(Long returnId) {
        return returnRequestRepository.findById(returnId)
                .orElseThrow(() -> ApiException.notFound(
                        "RETURN_NOT_FOUND",
                        "Return not found: " + returnId
                ));
    }
}
