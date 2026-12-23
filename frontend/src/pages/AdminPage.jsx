import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { useToast } from '../toast';
import { fmt } from '../components/AuctionCard';

const TABS = ['stats', 'activity', 'users', 'auctions', 'reports', 'feedback', 'announcement', 'platform'];

export default function AdminPage() {
  const notify = useToast();
  const [tab, setTab] = useState('stats');
  const [stats, setStats] = useState(null);
  const [activity, setActivity] = useState([]);
  const [users, setUsers] = useState([]);
  const [auctions, setAuctions] = useState([]);
  const [platform, setPlatform] = useState(null);
  const [reports, setReports] = useState([]);
  const [feedback, setFeedback] = useState([]);
  const [announcementText, setAnnouncementText] = useState('');

  const load = useCallback(() => {
    if (tab === 'stats') api.adminStats().then(setStats).catch((e) => notify(e.message, 'error'));
    if (tab === 'activity') api.adminActivity().then(setActivity).catch((e) => notify(e.message, 'error'));
    if (tab === 'users') api.adminUsers().then(setUsers).catch((e) => notify(e.message, 'error'));
    if (tab === 'auctions') api.adminAuctions().then(setAuctions).catch((e) => notify(e.message, 'error'));
    if (tab === 'platform') api.adminPlatform().then(setPlatform).catch((e) => notify(e.message, 'error'));
    if (tab === 'reports') api.adminReports().then(setReports).catch((e) => notify(e.message, 'error'));
    if (tab === 'feedback') api.adminFeedback().then(setFeedback).catch((e) => notify(e.message, 'error'));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, notify]);

  useEffect(load, [load]);

  const publishAnnouncement = async () => {
    if (!announcementText.trim()) return;
    try {
      await api.adminSetAnnouncement(announcementText.trim());
      setAnnouncementText('');
      notify('Announcement published', 'success');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const clearAnnouncement = async () => {
    try {
      await api.adminClearAnnouncement();
      notify('Announcement cleared', 'info');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const clearFeedback = async () => {
    try {
      await api.adminClearFeedback();
      setFeedback([]);
      notify('Feedback cleared', 'info');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const updateUser = async (id, payload, successMsg) => {
    try {
      await api.adminUpdateUser(id, payload);
      notify(successMsg, 'success');
      load();
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const cancelAuction = async (id) => {
    try {
      await api.adminCancel(id);
      notify('Auction cancelled', 'success');
      load();
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const refundAuction = async (id) => {
    try {
      await api.adminRefund(id);
      notify('Payment refunded', 'success');
      load();
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  return (
    <main className="detail">
      <h2>Admin console</h2>
      <div className="tabs">
        {TABS.map((t) => (
          <button key={t} className={`chip ${tab === t ? 'chip-active' : ''}`} onClick={() => setTab(t)}>{t}</button>
        ))}
      </div>

      {tab === 'stats' && stats && (
        <div className="stats-grid">
          <div className="stat-card"><p className="muted">Registered users</p><p className="stat-num">{stats.users}</p></div>
          <div className="stat-card"><p className="muted">Live auctions</p><p className="stat-num">{stats.activeAuctions}</p></div>
          <div className="stat-card"><p className="muted">Scheduled</p><p className="stat-num">{stats.scheduledAuctions}</p></div>
          <div className="stat-card"><p className="muted">Finished auctions</p><p className="stat-num">{stats.endedAuctions}</p></div>
          <div className="stat-card"><p className="muted">Total bids</p><p className="stat-num">{stats.totalBids}</p></div>
          <div className="stat-card"><p className="muted">Gross merchandise value</p><p className="stat-num">{fmt(stats.grossMerchandiseValueCents)}</p></div>
          <div className="stat-card"><p className="muted">Platform revenue (5%)</p><p className="stat-num">{fmt(stats.platformRevenueCents)}</p></div>
        </div>
      )}

      {tab === 'activity' && (
        <ul className="bids">
          {activity.map((a, i) => (
            <li key={i}>
              <span className="badge badge-ended">{a.type}</span>
              <span>{a.text}</span>
              <span className="muted">{new Date(a.at).toLocaleString()}</span>
            </li>
          ))}
          {activity.length === 0 && <li className="muted">No activity recorded yet.</li>}
        </ul>
      )}

      {tab === 'users' && (
        <table className="admin-table">
          <thead>
            <tr><th></th><th>Name</th><th>Email</th><th>Role</th><th>Balance</th><th>Status</th><th>Actions</th></tr>
          </thead>
          <tbody>
            {users.map((u) => (
              <tr key={u.id}>
                <td>{u.avatarEmoji}</td>
                <td><Link className="seller-link" to={`/user/${u.id}`}>{u.name}</Link></td>
                <td className="muted">{u.email}</td>
                <td>{u.role}</td>
                <td>{fmt(u.balanceCents)}</td>
                <td>{u.banned ? <span className="badge badge-ended">BANNED</span> : <span className="badge badge-live">ACTIVE</span>}</td>
                <td className="actions">
                  <button className="ghost small" onClick={() => updateUser(u.id, { banned: !u.banned }, u.banned ? 'User unbanned' : 'User banned')}>
                    {u.banned ? 'Unban' : 'Ban'}
                  </button>
                  {u.role === 'BUYER' && (
                    <button className="ghost small" onClick={() => updateUser(u.id, { role: 'SELLER' }, 'Promoted to seller')}>Make seller</button>
                  )}
                  {u.role === 'SELLER' && (
                    <button className="ghost small" onClick={() => updateUser(u.id, { role: 'BUYER' }, 'Demoted to buyer')}>Make buyer</button>
                  )}
                  {u.role !== 'ADMIN' && (
                    <button className="ghost small" onClick={() => updateUser(u.id, { role: 'ADMIN' }, 'Promoted to admin')}>Make admin</button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {tab === 'auctions' && (
        <table className="admin-table">
          <thead>
            <tr><th>Title</th><th>Seller</th><th>Status</th><th>Current bid</th><th>Bids</th><th>Actions</th></tr>
          </thead>
          <tbody>
            {auctions.map((a) => (
              <tr key={a.id}>
                <td><Link className="seller-link" to={`/auction/${a.id}`}>{a.title}</Link></td>
                <td>{a.sellerName}</td>
                <td>{a.status}{a.paid ? ' · PAID' : ''}</td>
                <td>{fmt(a.currentBidCents)}</td>
                <td>{a.bidCount}</td>
                <td className="actions">
                  {a.status === 'ACTIVE' && (
                    <button className="ghost small" onClick={() => cancelAuction(a.id)}>Cancel</button>
                  )}
                  {a.paid && (
                    <button className="ghost small" onClick={() => refundAuction(a.id)}>Refund</button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {tab === 'reports' && (
        <ul className="bids">
          {reports.map((r) => (
            <li key={r.id}>
              <span><strong>{r.reporterName}</strong> reported "{r.auctionTitle}": {r.reason}</span>
              <span className="muted">{new Date(r.at).toLocaleString()}</span>
            </li>
          ))}
          {reports.length === 0 && <li className="muted">No reports — the community is behaving.</li>}
        </ul>
      )}

      {tab === 'feedback' && (
        <>
          <button className="ghost small" onClick={clearFeedback} style={{ marginBottom: '0.6rem' }}>Clear all feedback</button>
          <ul className="bids">
            {feedback.map((f, i) => (
              <li key={i}>
                <span><strong>{f.name}</strong>: {f.text}</span>
                <span className="muted">{new Date(f.at).toLocaleString()}</span>
              </li>
            ))}
            {feedback.length === 0 && <li className="muted">No feedback yet.</li>}
          </ul>
        </>
      )}

      {tab === 'announcement' && (
        <div className="auth-card">
          <h3>Site announcement banner</h3>
          <textarea
            rows={2}
            maxLength={200}
            placeholder="e.g. Maintenance tonight at 11pm — bidding pauses for 10 minutes"
            value={announcementText}
            onChange={(e) => setAnnouncementText(e.target.value)}
          />
          <div className="deposit-row">
            <button onClick={publishAnnouncement}>Publish banner</button>
            <button className="ghost" onClick={clearAnnouncement}>Clear banner</button>
          </div>
        </div>
      )}

      {tab === 'platform' && platform && (
        <div className="stats-grid">
          <div className="stat-card"><p className="muted">Platform fee</p><p className="stat-num">{platform.feeBps / 100}%</p></div>
          <div className="stat-card"><p className="muted">Anti-snipe window</p><p className="stat-num">{platform.antiSnipeMs / 1000}s</p></div>
          <div className="stat-card"><p className="muted">Wallet cap</p><p className="stat-num">{fmt(platform.maxWalletCents)}</p></div>
        </div>
      )}
    </main>
  );
}
