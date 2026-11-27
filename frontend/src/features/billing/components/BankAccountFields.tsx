import { Input } from '../../../components/ui/Input';
import { Select, type SelectOption } from '../../../components/ui/Select';

export interface BankAccountDraft {
  bankName: string;
  bankAccountNo: string;
  bankAccountHolder: string;
}

const VIETNAM_BANKS: string[] = [
  'Vietcombank',
  'VietinBank',
  'BIDV',
  'Agribank',
  'Techcombank',
  'MB Bank',
  'ACB',
  'VPBank',
  'Sacombank',
  'TPBank',
  'HDBank',
  'VIB',
  'SHB',
  'MSB',
  'OCB',
  'SeABank',
  'Eximbank',
  'LPBank',
  'Nam A Bank',
  'Cake by VPBank',
];

const OTHER_BANK_VALUE = '__OTHER__';

const BANK_OPTIONS: SelectOption[] = [
  { value: '', label: '-- Chọn ngân hàng --' },
  ...VIETNAM_BANKS.map((bank) => ({ value: bank, label: bank })),
  { value: OTHER_BANK_VALUE, label: 'Ngân hàng khác (nhập tay)' },
];

interface BankAccountFieldsProps {
  value: BankAccountDraft;
  onChange: (next: BankAccountDraft) => void;
  required?: boolean;
  disabled?: boolean;
}

export const BankAccountFields = ({
  value,
  onChange,
  required = false,
  disabled = false,
}: BankAccountFieldsProps) => {
  const isPreset = value.bankName === '' || VIETNAM_BANKS.includes(value.bankName);
  const selectValue = isPreset ? value.bankName : OTHER_BANK_VALUE;

  return (
    <div className="flex flex-col gap-3 rounded-lg border border-border-hairline bg-surface-muted/40 p-4">
      <div>
        <p className="text-body-medium text-text-main">
          Tài khoản ngân hàng nhận tiền hoàn trả{required ? ' *' : ''}
        </p>
        <p className="mt-0.5 text-badge text-text-muted">
          Quản lý kho sẽ chuyển khoản hoàn trả về tài khoản này và đính kèm ảnh hóa đơn chuyển tiền.
        </p>
      </div>

      <Select
        label="Tên ngân hàng"
        options={BANK_OPTIONS}
        value={selectValue}
        disabled={disabled}
        onChange={(event) => {
          const selected = event.target.value;
          onChange({
            ...value,
            bankName: selected === OTHER_BANK_VALUE ? ' ' : selected,
          });
        }}
      />

      {!isPreset ? (
        <Input
          label="Nhập tên ngân hàng khác"
          placeholder="Ví dụ: Bac A Bank, VietABank, Timo..."
          value={value.bankName.trimStart()}
          disabled={disabled}
          onChange={(event) => onChange({ ...value, bankName: event.target.value })}
        />
      ) : null}

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <Input
          label="Số tài khoản"
          placeholder="Nhập số tài khoản nhận tiền"
          value={value.bankAccountNo}
          disabled={disabled}
          onChange={(event) => onChange({ ...value, bankAccountNo: event.target.value })}
        />
        <Input
          label="Tên chủ tài khoản"
          placeholder="NGUYEN VAN A"
          value={value.bankAccountHolder}
          disabled={disabled}
          onChange={(event) =>
            onChange({ ...value, bankAccountHolder: event.target.value.toUpperCase() })
          }
        />
      </div>
    </div>
  );
};
