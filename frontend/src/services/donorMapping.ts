import type { BackendDonorProfile, BackendDonorRequest } from './donorService';

const GROUPS: Record<string, string> = {
  O_POSITIVE: 'O+', O_NEGATIVE: 'O-', A_POSITIVE: 'A+', A_NEGATIVE: 'A-',
  B_POSITIVE: 'B+', B_NEGATIVE: 'B-', AB_POSITIVE: 'AB+', AB_NEGATIVE: 'AB-',
};

export function donorGroupLabel(group: string): string {
  return GROUPS[group] ?? group;
}

export function donorRequestLabel(status: string): string {
  return ({ PENDING: 'Pending', ACCEPTED: 'Accepted', REJECTED: 'Declined', COMPLETED: 'Completed' } as Record<string, string>)[status] ?? status;
}

export function donorVerificationMessage(profile: Pick<BackendDonorProfile, 'verificationStatus' | 'rejectionReason'>): string {
  if (profile.verificationStatus === 'REJECTED') return `Review reason: ${profile.rejectionReason || 'Please review and correct your profile details.'} Update your profile to resubmit it for review.`;
  if (profile.verificationStatus === 'PENDING') return 'An administrator must review your profile before you can receive or accept new donation invitations.';
  return 'Profile review is complete. Medical fitness is assessed separately by qualified professionals.';
}

export function isDonorRequestActive(request: BackendDonorRequest): boolean {
  return request.requestStatus === 'CREATED';
}

export function canAcceptDonorRequest(profile: BackendDonorProfile | null, request: BackendDonorRequest): boolean {
  return isDonorRequestActive(request)
    && profile?.verificationStatus === 'APPROVED'
    && profile.availability === 'AVAILABLE'
    && profile.donationIntervalPassed;
}
