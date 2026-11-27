package com.storage.ops.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.storage.account.entity.User;
import com.storage.account.entity.UserRole;
import com.storage.account.entity.UserStatus;
import com.storage.account.repository.UserRepository;
import com.storage.facility.entity.Facility;
import com.storage.facility.entity.StorageUnit;
import com.storage.facility.entity.StorageUnitStatus;
import com.storage.facility.entity.UnitType;
import com.storage.facility.repository.FacilityRepository;
import com.storage.facility.repository.StorageUnitRepository;
import com.storage.facility.repository.UnitTypeRepository;
import com.storage.facility.service.FacilityAccessService;
import com.storage.ops.dto.OpsDtos.AssignTaskInput;
import com.storage.ops.dto.OpsDtos.AttentionItem;
import com.storage.ops.dto.OpsDtos.FacilityDashboard;
import com.storage.ops.dto.OpsDtos.FacilityDto;
import com.storage.ops.dto.OpsDtos.HandoverInput;
import com.storage.ops.dto.OpsDtos.OccupancyByType;
import com.storage.ops.dto.OpsDtos.RentalDto;
import com.storage.ops.dto.OpsDtos.RentalList;
import com.storage.ops.dto.OpsDtos.RentalSummary;
import com.storage.ops.dto.OpsDtos.ReturnInput;
import com.storage.ops.dto.OpsDtos.StaffMemberDto;
import com.storage.ops.dto.OpsDtos.StaffTaskDto;
import com.storage.ops.dto.OpsDtos.StorageUnitDto;
import com.storage.ops.dto.OpsDtos.StorageUnitInput;
import com.storage.ops.dto.OpsDtos.TaskList;
import com.storage.ops.dto.OpsDtos.TaskRentalPair;
import com.storage.ops.dto.OpsDtos.TaskSummary;
import com.storage.ops.dto.OpsDtos.TicketDto;
import com.storage.ops.dto.OpsDtos.TicketList;
import com.storage.ops.dto.OpsDtos.TicketTaskPair;
import com.storage.ops.dto.OpsDtos.UnitInspectionInput;
import com.storage.ops.dto.OpsDtos.UnitList;
import com.storage.ops.dto.OpsDtos.UnitStatusInput;
import com.storage.ops.dto.OpsDtos.UnitSummary;
import com.storage.ops.dto.OpsDtos.UnitTypeDto;
import com.storage.payment.entity.Invoice;
import com.storage.payment.entity.PaymentAttempt;
import com.storage.payment.repository.InvoiceRepository;
import com.storage.payment.repository.PaymentAttemptRepository;
import com.storage.rental.entity.Rental;
import com.storage.rental.entity.RentalStatus;
import com.storage.rental.entity.StaffTask;
import com.storage.rental.entity.TaskStatus;
import com.storage.rental.entity.TaskType;
import com.storage.rental.repository.RentalRepository;
import com.storage.rental.repository.StaffTaskRepository;
import com.storage.rental.service.RentalService;
import com.storage.shared.exception.BusinessException;
import com.storage.shared.exception.ErrorCode;
import com.storage.shared.exception.NotFoundException;
import com.storage.shared.security.SecurityUtils;
import com.storage.shared.security.UserPrincipal;
import com.storage.shared.service.Analytics;
import com.storage.shared.text.Strings;
import com.storage.support.entity.SupportTicket;
import com.storage.support.repository.SupportTicketRepository;

/**
 * Facility workspace used by the FE2 pages under frontend/src/features/{facility,staff}.
 * Every read and write is limited to the facilities the caller may touch.
 */
@Service
public class OpsService {

    private static final int EXPIRING_WINDOW_DAYS = 14;
    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final List<String> TABS =
            List.of("reserved", "active", "expiring", "overdue", "ended");
    private static final Set<UserRole> FACILITY_ROLES =
            EnumSet.of(UserRole.FACILITY_STAFF, UserRole.FACILITY_MANAGER);

    private final FacilityRepository facilities;
    private final UnitTypeRepository unitTypes;
    private final StorageUnitRepository units;
    private final RentalRepository rentals;
    private final StaffTaskRepository staffTasks;
    private final UserRepository users;
    private final InvoiceRepository invoices;
    private final PaymentAttemptRepository paymentAttempts;
    private final SupportTicketRepository tickets;
    private final FacilityAccessService facilityAccess;
    private final Analytics analytics;
    private final RentalService rentalService;

    public OpsService(FacilityRepository facilities,
                      UnitTypeRepository unitTypes,
                      StorageUnitRepository units,
                      RentalRepository rentals,
                      StaffTaskRepository staffTasks,
                      UserRepository users,
                      InvoiceRepository invoices,
                      PaymentAttemptRepository paymentAttempts,
                      SupportTicketRepository tickets,
                      FacilityAccessService facilityAccess,
                      Analytics analytics,
                      RentalService rentalService) {
        this.facilities = facilities;
        this.unitTypes = unitTypes;
        this.units = units;
        this.rentals = rentals;
        this.staffTasks = staffTasks;
        this.users = users;
        this.invoices = invoices;
        this.paymentAttempts = paymentAttempts;
        this.tickets = tickets;
        this.facilityAccess = facilityAccess;
        this.analytics = analytics;
        this.rentalService = rentalService;
    }

    // ---------- catalog ----------

    @Transactional(readOnly = true)
    public List<FacilityDto> facilities() {
        return facilitiesInScope().stream()
                .map(facility -> new FacilityDto(facility.getId(), facility.getCode(),
                        facility.getName(), facility.getAddress(), facility.getStatus(),
                        facility.getImageUrl()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UnitTypeDto> unitTypes() {
        return unitTypes.findAll(Sort.by("name")).stream()
                .map(type -> new UnitTypeDto(type.getId(), type.getName(), type.getSizeM2(),
                        type.getDescription(), type.getMinMonthlyPrice(),
                        type.getMaxMonthlyPrice(), type.getImageUrl()))
                .toList();
    }

    // ---------- units ----------

    @Transactional(readOnly = true)
    public UnitList units(Long facilityId, String search, Long unitTypeId, StorageUnitStatus status,
                          String priceBand) {
        requireAccess(facilityId);
        List<StorageUnit> all = units.findByFacilityId(facilityId);
        List<StorageUnitDto> items = all.stream()
                .filter(unit -> unitTypeId == null || unit.getUnitType().getId().equals(unitTypeId))
                .filter(unit -> status == null || unit.getStatus() == status)
                .filter(unit -> matchesText(unit.getUnitCode(), unit.getLocationLabel(), search))
                .filter(unit -> inPriceBand(unit, priceBand))
                .map(OpsService::toUnitDto)
                .toList();
        return new UnitList(items, new UnitSummary(all.size(), tally(all, StorageUnitStatus.class,
                StorageUnit::getStatus)));
    }

    @Transactional
    public StorageUnitDto createUnit(StorageUnitInput input) {
        requireAccess(input.facilityId());
        Facility facility = facility(input.facilityId());
        UnitType unitType = unitTypes.findById(input.unitTypeId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.UNIT_TYPE_NOT_FOUND));
        String code = input.unitCode().trim();
        if (units.existsByFacilityIdAndUnitCode(facility.getId(), code)) {
            throw new BusinessException(ErrorCode.STORAGE_UNIT_CODE_EXISTS);
        }
        requirePriceInRange(input.monthlyPrice(), unitType);
        StorageUnit unit = new StorageUnit();
        unit.setFacility(facility);
        unit.setUnitType(unitType);
        unit.setUnitCode(code);
        unit.setLocationLabel(input.locationLabel());
        unit.setMonthlyPrice(input.monthlyPrice());
        unit.setStatus(StorageUnitStatus.AVAILABLE);
        return toUnitDto(units.save(unit));
    }

    @Transactional
    public StorageUnitDto updateUnit(Long unitId, StorageUnitInput input) {
        StorageUnit unit = unit(unitId);
        requireAccess(unit.getFacility().getId());
        UnitType unitType = unitTypes.findById(input.unitTypeId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.UNIT_TYPE_NOT_FOUND));
        String code = input.unitCode().trim();
        if (!unit.getUnitCode().equals(code)
                && units.existsByFacilityIdAndUnitCode(unit.getFacility().getId(), code)) {
            throw new BusinessException(ErrorCode.STORAGE_UNIT_CODE_EXISTS);
        }
        requirePriceInRange(input.monthlyPrice(), unitType);
        unit.setUnitCode(code);
        unit.setUnitType(unitType);
        unit.setLocationLabel(input.locationLabel());
        unit.setMonthlyPrice(input.monthlyPrice());
        return toUnitDto(unit);
    }

    @Transactional
    public StorageUnitDto changeUnitStatus(Long unitId, UnitStatusInput input) {
        StorageUnit unit = units.findWithLockById(unitId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        requireAccess(unit.getFacility().getId());
        if (!unit.getStatus().canTransitionTo(input.status())) {
            throw new BusinessException(ErrorCode.INVALID_UNIT_STATUS_TRANSITION);
        }
        if (input.status() == StorageUnitStatus.OCCUPIED && Strings.isBlank(input.reason())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chuyển kho sang OCCUPIED phải ghi rõ lý do");
        }
        unit.setStatus(input.status());
        return toUnitDto(unit);
    }

    // ---------- rentals ----------

    @Transactional
    public RentalList rentals(Long facilityId, String tab, String search, String paymentState,
                              Long unitTypeId) {
        requireAccess(facilityId);
        rentalService.markOverdueRentals();
        List<Rental> all = rentals.findByFacilityId(facilityId);
        Lookup lookup = lookup(all, List.of(), List.of());
        List<RentalDto> items = all.stream()
                .filter(rental -> Objects.equals(lookup.unitTypeIdOf(rental), unitTypeId)
                        || unitTypeId == null)
                .filter(rental -> Objects.equals(lookup.paymentStateOf(rental), paymentState)
                        || paymentState == null)
                .filter(rental -> tab == null || "all".equals(tab) || tabOf(rental).equals(tab))
                .filter(rental -> matchesRental(rental, search, lookup))
                .map(rental -> toRentalDto(rental, lookup))
                .toList();
        return new RentalList(items, summaryOf(all));
    }

    @Transactional(readOnly = true)
    public RentalDto rental(Long rentalId) {
        Rental rental = rentals.findById(rentalId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.RENTAL_NOT_FOUND));
        requireAccess(facilityIdOf(rental));
        return toRentalDto(rental, lookup(List.of(rental), List.of(), List.of()));
    }

    @Transactional
    public RentalDto confirmRentalPayment(Long rentalId) {
        Rental rental = rentalOf(rentalId);
        requireAccess(facilityIdOf(rental));
        if (rental.getStatus() != RentalStatus.RESERVED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ xác nhận thu phần còn lại cho hợp đồng đang chờ nhận kho");
        }
        List<Invoice> rentalInvoices = invoices.findByRentalIdOrderByCreatedAtDesc(rentalId);
        boolean hasPendingDeposit = rentalInvoices.stream()
                .anyMatch(inv -> inv.getType() == Invoice.Type.DEPOSIT
                        && inv.getStatus() == Invoice.Status.PENDING);
        if (hasPendingDeposit) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Hợp đồng chưa thanh toán tiền cọc");
        }
        List<Invoice> pendingRental = rentalInvoices.stream()
                .filter(inv -> inv.getType() == Invoice.Type.RENTAL
                        && inv.getStatus() == Invoice.Status.PENDING)
                .toList();
        if (pendingRental.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Hợp đồng không còn hóa đơn tiền thuê chờ thanh toán");
        }
        Instant now = Instant.now();
        for (Invoice invoice : pendingRental) {
            String ref = "CTR-" + invoice.getId() + "-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
            PaymentAttempt attempt = PaymentAttempt.pending(
                    invoice.getId(), invoice.totalAmount(), "COUNTER", ref);
            attempt.succeed(now, null);
            paymentAttempts.save(attempt);
            invoice.markPaid();
        }
        return toRentalDto(rental, lookup(List.of(rental), List.of(), List.of()));
    }

    // ---------- staff ----------

    @Transactional(readOnly = true)
    public List<StaffMemberDto> staff(Long facilityId) {
        requireAccess(facilityId);
        return users.findByFacilityIdAndRoleInAndStatus(facilityId, List.copyOf(FACILITY_ROLES),
                        UserStatus.ACTIVE).stream()
                .map(user -> new StaffMemberDto(user.getId(), user.getFullName(),
                        user.getFacilityId()))
                .toList();
    }

    // ---------- tasks ----------

    @Transactional(readOnly = true)
    public TaskList tasks(Long facilityId, String tab, TaskStatus status, String slot, String day,
                          Long rentalId, String search, boolean onlyMine) {
        requireAccess(facilityId);
        List<Long> staffIds = onlyMine
                ? List.of(SecurityUtils.requireCurrentUserId())
                : staffIdsOf(facilityId);
        List<StaffTask> all = staffIds.isEmpty() ? List.of()
                : staffTasks.findByAssignedStaffIdIn(staffIds);
        Lookup lookup = lookup(List.of(), all, List.of());
        List<StaffTask> visible = all.stream()
                .filter(task -> task.getStatus() != TaskStatus.CANCELLED)
                .toList();
        List<StaffTask> dayScoped = (day == null || "all".equals(day))
                ? visible
                : visible.stream().filter(task -> matchesDay(task, day)).toList();
        List<StaffTaskDto> items = dayScoped.stream()
                .filter(task -> rentalId == null || Objects.equals(task.getRentalId(), rentalId))
                .filter(task -> tab == null || "all".equals(tab)
                        || task.getTaskType().name().equals(tab))
                .filter(task -> status == null || task.getStatus() == status)
                .filter(task -> slot == null || "all".equals(slot) || matchesSlot(task, slot))
                .filter(task -> matchesTask(task, search, lookup))
                .map(task -> toTaskDto(task, lookup))
                .toList();
        return new TaskList(items, new TaskSummary(tally(dayScoped, TaskStatus.class,
                StaffTask::getStatus), tally(dayScoped, TaskType.class, StaffTask::getTaskType)));
    }

    @Transactional
    public StaffTaskDto assignTask(AssignTaskInput input) {
        requireAccess(input.facilityId());
        if (input.taskType() == TaskType.SUPPORT) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Dùng giao ticket cho việc này trực tiếp");
        }
        User staff = staffOfFacility(input.assignedStaffId(), input.facilityId());
        Rental rental = rentals.findById(input.rentalId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.RENTAL_NOT_FOUND));
        requireAccess(facilityIdOf(rental));
        validateAssignableTaskType(input.taskType(), rental);
        StaffTask task = new StaffTask(staff.getId(), rental.getId(), null, input.taskType(),
                input.scheduledAt() == null ? Instant.now() : input.scheduledAt());
        task.setNotes(input.notes());
        return toTaskDto(staffTasks.save(task), lookup(List.of(rental), List.of(task), List.of()));
    }

    @Transactional
    public StaffTaskDto startTask(Long taskId) {
        StaffTask task = taskOf(taskId);
        requireTaskFacilityAccess(task);
        task.startIfNotStarted();
        syncTicketOnStart(task);
        return toTaskDto(task, lookup(List.of(), List.of(task), List.of()));
    }

    @Transactional
    public StaffTaskDto completeTask(Long taskId, String notes) {
        StaffTask task = taskOf(taskId);
        requireTaskFacilityAccess(task);
        task.startIfNotStarted();
        task.setNotes(notes);
        task.complete(Instant.now());
        syncTicketOnComplete(task);
        return toTaskDto(task, lookup(List.of(), List.of(task), List.of()));
    }

    @Transactional
    public TaskRentalPair completeHandover(Long taskId, HandoverInput input) {
        StaffTask task = taskOf(taskId);
        requireTaskType(task, TaskType.HANDOVER);
        requireTaskAccess(task);
        Rental rental = rentalOf(task.getRentalId());
        requireAccess(facilityIdOf(rental));
        if (rental.getStatus() != RentalStatus.RESERVED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ nhận kho cho hợp đồng đã thanh toán và xếp kho");
        }
        boolean hasUnpaidRentalInvoices = invoices.findByRentalIdOrderByCreatedAtDesc(rental.getId())
                .stream()
                .anyMatch(inv -> (inv.getType() == Invoice.Type.DEPOSIT || inv.getType() == Invoice.Type.RENTAL)
                        && inv.getStatus() == Invoice.Status.PENDING);
        if (hasUnpaidRentalInvoices) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Khách hàng chưa thanh toán đủ tiền thuê kho — không thể bàn giao kho");
        }
        task.startIfNotStarted();
        task.setNotes(input.handoverCondition());
        task.complete(Instant.now());
        rental.checkIn(Instant.now(), input.accessMethod(), input.handoverCondition());
        StorageUnit unit = units.findWithLockById(rental.getUnitId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        unit.setStatus(StorageUnitStatus.OCCUPIED);
        Lookup lookup = lookup(List.of(rental), List.of(task), List.of());
        return new TaskRentalPair(toTaskDto(task, lookup), toRentalDto(rental, lookup));
    }

    @Transactional
    public TaskRentalPair completeReturn(Long taskId, ReturnInput input) {
        StaffTask task = taskOf(taskId);
        requireTaskType(task, TaskType.RETURN_INSPECTION);
        requireTaskAccess(task);
        Rental rental = rentalOf(task.getRentalId());
        requireAccess(facilityIdOf(rental));
        if (rental.getStatus() != RentalStatus.ACTIVE
                && rental.getStatus() != RentalStatus.OVERDUE
                && rental.getStatus() != RentalStatus.RETURN_REQUESTED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ xác nhận trả kho cho hợp đồng đang thuê, quá hạn hoặc đã yêu cầu trả kho");
        }
        task.startIfNotStarted();
        task.setNotes(input.condition());
        task.complete(Instant.now());
        rental.checkOut(Instant.now(), input.condition());
        StorageUnit unit = units.findWithLockById(rental.getUnitId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        if (unit.getStatus().canTransitionTo(StorageUnitStatus.INSPECTION)) {
            unit.setStatus(StorageUnitStatus.INSPECTION);
        }
        Lookup lookup = lookup(List.of(rental), List.of(task), List.of());
        return new TaskRentalPair(toTaskDto(task, lookup), toRentalDto(rental, lookup));
    }

    @Transactional
    public TaskRentalPair completeUnitInspection(Long taskId, UnitInspectionInput input) {
        StaffTask task = taskOf(taskId);
        requireTaskType(task, TaskType.UNIT_INSPECTION);
        requireTaskAccess(task);
        Rental rental = rentalOf(task.getRentalId());
        requireAccess(facilityIdOf(rental));
        boolean passed = "PASS".equalsIgnoreCase(input.result());
        StorageUnit unit = units.findWithLockById(rental.getUnitId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
        if (unit.getStatus() != StorageUnitStatus.INSPECTION) {
            throw new BusinessException(ErrorCode.INVALID_UNIT_STATUS_TRANSITION);
        }
        unit.setStatus(passed ? StorageUnitStatus.AVAILABLE : StorageUnitStatus.MAINTENANCE);
        task.startIfNotStarted();
        task.setNotes(input.notes());
        task.complete(Instant.now());
        Lookup lookup = lookup(List.of(rental), List.of(task), List.of());
        return new TaskRentalPair(toTaskDto(task, lookup), toRentalDto(rental, lookup));
    }

    // ---------- tickets ----------

    @Transactional(readOnly = true)
    public TicketList tickets(Long facilityId, String status, String search) {
        requireAccess(facilityId);
        List<SupportTicket> all = tickets.findByFacilityId(facilityId);
        Lookup lookup = lookup(List.of(), List.of(), all);
        List<TicketDto> items = all.stream()
                .filter(ticket -> status == null || ticket.getStatus().name().equals(status))
                .filter(ticket -> matchesText(ticket.getTitle(), ticket.getDescription(), search))
                .map(ticket -> toTicketDto(ticket, lookup))
                .toList();
        return new TicketList(items,
                tickets.countByFacilityIdAndStatusNot(facilityId, SupportTicket.Status.CLOSED));
    }

    @Transactional(readOnly = true)
    public TicketDto ticket(Long ticketId) {
        SupportTicket ticket = tickets.findById(ticketId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        requireAccess(ticket.getFacilityId());
        return toTicketDto(ticket, lookup(List.of(), List.of(), List.of(ticket)));
    }

    @Transactional
    public TicketTaskPair assignTicket(Long ticketId, Long staffId, Instant scheduledAt,
                                       String notes) {
        SupportTicket ticket = tickets.findById(ticketId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        requireAccess(ticket.getFacilityId());
        staffOfFacility(staffId, ticket.getFacilityId());
        if (ticket.getStatus() == SupportTicket.Status.RESOLVED
                || ticket.getStatus() == SupportTicket.Status.CLOSED) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Ticket đã được hoàn giải quyết, không thể giao lại");
        }
        if (ticket.getAssignedStaffId() != null
                && !ticket.getAssignedStaffId().equals(staffId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Ticket đã được giao cho người khác");
        }
        List<StaffTask> openTasks = staffTasks.findByTicketId(ticketId).stream()
                .filter(existing -> existing.getStatus() != TaskStatus.DONE
                        && existing.getStatus() != TaskStatus.CANCELLED)
                .toList();
        for (StaffTask openTask : openTasks) {
            if (openTask.getAssignedStaffId().equals(staffId)) {
                if (ticket.getAssignedStaffId() == null) {
                    ticket.assign(staffId);
                }
                Lookup lookup = lookup(List.of(), List.of(openTask), List.of(ticket));
                return new TicketTaskPair(toTicketDto(ticket, lookup),
                        toTaskDto(openTask, lookup));
            }
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Ticket đang có công việc mở cho nhân viên khác");
        }
        ticket.assign(staffId);
        StaffTask task = new StaffTask(staffId, null, ticketId, TaskType.SUPPORT,
                scheduledAt == null ? Instant.now() : scheduledAt);
        task.setNotes(notes);
        staffTasks.save(task);
        Lookup lookup = lookup(List.of(), List.of(task), List.of(ticket));
        return new TicketTaskPair(toTicketDto(ticket, lookup), toTaskDto(task, lookup));
    }

    @Transactional
    public TicketDto closeTicket(Long ticketId) {
        SupportTicket ticket = tickets.findById(ticketId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        requireAccess(ticket.getFacilityId());
        if (!ticket.close()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ đóng được ticket đã giải quyết");
        }
        return toTicketDto(ticket, lookup(List.of(), List.of(), List.of(ticket)));
    }

    @Transactional
    public TicketDto startTicket(Long ticketId) {
        SupportTicket ticket = tickets.findById(ticketId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        requireAccess(ticket.getFacilityId());
        if (!ticket.start()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ bắt đầu được ticket đang mở");
        }
        return toTicketDto(ticket, lookup(List.of(), List.of(), List.of(ticket)));
    }

    @Transactional
    public TicketDto resolveTicket(Long ticketId) {
        SupportTicket ticket = tickets.findById(ticketId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        requireAccess(ticket.getFacilityId());
        if (!ticket.resolve(Instant.now())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Chỉ giải quyết được ticket đang xử lý");
        }
        return toTicketDto(ticket, lookup(List.of(), List.of(), List.of(ticket)));
    }

    // ---------- dashboard ----------

    @Transactional
    public FacilityDashboard dashboard(Long facilityId) {
        requireAccess(facilityId);
        rentalService.markOverdueRentals();
        List<StorageUnit> allUnits = units.findByFacilityId(facilityId);
        List<Rental> allRentals = rentals.findByFacilityId(facilityId);
        List<StaffTask> allTasks = staffTasks.findByAssignedStaffIdIn(staffIdsOf(facilityId));
        LocalDate today = LocalDate.now(BIZ_ZONE);
        Lookup lookup = lookup(allRentals, List.of(), List.of());

        Map<StorageUnitStatus, Long> unitByStatus = tally(allUnits, StorageUnitStatus.class,
                StorageUnit::getStatus);
        long total = allUnits.size();
        long occupied = unitByStatus.getOrDefault(StorageUnitStatus.OCCUPIED, 0L);
        List<RentalDto> expiring = allRentals.stream()
                .filter(rental -> rental.getStatus() == RentalStatus.ACTIVE)
                .filter(rental -> !rental.getEndDate().isAfter(today.plusDays(EXPIRING_WINDOW_DAYS)))
                .sorted((a, b) -> a.getEndDate().compareTo(b.getEndDate()))
                .limit(10)
                .map(rental -> toRentalDto(rental, lookup))
                .toList();
        List<OccupancyByType> occupancyByType = allUnits.stream()
                .collect(Collectors.groupingBy(unit -> unit.getUnitType().getName()))
                .entrySet().stream()
                .map(entry -> {
                    long typeTotal = entry.getValue().size();
                    long typeOccupied = entry.getValue().stream()
                            .filter(unit -> unit.getStatus() == StorageUnitStatus.OCCUPIED).count();
                    return new OccupancyByType(entry.getKey(), typeOccupied, typeTotal,
                            Analytics.rate(typeOccupied, typeTotal));
                })
                .toList();

        List<AttentionItem> attention = new ArrayList<>();
        long overdue = allRentals.stream()
                .filter(rental -> rental.getStatus() == RentalStatus.OVERDUE).count();
        if (overdue > 0) {
            attention.add(new AttentionItem("overdue", "danger", "Hợp đồng quá hạn",
                    overdue + " hợp đồng cần xử lý", "/facility/rentals"));
        }
        if (!expiring.isEmpty()) {
            attention.add(new AttentionItem("expiring", "warning", "Hợp đồng sắp hết hạn",
                    expiring.size() + " hợp đồng hết hạn trong " + EXPIRING_WINDOW_DAYS + " ngày",
                    "/facility/rentals"));
        }
        long inInspection = unitByStatus.getOrDefault(StorageUnitStatus.INSPECTION, 0L);
        if (inInspection > 0) {
            attention.add(new AttentionItem("inspection", "warning", "Kho đang kiểm tra",
                    inInspection + " kho chờ kiểm định", "/facility/units"));
        }
        long activeTickets = tickets.countByFacilityIdAndStatusNot(facilityId,
                SupportTicket.Status.CLOSED);
        if (activeTickets > 0) {
            attention.add(new AttentionItem("tickets", "info", "Ticket đang mở",
                    activeTickets + " ticket cần xử lý", "/staff/operations"));
        }

        return new FacilityDashboard(total, occupied,
                unitByStatus.getOrDefault(StorageUnitStatus.AVAILABLE, 0L), inInspection,
                unitByStatus.getOrDefault(StorageUnitStatus.MAINTENANCE, 0L),
                Analytics.rate(occupied, total),
                Analytics.count(allRentals, rental -> rental.getStatus() == RentalStatus.ACTIVE),
                overdue,
                expiring.size(),
                allTasks.stream().filter(OpsService::isToday).count(),
                allTasks.stream().filter(task -> task.getStatus() != TaskStatus.DONE
                        && task.getStatus() != TaskStatus.CANCELLED).count(),
                activeTickets, attention, expiring, occupancyByType);
    }

    @Transactional(readOnly = true)
    public List<Analytics.MonthPoint> revenueSeries(Long facilityId, int months) {
        requireAccess(facilityId);
        Map<String, BigDecimal> byMonth = analytics.paidByMonth(rentalIdsOf(facilityId));
        return Analytics.window(byMonth, Math.max(months, 1));
    }

    // ---------- helpers ----------

    private List<Long> staffIdsOf(Long facilityId) {
        return users.findByFacilityIdAndRoleInAndStatus(facilityId, List.copyOf(FACILITY_ROLES),
                        UserStatus.ACTIVE).stream()
                .map(User::getId).toList();
    }

    private List<Long> rentalIdsOf(Long facilityId) {
        return rentals.findByFacilityId(facilityId).stream().map(Rental::getId).toList();
    }

    private List<Facility> facilitiesInScope() {
        return SecurityUtils.getCurrentUserPrincipal()
                .map(principal -> switch (principal.getRole()) {
                    case ADMIN, BUSINESS_MANAGER -> facilities.findAll(Sort.by("name"));
                    default -> principal.getFacilityId() == null ? List.<Facility>of()
                            : facilities.findById(principal.getFacilityId()).map(List::of)
                            .orElse(List.of());
                })
                .orElse(List.of());
    }

    private User staffOfFacility(Long staffId, Long facilityId) {
        User staff = users.findById(staffId)
                .filter(user -> user.getStatus() == UserStatus.ACTIVE
                        && FACILITY_ROLES.contains(user.getRole()))
                .orElseThrow(() -> new BusinessException(ErrorCode.BAD_REQUEST,
                        "Nhân viên không hợp lệ hoặc bị vô hiệu hóa"));
        if (!facilityId.equals(staff.getFacilityId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Nhân viên không thuộc cơ sở này");
        }
        return staff;
    }

    private void requireAccess(Long facilityId) {
        facilityAccess.requireFacilityAccess(facilityId);
    }

    private Facility facility(Long facilityId) {
        return facilities.findById(facilityId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.FACILITY_NOT_FOUND));
    }

    private StorageUnit unit(Long unitId) {
        return units.findById(unitId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.STORAGE_UNIT_NOT_FOUND));
    }

    private StaffTask taskOf(Long taskId) {
        return staffTasks.findById(taskId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
    }

    private Rental rentalOf(Long rentalId) {
        return rentals.findById(rentalId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.RENTAL_NOT_FOUND));
    }

    private Long facilityIdOf(Rental rental) {
        return unit(rental.getUnitId()).getFacility().getId();
    }

    private void requireTaskType(StaffTask task, TaskType expected) {
        if (task.getTaskType() != expected) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Thao tác không hợp lệ cho việc " + task.getTaskType());
        }
    }

    private void requireTaskAccess(StaffTask task) {
        requireTaskAssignee(task);
        if (task.getRentalId() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Việc này không được gắn hợp đồng kèm");
        }
    }

    private void requireTaskFacilityAccess(StaffTask task) {
        requireTaskAssignee(task);
        if (task.getRentalId() != null) {
            requireAccess(facilityIdOf(rentalOf(task.getRentalId())));
            return;
        }
        if (task.getTicketId() != null) {
            SupportTicket ticket = tickets.findById(task.getTicketId())
                    .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
            requireAccess(ticket.getFacilityId());
            return;
        }
        User staff = users.findById(task.getAssignedStaffId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.USER_NOT_FOUND));
        requireAccess(staff.getFacilityId());
    }

    private void requireTaskAssignee(StaffTask task) {
        UserPrincipal principal = SecurityUtils.getCurrentUserPrincipal()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (principal.getRole() == UserRole.FACILITY_STAFF
                && !Objects.equals(principal.getId(), task.getAssignedStaffId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Bạn chỉ được xử lý công việc được phân công cho mình");
        }
    }

    private void validateAssignableTaskType(TaskType taskType, Rental rental) {
        RentalStatus status = rental.getStatus();
        boolean allowed = switch (taskType) {
            case HANDOVER -> status == RentalStatus.RESERVED;
            case RETURN_INSPECTION -> status == RentalStatus.ACTIVE
                    || status == RentalStatus.OVERDUE
                    || status == RentalStatus.RETURN_REQUESTED;
            case UNIT_INSPECTION -> status == RentalStatus.RETURNED
                    || unit(rental.getUnitId()).getStatus() == StorageUnitStatus.INSPECTION;
            case SUPPORT -> false;
        };
        if (!allowed) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Loại công việc không phù hợp với trạng thái hợp đồng");
        }
    }

    private void syncTicketOnStart(StaffTask task) {
        if (task.getTaskType() != TaskType.SUPPORT || task.getTicketId() == null) {
            return;
        }
        SupportTicket ticket = tickets.findById(task.getTicketId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        if (ticket.getStatus() == SupportTicket.Status.OPEN) {
            if (ticket.getAssignedStaffId() == null) {
                ticket.assign(task.getAssignedStaffId());
            }
            if (!ticket.start()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "Không thể chuyển ticket sang trạng thái đang xử lý");
            }
        }
    }

    private void syncTicketOnComplete(StaffTask task) {
        if (task.getTaskType() != TaskType.SUPPORT || task.getTicketId() == null) {
            return;
        }
        SupportTicket ticket = tickets.findById(task.getTicketId())
                .orElseThrow(() -> new NotFoundException(ErrorCode.NOT_FOUND));
        if (ticket.getStatus() == SupportTicket.Status.RESOLVED
                || ticket.getStatus() == SupportTicket.Status.CLOSED) {
            return;
        }
        if (ticket.getStatus() == SupportTicket.Status.OPEN) {
            if (ticket.getAssignedStaffId() == null) {
                ticket.assign(task.getAssignedStaffId());
            }
            if (!ticket.start()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "Không thể bắt đầu xử lý ticket");
            }
        }
        if (!ticket.resolve(Instant.now())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Không thể hoàn tất ticket ở trạng thái " + ticket.getStatus());
        }
    }

    private RentalSummary summaryOf(List<Rental> rentals) {
        Map<RentalStatus, Long> byStatus = tally(rentals, RentalStatus.class, Rental::getStatus);
        Map<String, Long> byTab = new LinkedHashMap<>();
        for (String tab : TABS) {
            byTab.put(tab, 0L);
        }
        for (Rental rental : rentals) {
            byTab.merge(tabOf(rental), 1L, Long::sum);
        }
        return new RentalSummary(rentals.size(), byStatus, byTab);
    }

    private static String tabOf(Rental rental) {
        LocalDate today = LocalDate.now(BIZ_ZONE);
        return switch (rental.getStatus()) {
            case RESERVED -> "reserved";
            case ACTIVE, RETURN_REQUESTED -> rental.getEndDate().isAfter(today.plusDays(EXPIRING_WINDOW_DAYS))
                    ? "active" : "expiring";
            case OVERDUE -> "overdue";
            case PENDING_PAYMENT, EXPIRED, CANCELLED, RETURNED -> "ended";
        };
    }

    private static boolean matchesRental(Rental rental, String search, Lookup lookup) {
        if (Strings.isBlank(search)) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        StorageUnit unit = lookup.units().get(rental.getUnitId());
        User customer = lookup.users().get(rental.getCustomerId());
        return Strings.containsIgnoreCase("#" + rental.getId(), needle)
                || Strings.containsIgnoreCase(unit == null ? null : unit.getUnitCode(), needle)
                || Strings.containsIgnoreCase(unit == null ? null : unit.getUnitType().getName(), needle)
                || Strings.containsIgnoreCase(customer == null ? null : customer.getFullName(), needle)
                || Strings.containsIgnoreCase(customer == null ? null : customer.getPhone(), needle);
    }

    private static boolean matchesTask(StaffTask task, String search, Lookup lookup) {
        if (Strings.isBlank(search)) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        SupportTicket ticket = task.getTicketId() == null
                ? null : lookup.tickets().get(task.getTicketId());
        Long rentalId = task.getRentalId() != null
                ? task.getRentalId()
                : (ticket == null ? null : ticket.getRentalId());
        Rental rental = rentalId == null ? null : lookup.rentals().get(rentalId);
        StorageUnit unit = rental == null ? null : lookup.units().get(rental.getUnitId());
        return Strings.containsIgnoreCase(String.valueOf(task.getId()), needle)
                || Strings.containsIgnoreCase(unit == null ? null : unit.getUnitCode(), needle)
                || Strings.containsIgnoreCase(ticket == null ? null : ticket.getTitle(), needle);
    }

    private static boolean matchesSlot(StaffTask task, String slot) {
        int hour = task.getScheduledAt().atZone(BIZ_ZONE).getHour();
        return switch (slot) {
            case "morning" -> hour < 12;
            case "afternoon" -> hour >= 12;
            default -> true;
        };
    }

    private static boolean matchesDay(StaffTask task, String day) {
        return switch (day) {
            case "today" -> isToday(task);
            case "upcoming" -> isUpcoming(task);
            case "all" -> true;
            default -> true;
        };
    }

    private static boolean isToday(StaffTask task) {
        return task.getScheduledAt().atZone(BIZ_ZONE).toLocalDate()
                .equals(LocalDate.now(BIZ_ZONE));
    }

    private static boolean isUpcoming(StaffTask task) {
        return task.getScheduledAt().atZone(BIZ_ZONE).toLocalDate()
                .isAfter(LocalDate.now(BIZ_ZONE));
    }

    private static boolean inPriceBand(StorageUnit unit, String priceBand) {
        if (priceBand == null) {
            return true;
        }
        BigDecimal price = unit.getMonthlyPrice();
        return switch (priceBand) {
            case "low" -> price.compareTo(new BigDecimal("600000")) < 0;
            case "mid" -> price.compareTo(new BigDecimal("600000")) >= 0
                    && price.compareTo(new BigDecimal("1500000")) <= 0;
            case "high" -> price.compareTo(new BigDecimal("1500000")) > 0;
            default -> true;
        };
    }

    private static void requirePriceInRange(BigDecimal price, UnitType unitType) {
        if (price.compareTo(unitType.getMinMonthlyPrice()) < 0
                || price.compareTo(unitType.getMaxMonthlyPrice()) > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Giá kho phải nằm trong khoảng giá của loại kho");
        }
    }

    private static boolean matchesText(String primary, String secondary, String search) {
        if (Strings.isBlank(search)) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        return Strings.containsIgnoreCase(primary, needle)
                || Strings.containsIgnoreCase(secondary, needle);
    }

    private static <T, E extends Enum<E>> Map<E, Long> tally(List<T> items, Class<E> type,
                                                             Function<T, E> keyOf) {
        Map<E, Long> counts = new EnumMap<>(type);
        for (E value : type.getEnumConstants()) {
            counts.put(value, 0L);
        }
        for (T item : items) {
            counts.merge(keyOf.apply(item), 1L, Long::sum);
        }
        return counts;
    }

    private static StorageUnitDto toUnitDto(StorageUnit unit) {
        return new StorageUnitDto(unit.getId(), unit.getFacility().getId(),
                unit.getUnitType().getId(), unit.getUnitCode(), unit.getLocationLabel(),
                unit.getMonthlyPrice(), unit.getStatus());
    }

    private StaffTaskDto toTaskDto(StaffTask task, Lookup lookup) {
        SupportTicket ticket = task.getTicketId() == null
                ? null : lookup.tickets().get(task.getTicketId());
        Long rentalId = task.getRentalId() != null
                ? task.getRentalId()
                : (ticket == null ? null : ticket.getRentalId());
        Rental rental = rentalId == null ? null : lookup.rentals().get(rentalId);
        StorageUnit unit = rental == null ? null : lookup.units().get(rental.getUnitId());
        User assigned = lookup.users().get(task.getAssignedStaffId());
        Long facilityId = unit != null
                ? unit.getFacility().getId()
                : (ticket != null ? ticket.getFacilityId() : null);
        String customerName = rental != null
                ? fullNameOf(lookup.users().get(rental.getCustomerId()))
                : (ticket != null ? fullNameOf(lookup.users().get(ticket.getCustomerId())) : null);
        return new StaffTaskDto(task.getId(),
                facilityId, task.getTaskType(),
                task.getStatus(), task.getAssignedStaffId(),
                assigned == null ? null : assigned.getFullName(),
                task.getRentalId(), task.getTicketId(),
                unit == null ? null : unit.getUnitCode(),
                customerName,
                rental == null ? null : lookup.paymentStateOf(rental),
                task.getScheduledAt(), task.getCompletedAt(), task.getNotes());
    }

    private RentalDto toRentalDto(Rental rental, Lookup lookup) {
        StorageUnit unit = lookup.units().get(rental.getUnitId());
        User customer = lookup.users().get(rental.getCustomerId());
        StaffTask openTask = lookup.openHandovers().get(rental.getId());
        return new RentalDto(rental.getId(), unit.getFacility().getId(),
                fullNameOf(customer), customer == null ? null : customer.getPhone(),
                rental.getUnitId(), unit.getUnitCode(), unit.getUnitType().getId(),
                unit.getUnitType().getName(),
                rental.getStartDate(), rental.getEndDate(), rental.getPricePerMonth(),
                rental.getStatus(), lookup.paymentStateOf(rental),
                lookup.remainingAmountOf(rental),
                rental.getAppointmentAt(),
                rental.getCheckedInAt(), rental.getAccessMethod(), rental.getHandoverCondition(),
                rental.getReturnedAt(), rental.getReturnCondition(),
                openTask == null ? null
                        : fullNameOf(lookup.users().get(openTask.getAssignedStaffId())),
                openTask == null ? null : openTask.getId(),
                rental.getDepositAmount(),
                rental.getSettledAt());
    }

    private TicketDto toTicketDto(SupportTicket ticket, Lookup lookup) {
        Rental rental = ticket.getRentalId() == null ? null
                : lookup.rentals().get(ticket.getRentalId());
        StorageUnit unit = rental == null ? null : lookup.units().get(rental.getUnitId());
        return new TicketDto(ticket.getId(), ticket.getFacilityId(),
                fullNameOf(lookup.users().get(ticket.getCustomerId())),
                ticket.getRentalId(), unit == null ? null : unit.getUnitCode(),
                ticket.getCategory(), ticket.getTitle(), ticket.getDescription(),
                ticket.getStatus(), ticket.getCreatedAt(), ticket.getResolvedAt(),
                fullNameOf(lookup.users().get(ticket.getAssignedStaffId())));
    }

    private static String fullNameOf(User user) {
        return user == null ? null : user.getFullName();
    }

    /**
     * Everything the row mappers need, loaded in one pass. Listing N rows costs a
     * fixed handful of queries instead of ~4N.
     */
    private record Lookup(Map<Long, StorageUnit> units, Map<Long, Rental> rentals,
                          Map<Long, User> users, Map<Long, String> paymentStates,
                          Map<Long, BigDecimal> remainingAmounts,
                          Map<Long, StaffTask> openHandovers,
                          Map<Long, SupportTicket> tickets) {

        Long unitTypeIdOf(Rental rental) {
            StorageUnit unit = units.get(rental.getUnitId());
            return unit == null ? null : unit.getUnitType().getId();
        }

        String paymentStateOf(Rental rental) {
            return paymentStates.get(rental.getId());
        }

        BigDecimal remainingAmountOf(Rental rental) {
            return remainingAmounts.getOrDefault(rental.getId(), BigDecimal.ZERO);
        }
    }

    private Lookup lookup(List<Rental> rentalRows, List<StaffTask> taskRows,
                          List<SupportTicket> ticketRows) {
        Set<Long> ticketIds = new LinkedHashSet<>();
        taskRows.stream().map(StaffTask::getTicketId).filter(Objects::nonNull)
                .forEach(ticketIds::add);
        ticketRows.forEach(ticket -> ticketIds.add(ticket.getId()));
        Map<Long, SupportTicket> ticketById = ticketIds.isEmpty() ? new LinkedHashMap<>()
                : new LinkedHashMap<>(index(tickets.findAllById(ticketIds), SupportTicket::getId));
        ticketRows.forEach(ticket -> ticketById.putIfAbsent(ticket.getId(), ticket));

        Set<Long> rentalIds = new LinkedHashSet<>();
        rentalRows.forEach(row -> rentalIds.add(row.getId()));
        taskRows.stream().map(StaffTask::getRentalId).filter(Objects::nonNull)
                .forEach(rentalIds::add);
        ticketById.values().stream().map(SupportTicket::getRentalId).filter(Objects::nonNull)
                .forEach(rentalIds::add);

        Map<Long, Rental> rentalById = rentalIds.isEmpty() ? Map.of()
                : index(rentals.findAllById(rentalIds), Rental::getId);

        Set<Long> unitIds = new LinkedHashSet<>();
        rentalById.values().forEach(rental -> unitIds.add(rental.getUnitId()));
        Map<Long, StorageUnit> unitById = unitIds.isEmpty() ? Map.of()
                : index(units.findAllById(unitIds), StorageUnit::getId);

        Map<Long, StaffTask> openHandovers = new LinkedHashMap<>();
        if (!rentalIds.isEmpty()) {
            for (StaffTask task : staffTasks.findByRentalIdIn(new ArrayList<>(rentalIds))) {
                if (task.getTaskType() == TaskType.HANDOVER
                        && task.getStatus() != TaskStatus.CANCELLED) {
                    openHandovers.putIfAbsent(task.getRentalId(), task);
                }
            }
        }

        // Handover assignees must be collected before the users query, otherwise
        // rentals()/rental() (which pass no task rows) render "Chưa phân công".
        Set<Long> userIds = new LinkedHashSet<>();
        rentalById.values().forEach(rental -> userIds.add(rental.getCustomerId()));
        taskRows.forEach(task -> userIds.add(task.getAssignedStaffId()));
        openHandovers.values().forEach(task -> userIds.add(task.getAssignedStaffId()));
        ticketById.values().forEach(ticket -> {
            userIds.add(ticket.getCustomerId());
            if (ticket.getAssignedStaffId() != null) {
                userIds.add(ticket.getAssignedStaffId());
            }
        });
        Map<Long, User> userById = userIds.isEmpty() ? Map.of()
                : index(users.findAllById(userIds), User::getId);

        BillingSnapshot billing = billingSnapshotOf(rentalIds);
        return new Lookup(unitById, rentalById, userById, billing.paymentStates(),
                billing.remainingAmounts(), openHandovers, ticketById);
    }

    private record BillingSnapshot(Map<Long, String> paymentStates,
                                   Map<Long, BigDecimal> remainingAmounts) {
    }

    private BillingSnapshot billingSnapshotOf(Collection<Long> rentalIds) {
        if (rentalIds.isEmpty()) {
            return new BillingSnapshot(Map.of(), Map.of());
        }
        Instant now = Instant.now();
        Map<Long, String> states = new HashMap<>();
        Map<Long, BigDecimal> remaining = new HashMap<>();
        for (List<Invoice> siblings : invoices.findByRentalIdIn(new ArrayList<>(rentalIds)).stream()
                .collect(Collectors.groupingBy(Invoice::getRentalId)).values()) {
            Long rentalId = siblings.get(0).getRentalId();
            boolean hasPaid = siblings.stream().anyMatch(row -> row.getStatus() == Invoice.Status.PAID);
            List<Invoice> pending = siblings.stream()
                    .filter(row -> row.getStatus() == Invoice.Status.PENDING)
                    .toList();
            if (!pending.isEmpty()) {
                boolean overdue = pending.stream()
                        .anyMatch(row -> row.getDueAt() != null && row.getDueAt().isBefore(now));
                if (overdue) {
                    states.put(rentalId, "OVERDUE");
                } else if (hasPaid) {
                    states.put(rentalId, "PARTIAL");
                } else {
                    states.put(rentalId, "PENDING");
                }
                BigDecimal owed = pending.stream()
                        .filter(row -> row.getType() == Invoice.Type.DEPOSIT
                                || row.getType() == Invoice.Type.RENTAL)
                        .map(Invoice::totalAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                remaining.put(rentalId, owed);
            } else if (hasPaid) {
                states.put(rentalId, "PAID");
                remaining.put(rentalId, BigDecimal.ZERO);
            }
        }
        return new BillingSnapshot(states, remaining);
    }

    private static <T> Map<Long, T> index(Collection<T> rows, Function<T, Long> keyOf) {
        Map<Long, T> byKey = new LinkedHashMap<>();
        for (T row : rows) {
            byKey.put(keyOf.apply(row), row);
        }
        return byKey;
    }
}
