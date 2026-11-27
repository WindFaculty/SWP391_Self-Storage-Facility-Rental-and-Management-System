package com.storage.payment.service;

import com.storage.account.entity.User;
import com.storage.account.entity.UserRole;
import com.storage.account.repository.UserRepository;
import com.storage.account.service.ActivityLogService;
import com.storage.facility.entity.Facility;
import com.storage.facility.entity.StorageUnit;
import com.storage.facility.entity.StorageUnitStatus;
import com.storage.facility.repository.FacilityRepository;
import com.storage.facility.repository.StorageUnitRepository;
import com.storage.facility.service.FacilityAccessService;
import com.storage.media.LocalImageStorage;
import com.storage.payment.dto.RefundDtos.*;
import com.storage.payment.entity.BusinessPolicy;
import com.storage.payment.entity.FeeType;
import com.storage.payment.entity.Invoice;
import com.storage.payment.entity.PaymentAttempt;
import com.storage.payment.entity.RefundDeduction;
import com.storage.payment.entity.RefundRequest;
import com.storage.payment.repository.BusinessPolicyRepository;
import com.storage.payment.repository.FeeTypeRepository;
import com.storage.payment.repository.InvoiceRepository;
import com.storage.payment.repository.PaymentAttemptRepository;
import com.storage.payment.repository.RefundDeductionRepository;
import com.storage.payment.repository.RefundRequestRepository;
import com.storage.rental.entity.Rental;
import com.storage.rental.entity.RentalStatus;
import com.storage.rental.entity.StaffTask;
import com.storage.rental.entity.TaskStatus;
import com.storage.rental.entity.TaskType;
import com.storage.rental.repository.RentalRepository;
import com.storage.rental.repository.StaffTaskRepository;
import com.storage.shared.exception.BusinessException;
import com.storage.shared.exception.ErrorCode;
import com.storage.shared.exception.ForbiddenException;
import com.storage.shared.exception.NotFoundException;
import com.storage.shared.security.SecurityUtils;
import com.storage.shared.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Coordinates return settlements, damage-fee deductions, early-return /
 * notice-window / end-of-term refund calculations, late-payment refunds, and
 * facility-manager bank-transfer proof uploads.
 */
@Service
public class RefundService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String DAMAGE_FALLBACK_CODE = "DAMAGE_REPAIR";
    private static final Set<RefundRequest.RefundType> RETURN_REFUND_TYPES = EnumSet.of(
            RefundRequest.RefundType.EARLY_RETURN,
            RefundRequest.RefundType.NOTICE_WINDOW_RETURN,
            RefundRequest.RefundType.END_OF_TERM_RETURN
    );

    private final RentalRepository rentals;
    private final StorageUnitRepository units;
    private final FacilityRepository facilities;
    private final InvoiceRepository invoices;
    private final PaymentAttemptRepository paymentAttempts;
    private final BusinessPolicyRepository policies;
    private final FeeTypeRepository feeTypes;
    private final StaffTaskRepository staffTasks;
    private final RefundRequestRepository refundRequests;
    private final RefundDeductionRepository refundDeductions;
    private final UserRepository users;
    private final FacilityAccessService facilityAccess;
    private final ActivityLogService activityLog;
    private final RefundProofStorage proofStorage;

    public RefundService(
            RentalRepository rentals,
            StorageUnitRepository units,
            FacilityRepository facilities,
            InvoiceRepository invoices,
            PaymentAttemptRepository paymentAttempts,
            BusinessPolicyRepository policies,
            FeeTypeRepository feeTypes,
            StaffTaskRepository staffTasks,
            RefundRequestRepository refundRequests,
            RefundDeductionRepository refundDeductions,
            UserRepository users,
            FacilityAccessService facilityAccess,
            ActivityLogService activityLog,
            RefundProofStorage proofStorage
    ) {
        this.rentals = rentals;
        this.units = units;
        this.facilities = facilities;
        this.invoices = invoices;
        this.paymentAttempts = paymentAttempts;
        this.policies = policies;
        this.feeTypes = feeTypes;
        this.staffTasks = staffTasks;
        this.refundRequests = refundRequests;
        this.refundDeductions = refundDeductions;
        this.users = users;
        this.facilityAccess = facilityAccess;
        this.activityLog = activityLog;
        this.proofStorage = proofStorage;
    }

    public record StoredProof(Path path, String contentType) {
    }

    @Transactional(readOnly = true)
    public ReturnPreviewResponse previewCustomerReturn(Long customerId, Long rentalId, LocalDate requestedDate) {
        Rental rental = rentals.findByIdAndCustomerId(rentalId, customerId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.RENTAL_NOT_FOUND));
        if (rental.getStatus() != RentalStatus.ACTIVE
                && rental.getStatus() != RentalStatus.OVERDUE
                && rental.getStatus() != RentalStatus.RETURN_REQUESTED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ xem dự tính hoàn tiền cho hợp đồng đang thuê, quá hạn hoặc đã yêu cầu trả kho");
        }
        LocalDate effectiveDate = requestedDate == null ? LocalDate.now(BIZ_ZONE) : requestedDate;
        if (effectiveDate.isBefore(rental.getStartDate())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Ngày yêu cầu trả kho không được trước ngày bắt đầu hợp đồng");
        }
        return calculateBreakdown(rental, effectiveDate).response();
    }

    @Transactional(readOnly = true)
    public SettlementPreviewResponse previewOpsSettlement(Long rentalId, LocalDate returnDate) {
        Rental rental = rentals.findById(rentalId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.RENTAL_NOT_FOUND));
        StorageUnit unit = units.findById(rental.getUnitId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        facilityAccess.requireFacilityAccess(unit.getFacility().getId());

        LocalDate effectiveDate = resolveSettlementDate(rental, returnDate);
        ReturnPreviewResponse calculation = calculateBreakdown(rental, effectiveDate).response();
        User customer = users.findById(rental.getCustomerId()).orElse(null);
        List<FeeTypeOption> activeFeeTypes = feeTypes.findByActiveTrueOrderByIdAsc().stream()
                .map(ft -> new FeeTypeOption(ft.getId(), ft.getCode(), ft.getName(), ft.getDefaultAmount()))
                .toList();

        return new SettlementPreviewResponse(
                calculation,
                rental.getStatus().name(),
                unit.getUnitCode(),
                unit.getStatus().name(),
                customer == null ? null : customer.getFullName(),
                customer == null ? null : customer.getPhone(),
                rental.getPayoutBankName(),
                rental.getPayoutBankAccountNo(),
                rental.getPayoutBankAccountHolder(),
                rental.getSettledAt() != null,
                activeFeeTypes
        );
    }

    @Transactional
    public SettlementResponse completeReturnSettlement(Long rentalId, Long actorUserId,
                                                     CompleteSettlementRequest request) {
        Rental rental = rentals.findWithLockById(rentalId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.RENTAL_NOT_FOUND));
        StorageUnit unit = units.findWithLockById(rental.getUnitId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        Long facilityId = unit.getFacility().getId();
        facilityAccess.requireFacilityAccess(facilityId);

        if (rental.getSettledAt() != null
                || refundRequests.existsByRentalIdAndRefundTypeInAndStatusNot(
                rental.getId(), RETURN_REFUND_TYPES, RefundRequest.Status.CANCELLED)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Hợp đồng này đã được quyết toán trả kho trước đó");
        }
        if (rental.getStatus() != RentalStatus.ACTIVE
                && rental.getStatus() != RentalStatus.OVERDUE
                && rental.getStatus() != RentalStatus.RETURN_REQUESTED
                && rental.getStatus() != RentalStatus.RETURNED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ quyết toán trả kho cho hợp đồng đang thuê, quá hạn, đã yêu cầu trả hoặc vừa trả kho");
        }

        Instant now = Instant.now();
        String condition = request == null ? null : trimToNull(request.returnCondition());
        if (rental.getStatus() != RentalStatus.RETURNED) {
            if (condition == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "Vui lòng ghi nhận tình trạng kho khi nhận trả");
            }
            rental.checkOut(now, condition);
            completeOpenTasks(rental.getId(), TaskType.RETURN_INSPECTION, condition, now);
            if (unit.getStatus().canTransitionTo(StorageUnitStatus.INSPECTION)) {
                unit.setStatus(StorageUnitStatus.INSPECTION);
            }
        } else if (condition != null) {
            rental.updateReturnCondition(condition);
        }

        String inspectionResult = request == null ? null : trimToNull(request.unitInspectionResult());
        if (inspectionResult != null && unit.getStatus() == StorageUnitStatus.INSPECTION) {
            boolean passed = "PASS".equalsIgnoreCase(inspectionResult)
                    || "AVAILABLE".equalsIgnoreCase(inspectionResult);
            unit.setStatus(passed ? StorageUnitStatus.AVAILABLE : StorageUnitStatus.MAINTENANCE);
            completeOpenTasks(rental.getId(), TaskType.UNIT_INSPECTION, condition, now);
        }

        LocalDate effectiveReturnDate = resolveSettlementDate(rental, request == null ? null : request.returnDate());
        Breakdown breakdown = calculateBreakdown(rental, effectiveReturnDate);
        List<FeeCharge> charges = prepareCharges(breakdown.unpaidInvoices(),
                request == null ? null : request.feeItems());

        BigDecimal totalDeductions = charges.stream()
                .map(FeeCharge::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal grossRefund = breakdown.response().estimatedGrossRefund();
        BigDecimal netRefund = grossRefund.subtract(totalDeductions).max(BigDecimal.ZERO);
        BigDecimal remainingOwed = totalDeductions.subtract(grossRefund).max(BigDecimal.ZERO);

        List<DeductionLink> deductedLinks = applyDeductionsAndInvoices(
                rental.getId(), charges, grossRefund, now);

        RefundRequest savedRefund = null;
        if (netRefund.signum() > 0) {
            RefundRequest created = RefundRequest.create(
                    facilityId,
                    rental.getId(),
                    null,
                    breakdown.response().refundType(),
                    breakdown.response().totalRentAmount(),
                    breakdown.response().depositPaidAmount(),
                    (int) breakdown.response().totalDays(),
                    (int) breakdown.response().usedDays(),
                    breakdown.response().usedRentAmount(),
                    breakdown.response().forfeitedDepositAmount(),
                    grossRefund,
                    totalDeductions,
                    netRefund,
                    rental.getPayoutBankName(),
                    rental.getPayoutBankAccountNo(),
                    rental.getPayoutBankAccountHolder(),
                    condition,
                    actorUserId
            );
            savedRefund = refundRequests.save(created);
            for (DeductionLink link : deductedLinks) {
                if (link.deductedAmount().signum() > 0) {
                    refundDeductions.save(RefundDeduction.create(
                            savedRefund.getId(),
                            link.invoiceId(),
                            link.feeTypeId(),
                            link.description(),
                            link.deductedAmount()
                    ));
                }
            }
        }

        rental.markSettled(now);

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("rentalId", rental.getId());
        auditMeta.put("refundType", breakdown.response().refundType().name());
        auditMeta.put("grossRefund", grossRefund);
        auditMeta.put("totalDeductions", totalDeductions);
        auditMeta.put("netRefund", netRefund);
        auditMeta.put("remainingOwed", remainingOwed);
        if (savedRefund != null) {
            auditMeta.put("refundId", savedRefund.getId());
        }
        activityLog.record(actorUserId, "RETURN_SETTLEMENT_COMPLETED", "RENTAL", rental.getId(), auditMeta);

        RefundResponse refundDto = savedRefund == null ? null : toResponse(savedRefund);
        return new SettlementResponse(
                rental.getId(),
                rental.getStatus().name(),
                unit.getStatus().name(),
                grossRefund,
                totalDeductions,
                netRefund,
                remainingOwed,
                refundDto
        );
    }

    @Transactional
    public void createLatePaymentRefundIfNeeded(PaymentAttempt attempt, Invoice invoice) {
        if (attempt == null || invoice == null) {
            return;
        }
        if (refundRequests.existsByPaymentAttemptIdAndStatusNot(
                attempt.getId(), RefundRequest.Status.CANCELLED)) {
            return;
        }
        Rental rental = rentals.findById(invoice.getRentalId()).orElse(null);
        if (rental == null) {
            return;
        }
        StorageUnit unit = units.findById(rental.getUnitId()).orElse(null);
        if (unit == null) {
            return;
        }
        BigDecimal paid = attempt.getAmount();
        if (paid == null || paid.signum() <= 0) {
            return;
        }
        RefundRequest refund = refundRequests.save(RefundRequest.create(
                unit.getFacility().getId(),
                rental.getId(),
                attempt.getId(),
                RefundRequest.RefundType.LATE_PAYMENT,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null,
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                paid,
                BigDecimal.ZERO,
                paid,
                rental.getPayoutBankName(),
                rental.getPayoutBankAccountNo(),
                rental.getPayoutBankAccountHolder(),
                "Thanh toán thành công sau khi hóa đơn #" + invoice.getId() + " đã hết hạn hoặc bị hủy",
                null
        ));
        activityLog.record(rental.getCustomerId(), "REFUND_REQUESTED", "REFUND_REQUEST", refund.getId(),
                Map.of("rentalId", rental.getId(), "refundType", "LATE_PAYMENT", "amount", paid));
    }

    @Transactional
    public void createCancellationRefundIfPaid(Rental rental, Long customerId,
                                               String bankName, String bankAccountNo,
                                               String bankAccountHolder, String reason) {
        if (rental == null) {
            return;
        }
        if (refundRequests.existsByRentalIdAndRefundTypeInAndStatusNot(
                rental.getId(),
                List.of(RefundRequest.RefundType.RESERVED_CANCELLATION),
                RefundRequest.Status.CANCELLED)) {
            return;
        }
        List<Invoice> rentalInvoices = invoices.findByRentalIdOrderByCreatedAtDesc(rental.getId());
        BigDecimal totalPaid = rentalInvoices.stream()
                .filter(inv -> inv.getStatus() == Invoice.Status.PAID)
                .map(Invoice::totalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalPaid.signum() <= 0) {
            return;
        }
        BusinessPolicy policy = policies.findById(BusinessPolicy.ID).orElse(null);
        BigDecimal cancellationFee = policy == null || policy.getCancellationFee() == null
                ? BigDecimal.ZERO
                : policy.getCancellationFee().min(totalPaid);
        BigDecimal netRefund = totalPaid.subtract(cancellationFee).max(BigDecimal.ZERO);
        if (netRefund.signum() <= 0) {
            return;
        }
        StorageUnit unit = units.findById(rental.getUnitId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        if (hasText(bankName) && hasText(bankAccountNo) && hasText(bankAccountHolder)) {
            rental.setPayoutBankInfo(bankName.trim(), bankAccountNo.trim(), bankAccountHolder.trim());
        }
        RefundRequest refund = refundRequests.save(RefundRequest.create(
                unit.getFacility().getId(),
                rental.getId(),
                null,
                RefundRequest.RefundType.RESERVED_CANCELLATION,
                BigDecimal.ZERO,
                rental.getDepositAmount(),
                null,
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                totalPaid,
                cancellationFee,
                netRefund,
                rental.getPayoutBankName(),
                rental.getPayoutBankAccountNo(),
                rental.getPayoutBankAccountHolder(),
                hasText(reason) ? reason.trim() : "Khách hàng hủy giữ chỗ đã thanh toán",
                customerId
        ));
        if (cancellationFee.signum() > 0) {
            refundDeductions.save(RefundDeduction.create(
                    refund.getId(), null, null, "Phí hủy hợp đồng theo chính sách", cancellationFee));
        }
        activityLog.record(customerId, "REFUND_REQUESTED", "REFUND_REQUEST", refund.getId(),
                Map.of("rentalId", rental.getId(), "refundType", "RESERVED_CANCELLATION", "amount", netRefund));
    }

    @Transactional(readOnly = true)
    public List<RefundResponse> listMyRefunds(Long customerId) {
        List<Rental> mine = rentals.findByCustomerIdOrderByCreatedAtDesc(customerId);
        if (mine.isEmpty()) {
            return List.of();
        }
        List<Long> rentalIds = mine.stream().map(Rental::getId).toList();
        return toResponses(refundRequests.findByRentalIdInOrderByCreatedAtDesc(rentalIds));
    }

    @Transactional(readOnly = true)
    public RefundResponse getMyRefund(Long customerId, Long refundId) {
        RefundRequest refund = refundRequests.findById(refundId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        Rental rental = rentals.findByIdAndCustomerId(refund.getRentalId(), customerId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        return toResponses(List.of(refund), Map.of(rental.getId(), rental)).getFirst();
    }

    @Transactional
    public RefundResponse updatePayoutAccount(Long customerId, Long refundId, UpdatePayoutAccountRequest request) {
        RefundRequest refund = refundRequests.findWithLockById(refundId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        Rental rental = rentals.findByIdAndCustomerId(refund.getRentalId(), customerId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        if (refund.getStatus() == RefundRequest.Status.COMPLETED
                || refund.getStatus() == RefundRequest.Status.CANCELLED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Phiếu hoàn tiền đã xử lý xong hoặc đã hủy, không thể sửa tài khoản nhận");
        }
        refund.updatePayoutAccount(request.bankName(), request.bankAccountNo(), request.bankAccountHolder());
        rental.setPayoutBankInfo(request.bankName().trim(), request.bankAccountNo().trim(),
                request.bankAccountHolder().trim());
        activityLog.record(customerId, "REFUND_BANK_ACCOUNT_UPDATED", "REFUND_REQUEST", refund.getId(),
                Map.of("rentalId", rental.getId()));
        return toResponse(refund);
    }

    @Transactional(readOnly = true)
    public OpsRefundList listFacilityRefunds(Long facilityId, RefundRequest.Status status,
                                             RefundRequest.RefundType type) {
        facilityAccess.requireFacilityAccess(facilityId);
        List<RefundRequest> all = refundRequests.findByFacilityIdOrderByCreatedAtDesc(facilityId);
        long awaiting = all.stream().filter(r -> r.getStatus() == RefundRequest.Status.AWAITING_BANK_INFO).count();
        long pending = all.stream().filter(r -> r.getStatus() == RefundRequest.Status.PENDING_TRANSFER).count();
        long completed = all.stream().filter(r -> r.getStatus() == RefundRequest.Status.COMPLETED).count();
        List<RefundRequest> filtered = all.stream()
                .filter(r -> status == null || r.getStatus() == status)
                .filter(r -> type == null || r.getRefundType() == type)
                .toList();
        return new OpsRefundList(toResponses(filtered), awaiting, pending, completed);
    }

    @Transactional(readOnly = true)
    public RefundResponse getOpsRefund(Long refundId) {
        RefundRequest refund = refundRequests.findById(refundId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        facilityAccess.requireFacilityAccess(refund.getFacilityId());
        return toResponse(refund);
    }

    @Transactional
    public RefundResponse completeRefund(Long refundId, Long managerUserId,
                                         CompleteRefundInput input, MultipartFile proofImage) {
        if (proofImage == null || proofImage.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Quản lý kho bắt buộc phải tải lên ảnh hóa đơn chuyển tiền");
        }
        LocalImageStorage.Validated validated = proofStorage.validate(proofImage);

        RefundRequest refund = refundRequests.findWithLockById(refundId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        facilityAccess.requireFacilityAccess(refund.getFacilityId());

        if (refund.getStatus() == RefundRequest.Status.AWAITING_BANK_INFO) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Khách hàng chưa cung cấp thông tin tài khoản ngân hàng nhận hoàn tiền");
        }
        if (refund.getStatus() != RefundRequest.Status.PENDING_TRANSFER) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Phiếu hoàn tiền không ở trạng thái chờ chuyển khoản");
        }

        String proofKey = proofStorage.write(validated);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        proofStorage.delete(proofKey);
                    }
                }
            });
        }

        String transferRef = input == null ? null : input.transferReference();
        String note = input == null ? null : input.note();
        refund.complete(managerUserId, proofKey, validated.contentType(), transferRef, note);

        if (refund.getPaymentAttemptId() != null) {
            paymentAttempts.findById(refund.getPaymentAttemptId()).ifPresent(attempt -> {
                BigDecimal completedSum = refundRequests.sumCompletedByAttemptId(attempt.getId());
                if (completedSum.compareTo(attempt.getAmount()) >= 0) {
                    attempt.refund(Instant.now(), managerUserId,
                            hasText(note) ? note.trim() : "Hoàn tiền qua phiếu #" + refund.getId());
                }
            });
        }

        activityLog.record(managerUserId, "REFUND_COMPLETED", "REFUND_REQUEST", refund.getId(),
                Map.of("rentalId", refund.getRentalId(),
                        "netRefundAmount", refund.getNetRefundAmount(),
                        "transferReference", transferRef == null ? "" : transferRef));

        return toResponse(refund);
    }

    @Transactional(readOnly = true)
    public StoredProof loadProofImage(Long refundId) {
        UserPrincipal principal = SecurityUtils.getCurrentUserPrincipal()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        RefundRequest refund = refundRequests.findById(refundId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        if (principal.getRole() == UserRole.CUSTOMER) {
            Rental rental = rentals.findById(refund.getRentalId())
                    .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
            if (!rental.getCustomerId().equals(principal.getId())) {
                throw new ForbiddenException("Bạn không có quyền xem chứng từ hoàn tiền này");
            }
        } else {
            facilityAccess.requireFacilityAccess(refund.getFacilityId());
        }
        if (refund.getProofImageKey() == null || refund.getProofImageKey().isBlank()) {
            throw new NotFoundException(ErrorCode.NOT_FOUND);
        }
        Path path = proofStorage.path(refund.getProofImageKey());
        if (!Files.isRegularFile(path)) {
            throw new NotFoundException(ErrorCode.NOT_FOUND);
        }
        String contentType = refund.getProofContentType() == null ? "image/png" : refund.getProofContentType();
        return new StoredProof(path, contentType);
    }

    // ---------- internal calculation & deduction helpers ----------

    private record Breakdown(ReturnPreviewResponse response, List<Invoice> unpaidInvoices) {
    }

    private record FeeCharge(Invoice existingInvoice, Long feeTypeId, String description, BigDecimal amount) {
    }

    private record DeductionLink(Long invoiceId, Long feeTypeId, String description, BigDecimal deductedAmount) {
    }

    private Breakdown calculateBreakdown(Rental rental, LocalDate effectiveReturnDate) {
        BusinessPolicy policy = policies.findById(BusinessPolicy.ID)
                .orElseThrow(() -> new BusinessException(ErrorCode.BAD_REQUEST,
                        "Chưa thiết lập chính sách kinh doanh"));

        List<Invoice> rentalInvoices = invoices.findByRentalIdOrderByCreatedAtDesc(rental.getId());
        BigDecimal paidDepositInvoices = sumPaidInvoices(rentalInvoices, Invoice.Type.DEPOSIT);
        BigDecimal paidRentalInvoices = sumPaidInvoices(rentalInvoices, Invoice.Type.RENTAL);
        BigDecimal paidRenewalInvoices = sumPaidInvoices(rentalInvoices, Invoice.Type.RENEWAL);

        BigDecimal depositPaid;
        BigDecimal rentPaid;
        if (paidDepositInvoices.signum() > 0) {
            depositPaid = paidDepositInvoices;
            rentPaid = paidRentalInvoices.add(paidRenewalInvoices);
        } else if (paidRentalInvoices.signum() > 0) {
            if (rental.getDepositAmount().signum() > 0) {
                depositPaid = rental.getDepositAmount().min(paidRentalInvoices);
            } else {
                int months = rentalMonthsOf(rental.getStartDate(), rental.getEndDate());
                BigDecimal approxBaseRent = rental.getPricePerMonth().multiply(BigDecimal.valueOf(months));
                depositPaid = paidRentalInvoices.subtract(approxBaseRent).max(BigDecimal.ZERO);
            }
            rentPaid = paidRentalInvoices.subtract(depositPaid).max(BigDecimal.ZERO).add(paidRenewalInvoices);
        } else {
            depositPaid = rental.getDepositAmount();
            rentPaid = BigDecimal.ZERO;
        }

        BigDecimal totalRentAmount = rentPaid.signum() > 0
                ? rentPaid
                : rental.getPricePerMonth().multiply(BigDecimal.valueOf(
                        rentalMonthsOf(rental.getStartDate(), rental.getEndDate())));

        long totalDays = Math.max(1L, ChronoUnit.DAYS.between(rental.getStartDate(), rental.getEndDate()));
        LocalDate clampedReturn = effectiveReturnDate.isBefore(rental.getStartDate())
                ? rental.getStartDate()
                : effectiveReturnDate;
        long daysRemaining = ChronoUnit.DAYS.between(clampedReturn, rental.getEndDate());
        int noticeDays = policy.getReturnNoticeDays();

        RefundRequest.RefundType refundType;
        long usedDays;
        BigDecimal usedRentAmount;
        BigDecimal forfeitedDepositAmount;
        BigDecimal grossRefundAmount;

        if (daysRemaining > noticeDays) {
            refundType = RefundRequest.RefundType.EARLY_RETURN;
            usedDays = Math.min(totalDays, Math.max(1L, ChronoUnit.DAYS.between(rental.getStartDate(), clampedReturn)));
            usedRentAmount = totalRentAmount.multiply(BigDecimal.valueOf(usedDays))
                    .divide(BigDecimal.valueOf(totalDays), 2, RoundingMode.HALF_UP);
            forfeitedDepositAmount = depositPaid;
            grossRefundAmount = rentPaid.subtract(usedRentAmount).max(BigDecimal.ZERO);
        } else if (daysRemaining > 0) {
            refundType = RefundRequest.RefundType.NOTICE_WINDOW_RETURN;
            usedDays = Math.min(totalDays, Math.max(1L, ChronoUnit.DAYS.between(rental.getStartDate(), clampedReturn)));
            usedRentAmount = rentPaid;
            forfeitedDepositAmount = BigDecimal.ZERO;
            grossRefundAmount = depositPaid;
        } else {
            refundType = RefundRequest.RefundType.END_OF_TERM_RETURN;
            usedDays = totalDays;
            usedRentAmount = rentPaid;
            forfeitedDepositAmount = BigDecimal.ZERO;
            grossRefundAmount = depositPaid;
        }

        List<Invoice> unpaidInvoices = rentalInvoices.stream()
                .filter(inv -> inv.getStatus() == Invoice.Status.PENDING)
                .filter(inv -> inv.getType() == Invoice.Type.OVERDUE || inv.getType() == Invoice.Type.EXTRA)
                .toList();
        BigDecimal unpaidFeesAmount = unpaidInvoices.stream()
                .map(Invoice::totalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal estimatedNetRefund = grossRefundAmount.subtract(unpaidFeesAmount).max(BigDecimal.ZERO);

        List<UnpaidInvoiceSummary> unpaidDtos = unpaidInvoices.stream()
                .map(inv -> new UnpaidInvoiceSummary(inv.getId(), inv.getType().name(),
                        inv.getDescription(), inv.totalAmount()))
                .toList();

        ReturnPreviewResponse preview = new ReturnPreviewResponse(
                rental.getId(),
                refundType,
                noticeDays,
                daysRemaining,
                rental.getStartDate(),
                rental.getEndDate(),
                clampedReturn,
                totalDays,
                usedDays,
                totalRentAmount,
                rentPaid,
                depositPaid,
                usedRentAmount,
                forfeitedDepositAmount,
                grossRefundAmount,
                unpaidFeesAmount,
                estimatedNetRefund,
                grossRefundAmount.signum() > 0,
                unpaidDtos
        );
        return new Breakdown(preview, unpaidInvoices);
    }

    private List<FeeCharge> prepareCharges(List<Invoice> unpaidInvoices, List<SettlementFeeItem> feeItems) {
        List<FeeCharge> charges = new ArrayList<>();
        for (Invoice inv : unpaidInvoices) {
            if (inv.totalAmount().signum() > 0) {
                charges.add(new FeeCharge(inv, inv.getFeeTypeId(),
                        hasText(inv.getDescription()) ? inv.getDescription() : "Phí " + inv.getType().name(),
                        inv.totalAmount()));
            }
        }
        if (feeItems == null || feeItems.isEmpty()) {
            return charges;
        }
        FeeType fallbackDamageType = null;
        for (SettlementFeeItem item : feeItems) {
            if (item == null || item.amount() == null || item.amount().signum() <= 0) {
                continue;
            }
            FeeType resolvedType;
            if (item.feeTypeId() != null) {
                resolvedType = feeTypes.findById(item.feeTypeId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.BAD_REQUEST,
                                "Loại phụ phí không tồn tại: " + item.feeTypeId()));
            } else {
                if (fallbackDamageType == null) {
                    fallbackDamageType = feeTypes.findByCode(DAMAGE_FALLBACK_CODE)
                            .orElseGet(() -> feeTypes.findByActiveTrueOrderByIdAsc().stream().findFirst()
                                    .orElseThrow(() -> new BusinessException(ErrorCode.BAD_REQUEST,
                                            "Chưa có danh mục phụ phí để ghi nhận phí hư hại")));
                }
                resolvedType = fallbackDamageType;
            }
            String desc = hasText(item.description()) ? item.description().trim() : resolvedType.getName();
            charges.add(new FeeCharge(null, resolvedType.getId(), desc, item.amount()));
        }
        return charges;
    }

    private List<DeductionLink> applyDeductionsAndInvoices(Long rentalId, List<FeeCharge> charges,
                                                           BigDecimal grossRefund, Instant now) {
        List<DeductionLink> links = new ArrayList<>();
        BigDecimal remainingCredit = grossRefund;

        for (FeeCharge charge : charges) {
            if (charge.existingInvoice() != null) {
                Invoice inv = charge.existingInvoice();
                BigDecimal amount = charge.amount();
                if (remainingCredit.compareTo(amount) >= 0) {
                    recordOffsetPayment(inv, amount, now);
                    remainingCredit = remainingCredit.subtract(amount);
                    links.add(new DeductionLink(inv.getId(), charge.feeTypeId(), charge.description(), amount));
                } else if (remainingCredit.signum() > 0) {
                    // Split partially covered existing invoice so unpaid balance remains collectable.
                    BigDecimal covered = remainingCredit;
                    BigDecimal owed = amount.subtract(covered);
                    inv.markCancelled();
                    Invoice paidPart = invoices.save(Invoice.create(
                            inv.getType(), rentalId, null, inv.getFeeTypeId(),
                            charge.description() + " (cấn trừ trả kho)", covered, BigDecimal.ZERO, now));
                    recordOffsetPayment(paidPart, covered, now);
                    invoices.save(Invoice.create(
                            inv.getType(), rentalId, null, inv.getFeeTypeId(),
                            charge.description() + " (còn thiếu sau cấn trừ)", owed, BigDecimal.ZERO,
                            now.plus(3, ChronoUnit.DAYS)));
                    remainingCredit = BigDecimal.ZERO;
                    links.add(new DeductionLink(paidPart.getId(), charge.feeTypeId(), charge.description(), covered));
                }
                continue;
            }

            BigDecimal amount = charge.amount();
            if (remainingCredit.compareTo(amount) >= 0) {
                Invoice extra = invoices.save(Invoice.create(
                        Invoice.Type.EXTRA, rentalId, null, charge.feeTypeId(),
                        charge.description(), amount, BigDecimal.ZERO, now));
                recordOffsetPayment(extra, amount, now);
                remainingCredit = remainingCredit.subtract(amount);
                links.add(new DeductionLink(extra.getId(), charge.feeTypeId(), charge.description(), amount));
            } else if (remainingCredit.signum() > 0) {
                BigDecimal covered = remainingCredit;
                BigDecimal owed = amount.subtract(covered);
                Invoice coveredExtra = invoices.save(Invoice.create(
                        Invoice.Type.EXTRA, rentalId, null, charge.feeTypeId(),
                        charge.description() + " (cấn trừ trả kho)", covered, BigDecimal.ZERO, now));
                recordOffsetPayment(coveredExtra, covered, now);
                invoices.save(Invoice.create(
                        Invoice.Type.EXTRA, rentalId, null, charge.feeTypeId(),
                        charge.description() + " (còn thiếu sau cấn trừ)", owed, BigDecimal.ZERO,
                        now.plus(3, ChronoUnit.DAYS)));
                remainingCredit = BigDecimal.ZERO;
                links.add(new DeductionLink(coveredExtra.getId(), charge.feeTypeId(), charge.description(), covered));
            } else {
                invoices.save(Invoice.create(
                        Invoice.Type.EXTRA, rentalId, null, charge.feeTypeId(),
                        charge.description(), amount, BigDecimal.ZERO, now.plus(3, ChronoUnit.DAYS)));
            }
        }
        return links;
    }

    private void recordOffsetPayment(Invoice invoice, BigDecimal amount, Instant now) {
        String ref = "OFFSET-" + invoice.getId() + "-"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        PaymentAttempt attempt = PaymentAttempt.pending(invoice.getId(), amount, "REFUND_OFFSET", ref);
        attempt.succeed(now, null);
        paymentAttempts.save(attempt);
        invoice.markPaid();
    }

    private void completeOpenTasks(Long rentalId, TaskType type, String notes, Instant now) {
        for (StaffTask task : staffTasks.findByRentalIdAndTaskTypeAndStatusNot(rentalId, type, TaskStatus.CANCELLED)) {
            if (task.getStatus() != TaskStatus.DONE) {
                task.startIfNotStarted();
                if (hasText(notes)) {
                    task.setNotes(notes);
                }
                task.complete(now);
            }
        }
    }

    private LocalDate resolveSettlementDate(Rental rental, LocalDate requested) {
        LocalDate base = requested != null ? requested
                : (rental.getReturnedAt() != null
                ? rental.getReturnedAt().atZone(BIZ_ZONE).toLocalDate()
                : LocalDate.now(BIZ_ZONE));
        return base.isBefore(rental.getStartDate()) ? rental.getStartDate() : base;
    }

    private static BigDecimal sumPaidInvoices(List<Invoice> rentalInvoices, Invoice.Type type) {
        return rentalInvoices.stream()
                .filter(inv -> inv.getType() == type && inv.getStatus() == Invoice.Status.PAID)
                .map(Invoice::totalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static int rentalMonthsOf(LocalDate startDate, LocalDate endDate) {
        int months = 1;
        while (startDate.plusMonths(months).isBefore(endDate)) {
            months++;
        }
        return months;
    }

    private RefundResponse toResponse(RefundRequest refund) {
        return toResponses(List.of(refund)).getFirst();
    }

    private List<RefundResponse> toResponses(List<RefundRequest> list) {
        return toResponses(list, Map.of());
    }

    private List<RefundResponse> toResponses(List<RefundRequest> list, Map<Long, Rental> preloadedRentals) {
        if (list.isEmpty()) {
            return List.of();
        }
        Set<Long> refundIds = list.stream().map(RefundRequest::getId).collect(Collectors.toSet());
        Map<Long, List<RefundDeduction>> deductionsByRefund = refundDeductions
                .findByRefundRequestIdInOrderByIdAsc(refundIds).stream()
                .collect(Collectors.groupingBy(RefundDeduction::getRefundRequestId));

        Set<Long> rentalIds = list.stream().map(RefundRequest::getRentalId).collect(Collectors.toSet());
        Map<Long, Rental> rentalMap = new HashMap<>(preloadedRentals);
        List<Long> missingRentalIds = rentalIds.stream().filter(id -> !rentalMap.containsKey(id)).toList();
        if (!missingRentalIds.isEmpty()) {
            rentals.findAllById(missingRentalIds).forEach(r -> rentalMap.put(r.getId(), r));
        }

        Set<Long> unitIds = rentalMap.values().stream().map(Rental::getUnitId).collect(Collectors.toSet());
        Map<Long, StorageUnit> unitMap = unitIds.isEmpty() ? Map.of()
                : units.findAllById(unitIds).stream().collect(Collectors.toMap(StorageUnit::getId, Function.identity()));

        Set<Long> facilityIds = list.stream().map(RefundRequest::getFacilityId).collect(Collectors.toSet());
        Map<Long, Facility> facilityMap = facilityIds.isEmpty() ? Map.of()
                : facilities.findAllById(facilityIds).stream().collect(Collectors.toMap(Facility::getId, Function.identity()));

        Set<Long> userIds = new LinkedHashSet<>();
        rentalMap.values().forEach(r -> userIds.add(r.getCustomerId()));
        list.forEach(r -> {
            if (r.getCompletedByUserId() != null) {
                userIds.add(r.getCompletedByUserId());
            }
        });
        Map<Long, User> userMap = userIds.isEmpty() ? Map.of()
                : users.findAllById(userIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));

        return list.stream().map(refund -> {
            Rental rental = rentalMap.get(refund.getRentalId());
            StorageUnit unit = rental == null ? null : unitMap.get(rental.getUnitId());
            Facility facility = facilityMap.get(refund.getFacilityId());
            User customer = rental == null ? null : userMap.get(rental.getCustomerId());
            User completedBy = refund.getCompletedByUserId() == null ? null : userMap.get(refund.getCompletedByUserId());
            List<RefundDeductionDto> deductionDtos = deductionsByRefund
                    .getOrDefault(refund.getId(), List.of()).stream()
                    .map(d -> new RefundDeductionDto(d.getId(), d.getInvoiceId(), d.getFeeTypeId(),
                            d.getDescription(), d.getAmount()))
                    .toList();
            String proofUrl = refund.getProofImageKey() == null ? null
                    : "/api/v1/refunds/" + refund.getId() + "/proof-image";
            return new RefundResponse(
                    refund.getId(),
                    refund.getFacilityId(),
                    facility == null ? null : facility.getName(),
                    refund.getRentalId(),
                    unit == null ? null : unit.getUnitCode(),
                    customer == null ? null : customer.getFullName(),
                    customer == null ? null : customer.getPhone(),
                    refund.getRefundType(),
                    refund.getStatus(),
                    refund.getTotalRentAmount(),
                    refund.getDepositAmount(),
                    refund.getTotalDays(),
                    refund.getUsedDays(),
                    refund.getUsedRentAmount(),
                    refund.getForfeitedDepositAmount(),
                    refund.getGrossRefundAmount(),
                    refund.getDeductionAmount(),
                    refund.getNetRefundAmount(),
                    refund.getBankName(),
                    refund.getBankAccountNo(),
                    refund.getBankAccountHolder(),
                    refund.getTransferReference(),
                    proofUrl,
                    refund.getNote(),
                    completedBy == null ? null : completedBy.getFullName(),
                    refund.getCreatedAt(),
                    refund.getCompletedAt(),
                    deductionDtos
            );
        }).toList();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
