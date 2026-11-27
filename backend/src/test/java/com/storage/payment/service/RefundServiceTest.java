package com.storage.payment.service;

import com.storage.account.entity.User;
import com.storage.account.entity.UserRole;
import com.storage.account.entity.UserStatus;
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
import com.storage.payment.entity.RefundRequest;
import com.storage.payment.repository.BusinessPolicyRepository;
import com.storage.payment.repository.FeeTypeRepository;
import com.storage.payment.repository.InvoiceRepository;
import com.storage.payment.repository.PaymentAttemptRepository;
import com.storage.payment.repository.RefundDeductionRepository;
import com.storage.payment.repository.RefundRequestRepository;
import com.storage.rental.entity.Rental;
import com.storage.rental.entity.RentalStatus;
import com.storage.rental.repository.RentalRepository;
import com.storage.rental.repository.StaffTaskRepository;
import com.storage.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RefundServiceTest {

    @Mock private RentalRepository rentals;
    @Mock private StorageUnitRepository units;
    @Mock private FacilityRepository facilities;
    @Mock private InvoiceRepository invoices;
    @Mock private PaymentAttemptRepository paymentAttempts;
    @Mock private BusinessPolicyRepository policies;
    @Mock private FeeTypeRepository feeTypes;
    @Mock private StaffTaskRepository staffTasks;
    @Mock private RefundRequestRepository refundRequests;
    @Mock private RefundDeductionRepository refundDeductions;
    @Mock private UserRepository users;
    @Mock private FacilityAccessService facilityAccess;
    @Mock private ActivityLogService activityLog;

    private RefundProofStorage proofStorage;
    private RefundService service;

    @BeforeEach
    void setUp() {
        proofStorage = new RefundProofStorage(System.getProperty("java.io.tmpdir") + "/swp391-refund-test");
        service = new RefundService(
                rentals, units, facilities, invoices, paymentAttempts, policies, feeTypes,
                staffTasks, refundRequests, refundDeductions, users, facilityAccess, activityLog,
                proofStorage
        );
    }

    @Test
    void earlyReturnForfeitsDepositProratesRentAndDeductsDamageFees() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        LocalDate end = LocalDate.of(2026, 12, 1);
        LocalDate returnDate = LocalDate.of(2026, 11, 11); // 20 days remaining > 7 notice days

        Rental rental = activeRental(100L, 50L, 10L, start, end,
                new BigDecimal("3000000.00"), new BigDecimal("450000.00"));
        rental.setPayoutBankInfo("Vietcombank", "0123456789", "NGUYEN VAN A");

        StorageUnit unit = occupiedUnit(10L, 1L, "A-01");
        BusinessPolicy policy = policyWithReturnNotice(7);
        Invoice fullPaid = paidFullInvoice(1L, 100L, new BigDecimal("3450000.00"));
        FeeType lockFee = feeType(2L, "LOCK_REPLACEMENT", "Thay khóa kho", new BigDecimal("300000.00"));
        FeeType cleaningFee = feeType(3L, "CLEANING", "Phí vệ sinh", new BigDecimal("200000.00"));

        when(rentals.findWithLockById(100L)).thenReturn(Optional.of(rental));
        when(units.findWithLockById(10L)).thenReturn(Optional.of(unit));
        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.of(policy));
        when(invoices.findByRentalIdOrderByCreatedAtDesc(100L)).thenReturn(List.of(fullPaid));
        when(feeTypes.findById(2L)).thenReturn(Optional.of(lockFee));
        when(feeTypes.findById(3L)).thenReturn(Optional.of(cleaningFee));
        when(staffTasks.findByRentalIdAndTaskTypeAndStatusNot(eq(100L), any(), any())).thenReturn(List.of());
        when(invoices.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 900L);
            return saved;
        });
        when(refundRequests.save(any(RefundRequest.class))).thenAnswer(inv -> {
            RefundRequest saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 77L);
            return saved;
        });
        when(units.findAllById(any())).thenReturn(List.of(unit));
        when(rentals.findAllById(any())).thenReturn(List.of(rental));
        when(facilities.findAllById(any())).thenReturn(List.of(unit.getFacility()));
        when(users.findAllById(any())).thenReturn(List.of(customer(50L)));

        SettlementResponse response = service.completeReturnSettlement(
                100L,
                9L,
                new CompleteSettlementRequest(
                        returnDate,
                        "Hỏng khóa và cần vệ sinh",
                        "FAIL",
                        List.of(
                                new SettlementFeeItem(2L, "Thay khóa kho", new BigDecimal("300000.00")),
                                new SettlementFeeItem(3L, "Phí vệ sinh", new BigDecimal("200000.00"))
                        )
                )
        );

        assertThat(response.rentalStatus()).isEqualTo("RETURNED");
        assertThat(response.unitStatus()).isEqualTo("MAINTENANCE");
        assertThat(response.grossRefundAmount()).isEqualByComparingTo("2000000.00");
        assertThat(response.totalDeductionAmount()).isEqualByComparingTo("500000.00");
        assertThat(response.netRefundAmount()).isEqualByComparingTo("1500000.00");
        assertThat(response.remainingOwedAmount()).isEqualByComparingTo("0.00");
        assertThat(response.refund().refundType()).isEqualTo(RefundRequest.RefundType.EARLY_RETURN);
        assertThat(response.refund().forfeitedDepositAmount()).isEqualByComparingTo("450000.00");
        assertThat(response.refund().usedDays()).isEqualTo(10);
        assertThat(response.refund().usedRentAmount()).isEqualByComparingTo("1000000.00");
        assertThat(response.refund().status()).isEqualTo(RefundRequest.Status.PENDING_TRANSFER);
        verify(refundDeductions, times(2)).save(any());
    }

    @Test
    void noticeWindowReturnRefundsOnlyDepositAndForfeitsNoDeposit() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        LocalDate end = LocalDate.of(2026, 12, 1);
        LocalDate returnDate = LocalDate.of(2026, 11, 26); // 5 days remaining <= 7 notice days

        Rental rental = activeRental(101L, 50L, 10L, start, end,
                new BigDecimal("3000000.00"), new BigDecimal("450000.00"));
        Invoice fullPaid = paidFullInvoice(1L, 101L, new BigDecimal("3450000.00"));

        when(rentals.findByIdAndCustomerId(101L, 50L)).thenReturn(Optional.of(rental));
        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.of(policyWithReturnNotice(7)));
        when(invoices.findByRentalIdOrderByCreatedAtDesc(101L)).thenReturn(List.of(fullPaid));

        ReturnPreviewResponse preview = service.previewCustomerReturn(50L, 101L, returnDate);

        assertThat(preview.refundType()).isEqualTo(RefundRequest.RefundType.NOTICE_WINDOW_RETURN);
        assertThat(preview.forfeitedDepositAmount()).isEqualByComparingTo("0.00");
        assertThat(preview.estimatedGrossRefund()).isEqualByComparingTo("450000.00");
    }

    @Test
    void endOfTermReturnRefundsDepositMinusOverdueAndDamageFees() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        LocalDate end = LocalDate.of(2026, 12, 1);
        LocalDate returnDate = LocalDate.of(2026, 12, 3); // overdue / past endDate

        Rental rental = activeRental(102L, 50L, 10L, start, end,
                new BigDecimal("3000000.00"), new BigDecimal("450000.00"));
        rental.transitionTo(RentalStatus.OVERDUE);

        StorageUnit unit = occupiedUnit(10L, 1L, "A-02");
        Invoice depPaid = Invoice.create(Invoice.Type.DEPOSIT, 102L, null, null,
                "Cọc", new BigDecimal("450000.00"), BigDecimal.ZERO, null);
        ReflectionTestUtils.setField(depPaid, "id", 10L);
        depPaid.markPaid();

        Invoice rentPaid = Invoice.create(Invoice.Type.RENTAL, 102L, null, null,
                "Thuê", new BigDecimal("3000000.00"), BigDecimal.ZERO, null);
        ReflectionTestUtils.setField(rentPaid, "id", 11L);
        rentPaid.markPaid();

        Invoice overduePending = Invoice.create(Invoice.Type.OVERDUE, 102L, null, null,
                "Phí quá hạn 2 ngày", new BigDecimal("100000.00"), BigDecimal.ZERO, null);
        ReflectionTestUtils.setField(overduePending, "id", 12L);

        when(rentals.findWithLockById(102L)).thenReturn(Optional.of(rental));
        when(units.findWithLockById(10L)).thenReturn(Optional.of(unit));
        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.of(policyWithReturnNotice(7)));
        when(invoices.findByRentalIdOrderByCreatedAtDesc(102L))
                .thenReturn(List.of(overduePending, rentPaid, depPaid));
        when(staffTasks.findByRentalIdAndTaskTypeAndStatusNot(eq(102L), any(), any())).thenReturn(List.of());
        when(refundRequests.save(any(RefundRequest.class))).thenAnswer(inv -> {
            RefundRequest saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 88L);
            return saved;
        });
        when(units.findAllById(any())).thenReturn(List.of(unit));
        when(rentals.findAllById(any())).thenReturn(List.of(rental));
        when(facilities.findAllById(any())).thenReturn(List.of(unit.getFacility()));
        when(users.findAllById(any())).thenReturn(List.of(customer(50L)));

        SettlementResponse response = service.completeReturnSettlement(
                102L, 9L, new CompleteSettlementRequest(returnDate, "Kho sạch sẽ", "PASS", List.of()));

        assertThat(response.unitStatus()).isEqualTo("AVAILABLE");
        assertThat(response.grossRefundAmount()).isEqualByComparingTo("450000.00");
        assertThat(response.totalDeductionAmount()).isEqualByComparingTo("100000.00");
        assertThat(response.netRefundAmount()).isEqualByComparingTo("350000.00");
        assertThat(response.refund().refundType()).isEqualTo(RefundRequest.RefundType.END_OF_TERM_RETURN);
        assertThat(response.refund().status()).isEqualTo(RefundRequest.Status.AWAITING_BANK_INFO);
    }

    @Test
    void earlyReturnShortfallCreatesPendingExtraInvoiceWhenDamagesExceedGrossRefund() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        LocalDate end = LocalDate.of(2026, 12, 1);
        LocalDate returnDate = LocalDate.of(2026, 11, 21); // 10 days left > 7 -> early return: 1,000,000 gross

        Rental rental = activeRental(103L, 50L, 10L, start, end,
                new BigDecimal("3000000.00"), new BigDecimal("450000.00"));
        StorageUnit unit = occupiedUnit(10L, 1L, "A-03");
        Invoice fullPaid = paidFullInvoice(1L, 103L, new BigDecimal("3450000.00"));
        FeeType repair = feeType(4L, "DAMAGE_REPAIR", "Phí hư hại", BigDecimal.ZERO);

        when(rentals.findWithLockById(103L)).thenReturn(Optional.of(rental));
        when(units.findWithLockById(10L)).thenReturn(Optional.of(unit));
        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.of(policyWithReturnNotice(7)));
        when(invoices.findByRentalIdOrderByCreatedAtDesc(103L)).thenReturn(List.of(fullPaid));
        when(feeTypes.findByCode("DAMAGE_REPAIR")).thenReturn(Optional.of(repair));
        when(staffTasks.findByRentalIdAndTaskTypeAndStatusNot(eq(103L), any(), any())).thenReturn(List.of());
        when(invoices.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 901L);
            return saved;
        });

        SettlementResponse response = service.completeReturnSettlement(
                103L, 9L,
                new CompleteSettlementRequest(
                        returnDate,
                        "Vỡ vách ngăn",
                        "FAIL",
                        List.of(new SettlementFeeItem(null, "Sửa vách ngăn", new BigDecimal("1400000.00")))
                )
        );

        assertThat(response.grossRefundAmount()).isEqualByComparingTo("1000000.00");
        assertThat(response.totalDeductionAmount()).isEqualByComparingTo("1400000.00");
        assertThat(response.netRefundAmount()).isEqualByComparingTo("0.00");
        assertThat(response.remainingOwedAmount()).isEqualByComparingTo("400000.00");
        assertThat(response.refund()).isNull();

        ArgumentCaptor<Invoice> invoiceCaptor = ArgumentCaptor.forClass(Invoice.class);
        verify(invoices, times(2)).save(invoiceCaptor.capture());
        assertThat(invoiceCaptor.getAllValues())
                .anyMatch(inv -> inv.getStatus() == Invoice.Status.PENDING
                        && inv.totalAmount().compareTo(new BigDecimal("400000.00")) == 0);
    }

    @Test
    void completeRefundRequiresProofImageAndStoresCompletedReceipt() throws Exception {
        RefundRequest refund = RefundRequest.create(
                1L, 100L, null, RefundRequest.RefundType.EARLY_RETURN,
                new BigDecimal("3000000.00"), new BigDecimal("450000.00"),
                30, 10, new BigDecimal("1000000.00"), new BigDecimal("450000.00"),
                new BigDecimal("2000000.00"), BigDecimal.ZERO, new BigDecimal("2000000.00"),
                "Vietcombank", "0123456789", "NGUYEN VAN A", "Trả sớm", 50L
        );
        ReflectionTestUtils.setField(refund, "id", 55L);

        assertThatThrownBy(() -> service.completeRefund(55L, 9L, new CompleteRefundInput("FT1", null), null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("ảnh hóa đơn chuyển tiền");

        ByteArrayOutputStream pngBytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", pngBytes);
        MockMultipartFile file = new MockMultipartFile("proofImage", "receipt.png", "image/png", pngBytes.toByteArray());

        Rental rental = activeRental(100L, 50L, 10L, LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1), new BigDecimal("3000000.00"), new BigDecimal("450000.00"));
        StorageUnit unit = occupiedUnit(10L, 1L, "A-01");

        when(refundRequests.findWithLockById(55L)).thenReturn(Optional.of(refund));
        when(rentals.findAllById(any())).thenReturn(List.of(rental));
        when(units.findAllById(any())).thenReturn(List.of(unit));
        when(facilities.findAllById(any())).thenReturn(List.of(unit.getFacility()));
        when(users.findAllById(any())).thenReturn(List.of(customer(50L), manager(9L)));

        RefundResponse done = service.completeRefund(
                55L, 9L, new CompleteRefundInput("FT26331001", "Đã chuyển khoản"), file);

        assertThat(done.status()).isEqualTo(RefundRequest.Status.COMPLETED);
        assertThat(done.transferReference()).isEqualTo("FT26331001");
        assertThat(done.proofImageUrl()).isEqualTo("/api/v1/refunds/55/proof-image");
        assertThat(done.completedByName()).isEqualTo("Quản lý Kho");
    }

    @Test
    void reservedCancellationDeductsPolicyFeeAndCreatesRefundRequest() {
        Rental rental = Rental.createHold(50L, 10L, LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 1, 1), new BigDecimal("2000000.00"), Instant.now().plusSeconds(900));
        ReflectionTestUtils.setField(rental, "id", 104L);
        rental.setDepositAmount(new BigDecimal("300000.00"));
        rental.transitionTo(RentalStatus.RESERVED);
        rental.transitionTo(RentalStatus.CANCELLED);

        StorageUnit unit = occupiedUnit(10L, 1L, "A-04");
        Invoice depPaid = Invoice.create(Invoice.Type.DEPOSIT, 104L, null, null,
                "Cọc", new BigDecimal("300000.00"), BigDecimal.ZERO, null);
        depPaid.markPaid();

        BusinessPolicy policy = BusinessPolicy.initial();
        policy.update(new BigDecimal("15"), 7, new BigDecimal("100000.00"), 7,
                3, new BigDecimal("50000"), new BigDecimal("10"), 1L);

        when(invoices.findByRentalIdOrderByCreatedAtDesc(104L)).thenReturn(List.of(depPaid));
        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.of(policy));
        when(units.findById(10L)).thenReturn(Optional.of(unit));
        when(refundRequests.save(any(RefundRequest.class))).thenAnswer(inv -> {
            RefundRequest saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 99L);
            return saved;
        });

        service.createCancellationRefundIfPaid(rental, 50L, "ACB", "99887766", "NGUYEN VAN A", "Đổi kế hoạch");

        ArgumentCaptor<RefundRequest> captor = ArgumentCaptor.forClass(RefundRequest.class);
        verify(refundRequests).save(captor.capture());
        assertThat(captor.getValue().getRefundType()).isEqualTo(RefundRequest.RefundType.RESERVED_CANCELLATION);
        assertThat(captor.getValue().getGrossRefundAmount()).isEqualByComparingTo("300000.00");
        assertThat(captor.getValue().getDeductionAmount()).isEqualByComparingTo("100000.00");
        assertThat(captor.getValue().getNetRefundAmount()).isEqualByComparingTo("200000.00");
        assertThat(captor.getValue().getStatus()).isEqualTo(RefundRequest.Status.PENDING_TRANSFER);
    }

    private static Rental activeRental(Long id, Long customerId, Long unitId, LocalDate start, LocalDate end,
                                      BigDecimal pricePerMonth, BigDecimal deposit) {
        Rental r = Rental.createHold(customerId, unitId, start, end, pricePerMonth, Instant.now().plusSeconds(900));
        ReflectionTestUtils.setField(r, "id", id);
        r.setDepositAmount(deposit);
        r.transitionTo(RentalStatus.RESERVED);
        r.transitionTo(RentalStatus.ACTIVE);
        return r;
    }

    private static StorageUnit occupiedUnit(Long id, Long facilityId, String code) {
        Facility f = new Facility();
        ReflectionTestUtils.setField(f, "id", facilityId);
        f.setName("Kho Nam Sài Gòn");
        StorageUnit u = new StorageUnit();
        ReflectionTestUtils.setField(u, "id", id);
        u.setFacility(f);
        u.setUnitCode(code);
        u.setStatus(StorageUnitStatus.OCCUPIED);
        return u;
    }

    private static BusinessPolicy policyWithReturnNotice(int returnNoticeDays) {
        BusinessPolicy policy = BusinessPolicy.initial();
        policy.update(new BigDecimal("15"), 7, BigDecimal.ZERO, returnNoticeDays,
                3, new BigDecimal("50000"), new BigDecimal("10"), 1L);
        return policy;
    }

    private static Invoice paidFullInvoice(Long id, Long rentalId, BigDecimal amount) {
        Invoice inv = Invoice.create(Invoice.Type.RENTAL, rentalId, null, null,
                "Full", amount, BigDecimal.ZERO, null);
        ReflectionTestUtils.setField(inv, "id", id);
        inv.markPaid();
        return inv;
    }

    private static FeeType feeType(Long id, String code, String name, BigDecimal defaultAmount) {
        FeeType ft = FeeType.create(code, name, defaultAmount, true);
        ReflectionTestUtils.setField(ft, "id", id);
        return ft;
    }

    private static User customer(Long id) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setFullName("Nguyễn Văn A");
        u.setPhone("0909123456");
        u.setRole(UserRole.CUSTOMER);
        u.setStatus(UserStatus.ACTIVE);
        return u;
    }

    private static User manager(Long id) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setFullName("Quản lý Kho");
        u.setRole(UserRole.FACILITY_MANAGER);
        u.setStatus(UserStatus.ACTIVE);
        return u;
    }
}
