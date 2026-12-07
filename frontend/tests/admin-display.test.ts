import test from 'node:test';
import assert from 'node:assert/strict';
import { bloodGroupLabel, normalizeCityInput } from '../src/utils/adminDisplay.ts';

test('analytics blood-group labels are human-readable and unknown values remain visible', () => {
  assert.equal(bloodGroupLabel('O_POSITIVE'), 'O+');
  assert.equal(bloodGroupLabel('AB_NEGATIVE'), 'AB-');
  assert.equal(bloodGroupLabel('UNKNOWN_GROUP'), 'UNKNOWN_GROUP');
});

test('public city lookup trims surrounding whitespace without rewriting internal spaces', () => {
  assert.equal(normalizeCityInput('  Pune  '), 'Pune');
  assert.equal(normalizeCityInput('New  Delhi'), 'New  Delhi');
  assert.equal(normalizeCityInput('   '), '');
});
