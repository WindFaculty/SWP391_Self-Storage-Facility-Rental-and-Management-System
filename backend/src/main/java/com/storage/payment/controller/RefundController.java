package com.storage.payment.controller;

import com.storage.payment.dto.RefundDtos.RefundResponse;
import com.storage.payment.dto.RefundDtos.ReturnPreviewResponse;
import com.storage.payment.dto.RefundDtos.UpdatePayoutAccountRequest;
import com.storage.payment.service.RefundService;
import com.storage.shared.response.ApiResponse;
import com.storage.shared.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
public class RefundController {

    private final RefundService refundService;

    public RefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @GetMapping("/rentals/{rentalId}/return-preview")
    public ApiResponse<ReturnPreviewResponse> previewReturn(
            @PathVariable Long rentalId,
            @RequestParam(required = false) LocalDate requestedDate) {
        return ApiResponse.success(refundService.previewCustomerReturn(
                SecurityUtils.requireCurrentUserId(), rentalId, requestedDate));
    }

    @GetMapping("/refunds/me")
    public ApiResponse<List<RefundResponse>> myRefunds() {
        return ApiResponse.success(refundService.listMyRefunds(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/refunds/{refundId}")
    public ApiResponse<RefundResponse> myRefund(@PathVariable Long refundId) {
        return ApiResponse.success(refundService.getMyRefund(SecurityUtils.requireCurrentUserId(), refundId));
    }

    @PatchMapping("/refunds/{refundId}/payout-account")
    public ApiResponse<RefundResponse> updatePayoutAccount(
            @PathVariable Long refundId,
            @Valid @RequestBody UpdatePayoutAccountRequest request) {
        return ApiResponse.success(refundService.updatePayoutAccount(
                SecurityUtils.requireCurrentUserId(), refundId, request));
    }

    @GetMapping("/refunds/{refundId}/proof-image")
    public ResponseEntity<FileSystemResource> proofImage(@PathVariable Long refundId) {
        var file = refundService.loadProofImage(refundId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(file.path()));
    }
}
