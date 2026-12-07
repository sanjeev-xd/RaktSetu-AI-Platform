const bloodGroupLabels: Record<string, string> = {
  O_POSITIVE: 'O+', O_NEGATIVE: 'O-',
  A_POSITIVE: 'A+', A_NEGATIVE: 'A-',
  B_POSITIVE: 'B+', B_NEGATIVE: 'B-',
  AB_POSITIVE: 'AB+', AB_NEGATIVE: 'AB-',
};

export function bloodGroupLabel(value: string): string {
  return bloodGroupLabels[value] ?? value;
}

export function normalizeCityInput(value: string): string {
  return value.trim();
}
