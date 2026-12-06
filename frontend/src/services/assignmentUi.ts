import type { BankAssignmentStatus } from './bloodBankRequestService.ts';

export function assignmentStatusText(status: BankAssignmentStatus): { label: string; detail: string } {
  switch (status) {
    case 'PENDING': return { label: 'Pending', detail: 'The blood bank has not responded yet.' };
    case 'ACCEPTED': return { label: 'Accepted', detail: 'The bank is willing to fulfil this request. No inventory is reserved or deducted.' };
    case 'REJECTED': return { label: 'Rejected', detail: 'The blood bank declined this assignment.' };
    case 'FULFILLED': return { label: 'Fulfilled', detail: 'This request has been marked fulfilled.' };
    case 'CLOSED_CANCELLED': return { label: 'Closed — request cancelled', detail: 'This assignment closed when the hospital cancelled the request.' };
    case 'CLOSED_FULFILLED': return { label: 'Closed — request fulfilled', detail: 'This assignment closed after the request was fulfilled.' };
  }
}

export async function decideAndApply<T>(submit: () => Promise<T>, apply: (saved: T) => void): Promise<T> {
  const saved = await submit();
  apply(saved);
  return saved;
}
