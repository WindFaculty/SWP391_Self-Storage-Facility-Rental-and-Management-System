package com.storage.rental.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.storage.rental.dto.RentalDtos.CancelRentalRequest;
import com.storage.rental.dto.RentalDtos.HoldRequest;
import com.storage.rental.dto.RentalDtos.HoldResponse;
import com.storage.rental.dto.RentalDtos.RenewalRequest;
import com.storage.rental.dto.RentalDtos.RenewalResponse;
import com.storage.rental.dto.RentalDtos.RentalResponse;
import com.storage.rental.dto.RentalDtos.ReturnRequest;
import com.storage.rental.dto.RentalDtos.ReturnResponse;
import com.storage.rental.dto.RentalDtos.UpdatePaymentOptionRequest;
import com.storage.rental.service.RentalService;
import com.storage.shared.response.ApiResponse;
import com.storage.shared.security.SecurityUtils;

import jakarta.validation.Valid;

/**
 * Customer-facing rental lifecycle. Paths match the FE1 adapters in
 * frontend/src/features/rental/api/rentalApi.ts.
 */
@RestController
@RequestMapping("/rentals")
public class RentalController {

    private final RentalService rentalService;

    public RentalController(RentalService rentalService) {
        this.rentalService = rentalService;
    }

    @PostMapping("/holds")
    public ApiResponse<HoldResponse> createHold(@Valid @RequestBody HoldRequest request) {
        return ApiResponse.success(rentalService.createHold(SecurityUtils.requireCurrentUserId(),
                request));
    }

    @PostMapping("/{rentalId}/payment-option")
    public ApiResponse<HoldResponse> updatePaymentOption(
            @PathVariable Long rentalId,
            @Valid @RequestBody UpdatePaymentOptionRequest request) {
        return ApiResponse.success(rentalService.updatePaymentOption(
                SecurityUtils.requireCurrentUserId(), rentalId, request.paymentOption()));
    }

    @GetMapping("/me")
    public ApiResponse<List<RentalResponse>> myRentals() {
        return ApiResponse.success(rentalService.listMine(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/{rentalId}")
    public ApiResponse<RentalResponse> myRental(@PathVariable Long rentalId) {
        return ApiResponse.success(rentalService.getMine(SecurityUtils.requireCurrentUserId(),
                rentalId));
    }

    @PostMapping("/{rentalId}/cancel")
    public ApiResponse<RentalResponse> cancel(@PathVariable Long rentalId,
                                              @RequestBody(required = false) CancelRentalRequest request) {
        rentalService.cancel(SecurityUtils.requireCurrentUserId(), rentalId, request);
        return ApiResponse.success(rentalService.getMine(SecurityUtils.requireCurrentUserId(),
                rentalId));
    }

    @PostMapping("/{rentalId}/renewals")
    public ApiResponse<RenewalResponse> renew(@PathVariable Long rentalId,
                                              @Valid @RequestBody RenewalRequest request) {
        return ApiResponse.success(rentalService.requestRenewal(SecurityUtils.requireCurrentUserId(),
                rentalId, request));
    }

    @PostMapping("/{rentalId}/return-requests")
    public ApiResponse<ReturnResponse> requestReturn(@PathVariable Long rentalId,
                                                     @RequestBody(required = false) ReturnRequest request) {
return ApiResponse.success(rentalService.requestReturn(
                SecurityUtils.requireCurrentUserId(), rentalId,
                request == null ? new ReturnRequest(null, null) : request));
    }
}
