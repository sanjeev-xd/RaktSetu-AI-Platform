import type { BankRequestAssignment, BloodBankReleaseResponse } from './bloodBankRequestService.ts';

export function mockWorkflowEnabled(useMocks: boolean): boolean {
  return useMocks;
}

export function reconcileAssignmentsAfterConfirmedRelease(
  rows: BankRequestAssignment[],
  release: BloodBankReleaseResponse,
): BankRequestAssignment[] {
  return rows.map(row => {
    if (row.requestCode !== release.requestCode) return row;
    if (row.assignmentId === release.assignmentId) {
      return { ...row, status: 'FULFILLED', fulfilledAt: release.releasedAt };
    }
    if (row.status === 'PENDING' || row.status === 'ACCEPTED') {
      return { ...row, status: 'CLOSED_FULFILLED', closedAt: release.releasedAt };
    }
    return row;
  });
}
