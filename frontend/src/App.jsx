import React, { useEffect, useState } from 'react';
import { NavLink, Navigate, Route, Routes } from 'react-router-dom';
import { getUser, setSession, syncPending } from './api.js';
import { ToastProvider, useToast } from './ui.jsx';
import Login from './pages/Login.jsx';
import Dashboard from './pages/Dashboard.jsx';
import { NewOrder, MyOrders, MySales } from './pages/Salesman.jsx';
import { Orders, Invoices, Payments } from './pages/Sales.jsx';
import { Production, Purchases, Stock } from './pages/Production.jsx';
import Masters from './pages/Masters.jsx';
import Reports from './pages/Reports.jsx';

const NAV = {
  SALESMAN: [['/new-order', 'New order'], ['/my-orders', 'My orders'], ['/my-sales', 'My customers']],
  ADMIN: [['/dashboard', 'Dashboard'], ['/masters', 'Masters'], ['/purchases', 'Purchases'], ['/production', 'Production'],
    ['/stock', 'Stock'], ['/orders', 'Orders'], ['/invoices', 'Invoices'], ['/payments', 'Payments'], ['/reports', 'Reports']],
  PRODUCTION: [['/masters', 'Items and recipes'], ['/purchases', 'Purchases'], ['/production', 'Production'], ['/stock', 'Stock'], ['/reports', 'Reports']],
  ACCOUNTANT: [['/invoices', 'Invoices'], ['/payments', 'Payments'], ['/reports', 'Reports']],
  OWNER: [['/dashboard', 'Dashboard'], ['/stock', 'Stock'], ['/invoices', 'Invoices'], ['/payments', 'Payments'], ['/reports', 'Reports']],
};
const ROLE_LABEL = { SALESMAN: 'Salesman', ADMIN: 'Factory admin', PRODUCTION: 'Production supervisor', ACCOUNTANT: 'Accountant', OWNER: 'Owner' };

function Inner() {
  const [user, setUser] = useState(getUser());
  const toast = useToast();

  // send queued offline orders whenever the phone gets signal back
  useEffect(() => {
    if (user?.role !== 'SALESMAN') return;
    const go = () => syncPending().then((n) => n > 0 && toast(`${n} saved order${n > 1 ? 's' : ''} sent to the factory`));
    const dropped = (e) => toast('An order could not be sent: ' + e.detail, true);
    go();
    window.addEventListener('online', go);
    window.addEventListener('order-dropped', dropped);
    const t = setInterval(go, 30000);
    return () => { window.removeEventListener('online', go); window.removeEventListener('order-dropped', dropped); clearInterval(t); };
  }, [user, toast]);

  if (!user) return <Login onLogin={setUser} />;
  const links = NAV[user.role] || [];
  const home = links[0]?.[0] || '/';
  const logout = () => { setSession(null); setUser(null); };

  const routes = (
    <Routes>
      <Route path="/" element={<Navigate to={home} replace />} />
      <Route path="/dashboard" element={<Dashboard />} />
      <Route path="/new-order" element={<NewOrder />} />
      <Route path="/my-orders" element={<MyOrders />} />
      <Route path="/my-sales" element={<MySales />} />
      <Route path="/orders" element={<Orders />} />
      <Route path="/invoices" element={<Invoices role={user.role} />} />
      <Route path="/payments" element={<Payments role={user.role} />} />
      <Route path="/production" element={<Production role={user.role} />} />
      <Route path="/purchases" element={<Purchases />} />
      <Route path="/stock" element={<Stock />} />
      <Route path="/masters" element={<Masters role={user.role} />} />
      <Route path="/reports" element={<Reports role={user.role} />} />
      <Route path="*" element={<Navigate to={home} replace />} />
    </Routes>
  );

  if (user.role === 'SALESMAN') {
    return (
      <div className="phone">
        <div className="phone-top">
          <strong>{user.fullName}</strong>
          <button className="quiet" onClick={logout}>Sign out</button>
        </div>
        {routes}
        <nav className="tabs-bottom" aria-label="Main">
          <div className="inner">{links.map(([to, label]) => <NavLink key={to} to={to}>{label}</NavLink>)}</div>
        </nav>
      </div>
    );
  }

  return (
    <div className="shell">
      <nav className="nav" aria-label="Main">
        <div className="brand">
          <div className="brand-icon">FL</div>
          <div className="brand-text">FactoryLedger<small>Order to accounts</small></div>
        </div>
        <div className="nav-links">
          {links.map(([to, label]) => <NavLink key={to} to={to}>{label}</NavLink>)}
        </div>
        <div className="who">
          {user.fullName}<br />{ROLE_LABEL[user.role]}<br />
          <button className="quiet" onClick={logout}>Sign out</button>
        </div>
      </nav>
      <main className="main">{routes}</main>
    </div>
  );
}

export default function App() {
  return <ToastProvider><Inner /></ToastProvider>;
}
