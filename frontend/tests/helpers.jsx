import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from '../src/App.jsx';
import { API_BASE } from './setup.js';

export const user = () => userEvent.setup({ delay: null });

/** Direct API call for test set-up and for checking what the screens did. */
export async function api(method, path, token, body) {
  const res = await fetch(`${API_BASE}/api${path}`, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text();
  return { status: res.status, data: text ? JSON.parse(text) : null };
}
export const tokenFor = async (u, p) => (await api('POST', '/auth/login', null, { username: u, password: p })).data.token;
export const resetDb = async () => api('POST', '/admin/reset', await tokenFor('admin', 'admin123'));

const PASSWORDS = { admin: 'admin123', salesA: 'sales123', salesB: 'sales123', prod: 'prod123', accountant: 'acc123', owner: 'owner123' };

/** Opens the app and signs in through the real login form. */
export async function openAs(username, route = '/') {
  cleanup(); localStorage.clear();            // a fresh phone/browser for every sign-in, like closing the app
  const u = user();
  render(<MemoryRouter initialEntries={[route]}><App /></MemoryRouter>);
  await u.type(await screen.findByLabelText('Username'), username);
  await u.type(screen.getByLabelText('Password'), PASSWORD(username));
  await u.click(screen.getByRole('button', { name: 'Sign in' }));
  await waitFor(() => expect(screen.queryByLabelText('Username')).not.toBeInTheDocument(), { timeout: 8000 });   // the login form is gone once the session starts
  return u;
}
const PASSWORD = (n) => PASSWORDS[n];
export const nav = async (u, name) => u.click(await screen.findByRole('link', { name }));
export const toastText = (re) => screen.findByText(re, {}, { timeout: 8000 });
/** Waits for an option to be loaded from the server, then picks it. */
export async function choose(u, select, text) {
  const option = await within(select).findByRole('option', { name: text }, { timeout: 8000 });
  await u.selectOptions(select, option);
}
/** The table row containing the text (ignores matches elsewhere, e.g. inside a dropdown). */
export const rowOf = (text) => waitFor(() => {
  const el = screen.queryAllByText(text).find((e) => e.closest('tr'));
  if (!el) throw new Error('No table row contains: ' + text);
  return el.closest('tr');
}, { timeout: 8000 });
export { screen, waitFor, within };
