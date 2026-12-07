import test from 'node:test';
import assert from 'node:assert/strict';
import type { BackendDonorProfile, BackendDonorRequest } from '../src/services/donorService.ts';
import { canAcceptDonorRequest, donorVerificationMessage, isDonorRequestActive } from '../src/services/donorMapping.ts';

const profile = (availability: BackendDonorProfile['availability'], donationIntervalPassed: boolean, verificationStatus: BackendDonorProfile['verificationStatus'] = 'APPROVED') => ({
  id: 'profile-id', name: 'Donor', email: 'donor@example.test', phone: '', bloodGroup: 'O_NEGATIVE',
  dateOfBirth: '1990-01-01', age: 36, city: 'Pune', address: null, availability, donationDates: [],
  lastDonationDate: null, nextEligibleDate: '2026-12-01', donationIntervalPassed, verified: false, verificationStatus, rejectionReason: verificationStatus === 'REJECTED' ? 'Correct profile details' : null,
} satisfies BackendDonorProfile);

const request = (requestStatus: BackendDonorRequest['requestStatus']): BackendDonorRequest => ({
  id: 'contact-id', requestCode: 'REQ-1234', group: 'O_NEGATIVE', component: 'RBC', units: 1,
  urgency: 'ROUTINE', hospital: 'Hospital', city: 'Pune', status: 'PENDING', requestStatus,
  createdAt: '2026-11-27T10:00:00Z', respondedAt: null,
});

test('closed parent requests are inactive and cannot be accepted', () => {
  const closed = request('CANCELLED');
  assert.equal(isDonorRequestActive(closed), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true), closed), false);
});

test('acceptance requires approved profile, available status, and passed donation interval', () => {
  const active = request('CREATED');
  assert.equal(isDonorRequestActive(active), true);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true), active), true);
  assert.equal(canAcceptDonorRequest(profile('UNAVAILABLE', true), active), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', false), active), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true, 'PENDING'), active), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true, 'REJECTED'), active), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true, 'APPROVED'), active), true);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true, 'PENDING'), active), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true, 'REJECTED'), active), false);
  assert.equal(canAcceptDonorRequest(profile('AVAILABLE', true, 'APPROVED'), active), true);
  assert.equal(canAcceptDonorRequest(null, active), false);
});

test('donor verification messages explain review state and rejection correction', () => {
  assert.match(donorVerificationMessage({verificationStatus:'PENDING', rejectionReason:null}), /administrator must review/);
  assert.match(donorVerificationMessage({verificationStatus:'REJECTED', rejectionReason:'Missing document'}), /Missing document.*resubmit/);
  assert.match(donorVerificationMessage({verificationStatus:'APPROVED', rejectionReason:null}), /Medical fitness is assessed separately/);
});
