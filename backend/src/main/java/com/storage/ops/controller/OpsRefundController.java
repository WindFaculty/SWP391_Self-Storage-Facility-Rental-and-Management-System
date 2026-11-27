package com.storage.ops.controller;

import com.storage.payment.dto.RefundDtos.CompleteRefundInput;
import com.storage.payment.dto.RefundDtos.CompleteSettlementRequest;
import com.storage.payment.dto.RefundDtos.OpsRefundList;
import com.storage.payment.dto.RefundDtos.RefundResponse;
import com.storage.payment.dto.RefundDtos.SettlementPreviewResponse;
import com.storage.payment.dto.RefundDtos.SettlementResponse;
import com.storage.payment.entity.RefundRequest;
import com.storage.payment.service.RefundService;
import com.storage.shared.response.ApiResponse;
import com.storage.shared.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

@RestController
@RequestMapping("/ops")
public class OpsRefundController {

    private final RefundService refundService;

    public OpsRefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @GetMapping("/rentals/{rentalId}/settlement-preview")
    @PreAuthorize("hasAnyRole('ADMIN','BUSINESS_MANAGER','FACILITY_MANAGER')")
    public ApiResponse<SettlementPreviewResponse> settlementPreview(
            @PathVariable Long rentalId,
            @RequestParam(required = false) LocalDate returnDate) {
        return ApiResponse.success(refundService.previewOpsSettlement(rentalId, returnDate));
    }

    @PostMapping("/rentals/{rentalId}/settlement")
    @PreAuthorize("hasAnyRole('ADMIN','BUSINESS_MANAGER','FACILITY_MANAGER')")
    public ApiResponse<SettlementResponse> completeSettlement(
            @PathVariable Long rentalId,
            @Valid @RequestBody CompleteSettlementRequest request) {
        return ApiResponse.success(refundService.completeReturnSettlement(
                rentalId, SecurityUtils.requireCurrentUserId(), request));
    }

    @GetMapping("/refunds")
    @PreAuthorize("hasAnyRole('ADMIN','BUSINESS_MANAGER','FACILITY_MANAGER')")
    public ApiResponse<OpsRefundList> listRefunds(
            @RequestParam Long facilityId,
            @RequestParam(required = false) RefundRequest.Status status,
            @RequestParam(required = false) RefundRequest.RefundType refundType) {
        return ApiResponse.success(refundService.listFacilityRefunds(facilityId, status, refundType));
    }

    @GetMapping("/refunds/{refundId}")
    @PreAuthorize("hasAnyRole('ADMIN','BUSINESS_MANAGER','FACILITY_MANAGER')")
    public ApiResponse<RefundResponse> refund(@PathVariable Long refundId) {
        return ApiResponse.success(refundService.getOpsRefund(refundId));
    }

    @PostMapping(value = "/refunds/{refundId}/complete", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','BUSINESS_MANAGER','FACILITY_MANAGER')")
    public ApiResponse<RefundResponse> completeRefund(
            @PathVariable Long refundId,
            @RequestPart(value = "data", required = false) CompleteRefundInput input,
            @RequestPart("proofImage") MultipartFile proofImage) {
        return ApiResponse.success(refundService.completeRefund(
                refundId, SecurityUtils.requireCurrentUserId(), input, proofImage));
    }
}
