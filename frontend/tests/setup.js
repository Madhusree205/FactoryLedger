import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach, beforeEach, vi } from 'vitest';

export const API_BASE = process.env.API_BASE || 'http://localhost:8082';
const realFetch = globalThis.fetch;
// the app calls relative /api URLs; point them at the running backend
globalThis.__fetch = (url, opts) => realFetch(typeof url === 'string' && url.startsWith('/') ? API_BASE + url : url, opts);
globalThis.fetch = (...a) => globalThis.__fetch(...a);

beforeEach(() => {
  localStorage.clear();
  window.open = vi.fn(() => ({ location: { href: '' }, close: vi.fn() }));
  URL.createObjectURL = vi.fn(() => 'blob:test');
  URL.revokeObjectURL = vi.fn();
  window.scrollTo = vi.fn();
});
afterEach(() => cleanup());
