package com.atharva.erp_telecom.salesorder.api;

import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.salesorder.dto.SubscriptionResponse;
import com.atharva.erp_telecom.salesorder.dto.TerminationRequest;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@PreAuthorize("hasAnyRole('ADMIN','AGENT')")
@RestController
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionService service;

    public record SubscriptionPage(List<SubscriptionResponse> subscriptions, int page, int size, long total) {
    }

    /** 200 and not 201, because sending it again returns the subscriptions that exist already. */
    @PostMapping("/orders/{orderId}/activate")
    public List<SubscriptionResponse> activate(@PathVariable Long orderId, @Valid @RequestBody ActivationRequest request,
                                               Authentication user) {
        return service.activate(orderId, request, user.getName()).stream().map(SubscriptionResponse::of).toList();
    }

    @GetMapping("/subscriptions")
    public SubscriptionPage list(@RequestParam(required = false) Long customerId,
                                 @RequestParam(required = false) Long billingAccountId,
                                 @RequestParam(required = false) String subscriberId,
                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Page<Contract> found = service.search(customerId, billingAccountId, subscriberId, page, size);
        return new SubscriptionPage(found.map(SubscriptionResponse::of).getContent(), page, size, found.getTotalElements());
    }

    @GetMapping("/subscriptions/{id}")
    public SubscriptionResponse get(@PathVariable Long id) {
        return SubscriptionResponse.of(service.get(id));
    }

    @PostMapping("/subscriptions/{id}/terminate")
    public SubscriptionResponse terminate(@PathVariable Long id, @Valid @RequestBody TerminationRequest request,
                                          Authentication user) {
        return SubscriptionResponse.of(service.terminate(id, request, user.getName()));
    }
}
