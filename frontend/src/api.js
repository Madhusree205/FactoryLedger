let token = localStorage.getItem('token');

export function setSession(t, user) {
  token = t;
  if (t) { localStorage.setItem('token', t); localStorage.setItem('user', JSON.stringify(user)); }
  else { localStorage.removeItem('token'); localStorage.removeItem('user'); }
}
export function getUser() {
  try { return JSON.parse(localStorage.getItem('user')); } catch { return null; }
}

export class ApiError extends Error {
  constructor(message, status, details) { super(message); this.status = status; this.details = details; }
}
export const uuid = () => (globalThis.crypto?.randomUUID ? crypto.randomUUID()
  : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => { const r = (Math.random() * 16) | 0; return (c === 'x' ? r : (r & 3) | 8).toString(16); }));
export const isOffline = (e) => e instanceof TypeError || e?.message === 'Failed to fetch';

async function request(method, path, body, raw) {
  const res = await fetch('/api' + path, {
    method,
    headers: { ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (res.status === 401 && path !== '/auth/login') {
    setSession(null);
    window.location.href = '/';
    throw new ApiError('Your session has ended. Please sign in again.', 401);
  }
  if (!res.ok) {
    let data = {};
    try { data = await res.json(); } catch { /* not json */ }
    throw new ApiError(data.error || `Request failed (${res.status})`, res.status, data.details);
  }
  if (raw) return res;
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

export const api = {
  get: (p) => request('GET', p),
  post: (p, b) => request('POST', p, b ?? {}),
  put: (p, b) => request('PUT', p, b ?? {}),
  async download(path, filename, open = false) {
    const win = open ? window.open('', '_blank') : null;
    try {
      const res = await request('GET', path, undefined, true);
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      if (win) { win.location.href = url; return; }
      const a = document.createElement('a');
      a.href = url; a.download = filename; document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 5000);
    } catch (e) {
      if (win) win.close();
      throw e;
    }
  },
};

const cacheKey = (key) => `cache:${getUser()?.id ?? 'anon'}:${key}`;

export async function cached(key, loader) {
  try {
    const fresh = await loader();
    localStorage.setItem(cacheKey(key), JSON.stringify(fresh));
    return fresh;
  } catch (e) {
    const old = localStorage.getItem(cacheKey(key));
    if (old && isOffline(e)) return JSON.parse(old);
    throw e;
  }
}

const QKEY = 'pendingOrders';
const rawPending = () => { try { return JSON.parse(localStorage.getItem(QKEY)) || []; } catch { return []; } };
const writePending = (list) => { localStorage.setItem(QKEY, JSON.stringify(list)); window.dispatchEvent(new Event('pending-changed')); };
export const pendingOrders = () => rawPending().filter((o) => o._uid === getUser()?.id);
export const queueOrder = (order) => writePending([...rawPending(), { ...order, _uid: getUser()?.id }]);
const removePending = (uuid) => writePending(rawPending().filter((x) => x.clientUuid !== uuid));

let syncing = false;
export async function syncPending() {
  if (syncing) return 0;
  syncing = true;
  let sent = 0;
  try {
    for (const o of pendingOrders()) {
      try {
        const { _uid, ...body } = o;
        await api.post('/orders', body);
        removePending(o.clientUuid);
        sent++;
      } catch (e) {
        if (isOffline(e)) break;
        if (e.status >= 400 && e.status < 500) {
          removePending(o.clientUuid);
          window.dispatchEvent(new CustomEvent('order-dropped', { detail: e.message }));
        } else break;
      }
    }
  } finally { syncing = false; }
  return sent;
}
