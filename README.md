export const env = {
  // ...ของเดิมทั้งหมด...

  // Dev-only escape hatch. Hard-locked to non-production.
  devBypassAuth:
    process.env.DEV_BYPASS_AUTH === 'true' && process.env.NODE_ENV !== 'production',
  devFakeUid: process.env.DEV_FAKE_UID || 'dev-tester-001',
};

