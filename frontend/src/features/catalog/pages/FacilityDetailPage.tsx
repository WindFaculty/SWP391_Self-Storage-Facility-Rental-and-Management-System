import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { ArrowLeft, MapPin, Phone } from 'lucide-react';
import { ApiError } from '../../../api/client';
import { Button } from '../../../components/ui/Button';
import { EmptyState } from '../../../components/ui/EmptyState';
import { ErrorState } from '../../../components/ui/ErrorState';
import { LoadingSpinner } from '../../../components/ui/LoadingSpinner';
import { StatusLabel } from '../../../components/ui/StatusLabel';
import { ImageGallery } from '../../../components/media/ImageGallery';
import { FacilityUnitGallery } from '../components/FacilityUnitGallery';
import { formatDate } from '../../../lib/format';
import { UnitTypeCard } from '../components/UnitTypeCard';
import { useAvailability, useFacility, useFacilityUnitTypes } from '../hooks/useCatalog';
import { buildRentalRange, isValidIsoDate, todayIso } from '../lib/rentalRange';
import type { FacilityUnitTypeAvailability } from '../types';

export const FacilityDetailPage = () => {
  const { facilityId = '' } = useParams();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();

  const startParam = searchParams.get('start') ?? '';
  const startDate = isValidIsoDate(startParam) ? startParam : todayIso();
  const monthsParam = Number(searchParams.get('months') ?? '1');
  const months = Number.isFinite(monthsParam) && monthsParam > 0 ? monthsParam : 1;
  const range = buildRentalRange(startDate, months);

  const facilityQuery = useFacility(facilityId);
  const unitTypesQuery = useFacilityUnitTypes(facilityId);
  const availabilityQuery = useAvailability({ ...range, facilityId });

  const availabilityByType = new Map<string, FacilityUnitTypeAvailability>();
  for (const row of availabilityQuery.data ?? []) {
    if (String(row.facilityId) === String(facilityId)) {
      availabilityByType.set(String(row.unitTypeId), row);
    }
  }

  const backLink = `/facilities?start=${range.startDate}&months=${months}`;
  const facility = facilityQuery.data;
  const notFound = facilityQuery.error instanceof ApiError && facilityQuery.error.status === 404;

  if (facilityQuery.isPending) {
    return (
      <div className="page-container px-4 py-16 sm:px-6 lg:px-10">
        <LoadingSpinner text="Đang tải thông tin cơ sở…" />
      </div>
    );
  }

  if (notFound) {
    return (
      <div className="page-container px-4 py-16 sm:px-6 lg:px-10">
        <EmptyState
          title="Không tìm thấy cơ sở"
          description="Cơ sở có thể đã ngừng hoạt động hoặc đường dẫn không đúng."
          action={<Button onClick={() => navigate(backLink)}>Về danh sách cơ sở</Button>}
        />
      </div>
    );
  }

  if (facilityQuery.isError || !facility) {
    return (
      <div className="page-container px-4 py-16 sm:px-6 lg:px-10">
        <ErrorState
          title="Không tải được thông tin cơ sở"
          onRetry={() => facilityQuery.refetch()}
        />
      </div>
    );
  }

  return (
    <div className="page-container px-4 py-10 sm:px-6 lg:px-10">
      <Link
        to={backLink}
        className="inline-flex items-center gap-2 text-label text-text-muted transition-colors hover:text-primary"
      >
        <ArrowLeft className="size-4" aria-hidden="true" />
        Tìm kho & Cơ sở
      </Link>

      <header className="mt-6 grid grid-cols-1 gap-6 border-b border-border-hairline pb-8 lg:grid-cols-[minmax(0,1fr)_360px] lg:items-center">
        <div className="flex flex-col gap-4">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <h1 className="text-page-title text-text-main">{facility.name}</h1>
            <StatusLabel
              label={facility.status === 'ACTIVE' ? 'Đang hoạt động' : 'Tạm dừng'}
              tone={facility.status === 'ACTIVE' ? 'success' : 'neutral'}
            />
          </div>

          <div className="flex flex-wrap items-center gap-x-6 gap-y-2 text-table text-text-muted">
            {facility.address ? (
              <span className="flex items-center gap-2">
                <MapPin className="size-4 shrink-0" aria-hidden="true" />
                {facility.address}
              </span>
            ) : null}
            {facility.phone ? (
              <span className="flex items-center gap-2">
                <Phone className="size-4 shrink-0" aria-hidden="true" />
                {facility.phone}
              </span>
            ) : null}
          </div>

          {facility.description ? (
            <p className="max-w-3xl text-body text-text-muted">{facility.description}</p>
          ) : null}

          <p className="text-table text-text-muted">
            Tồn kho cho kỳ <strong className="text-text-main">{formatDate(range.startDate)}</strong>{' '}
            – <strong className="text-text-main">{formatDate(range.endDate)}</strong> (không gồm ngày
            kết thúc).{' '}
            <Link to={backLink} className="text-primary hover:underline">
              Đổi ngày
            </Link>
          </p>
        </div>

        <ImageGallery images={facility.images} imageUrl={facility.imageUrl} title={facility.name} />
      </header>

      <section className="py-10">
        {availabilityQuery.isError ? (
          <div className="mb-6 flex items-center justify-between gap-4 rounded-md border border-warning-bg bg-warning-bg/60 px-4 py-3">
            <p className="text-table text-warning">
              Không tải được tồn kho theo ngày cho cơ sở này.
            </p>
            <Button variant="outline" size="sm" onClick={() => availabilityQuery.refetch()}>
              Thử lại
            </Button>
          </div>
        ) : null}

        {unitTypesQuery.isPending ? (
          <LoadingSpinner text="Đang tải loại kho tại cơ sở…" />
        ) : unitTypesQuery.isError ? (
          <ErrorState
            title="Không tải được loại kho tại cơ sở"
            onRetry={() => unitTypesQuery.refetch()}
          />
        ) : (unitTypesQuery.data ?? []).length === 0 ? (
          <EmptyState
            title="Cơ sở chưa có loại kho nào"
            description="Vui lòng chọn cơ sở khác hoặc quay lại sau."
          />
        ) : (
          <div className="grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-3">
            {(unitTypesQuery.data ?? []).map((unitType) => {
              const availability = availabilityByType.get(String(unitType.id));
              return (
                <UnitTypeCard
                  key={unitType.id}
                  unitType={unitType}
                  availableCount={
                    availabilityQuery.isSuccess ? (availability?.availableCount ?? 0) : undefined
                  }
                  monthlyPrice={
                    availabilityQuery.isSuccess ? availability?.monthlyPrice : undefined
                  }
                  onSelect={() =>
                    navigate(
                      `/reservation/new?facilityId=${facilityId}&unitTypeId=${unitType.id}&start=${range.startDate}&months=${months}`,
                    )
                  }
                />
              );
            })}
          </div>
        )}
      </section>
      {facility.status === 'ACTIVE' && <FacilityUnitGallery key={facilityId} facilityId={facilityId} unitTypes={unitTypesQuery.data ?? []} />}
    </div>
  );
};
