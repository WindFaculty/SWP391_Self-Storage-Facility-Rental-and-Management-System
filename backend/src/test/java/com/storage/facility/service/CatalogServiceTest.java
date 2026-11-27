package com.storage.facility.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.storage.facility.dto.CatalogDtos.AvailabilityResponse;
import com.storage.facility.repository.FacilityRepository;
import com.storage.facility.repository.StorageUnitRepository;
import com.storage.facility.repository.UnitTypeRepository;
import com.storage.payment.entity.BusinessPolicy;
import com.storage.payment.repository.BusinessPolicyRepository;
import com.storage.rental.repository.RentalRepository;
import com.storage.rental.service.RentalService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    @Mock
    private UnitTypeRepository unitTypes;

    @Mock
    private FacilityRepository facilities;

    @Mock
    private StorageUnitRepository units;

    @Mock
    private RentalRepository rentals;

    @Mock
    private BusinessPolicyRepository policies;

    @Mock
    private RentalService rentalService;

    private CatalogService catalogService;

    @BeforeEach
    void setUp() {
        catalogService = new CatalogService(unitTypes, facilities, units, rentals, policies, rentalService);
    }

    @Test
    void availabilityIncludesDepositPercentFromBusinessPolicy() {
        LocalDate start = LocalDate.of(2026, 11, 27);
        LocalDate end = LocalDate.of(2026, 12, 27);

        BusinessPolicy policy = BusinessPolicy.initial();
        policy.update(new BigDecimal("15.00"), 7, BigDecimal.ZERO, 7, 3,
                new BigDecimal("50000.00"), new BigDecimal("10.00"), 1L);
        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.of(policy));

        StorageUnitRepository.UnitTypeAvailability availRow = mock(StorageUnitRepository.UnitTypeAvailability.class);
        when(availRow.getUnitTypeId()).thenReturn(3L);
        when(availRow.getAvailableCount()).thenReturn(2L);
        when(availRow.getMinMonthlyPrice()).thenReturn(new BigDecimal("2500000.00"));
        when(units.countAvailableByFacility(eq(2L), isNull(), eq(start), eq(end), anyList()))
                .thenReturn(List.of(availRow));

        StorageUnitRepository.UnitTotalCount totalRow = mock(StorageUnitRepository.UnitTotalCount.class);
        when(totalRow.getUnitTypeId()).thenReturn(3L);
        when(totalRow.getTotalCount()).thenReturn(2L);
        when(units.countTotalByFacility(eq(2L), isNull())).thenReturn(List.of(totalRow));

        List<AvailabilityResponse> result = catalogService.availability(2L, start, end);

        assertEquals(1, result.size());
        AvailabilityResponse row = result.get(0);
        assertEquals(2L, row.facilityId());
        assertEquals(3L, row.unitTypeId());
        assertEquals(2, row.availableCount());
        assertEquals(new BigDecimal("2500000.00"), row.monthlyPrice());
        assertEquals(new BigDecimal("15.00"), row.depositPercent());
    }

    @Test
    void availabilityReturnsNullDepositPercentWhenPolicyIsMissing() {
        LocalDate start = LocalDate.of(2026, 11, 27);
        LocalDate end = LocalDate.of(2026, 12, 27);

        when(policies.findById(BusinessPolicy.ID)).thenReturn(Optional.empty());
        when(units.countAvailableByFacility(eq(2L), isNull(), eq(start), eq(end), anyList()))
                .thenReturn(List.of());

        StorageUnitRepository.UnitTotalCount totalRow = mock(StorageUnitRepository.UnitTotalCount.class);
        when(totalRow.getUnitTypeId()).thenReturn(3L);
        when(totalRow.getTotalCount()).thenReturn(1L);
        when(units.countTotalByFacility(eq(2L), isNull())).thenReturn(List.of(totalRow));

        List<AvailabilityResponse> result = catalogService.availability(2L, start, end);

        assertEquals(1, result.size());
        assertNull(result.get(0).depositPercent());
    }
}
