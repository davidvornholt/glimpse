import { describe, expect, it } from 'bun:test';
import { newDeviceId } from './tokens.ts';

const sixteenBase64url = /^[A-Za-z0-9_-]{16}$/u;

describe('newDeviceId', () => {
  // One random id in 64 would start with `-`, so among this many, about 150
  // would without the redraw.
  it('never starts with a hyphen, which a command line reads as options', () => {
    const ids = Array.from({ length: 10_000 }, () => newDeviceId());
    expect(ids.filter((id) => id.startsWith('-'))).toEqual([]);
    expect(ids.every((id) => sixteenBase64url.test(id))).toBe(true);
  });
});
