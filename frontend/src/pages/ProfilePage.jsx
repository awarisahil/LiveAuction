import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';
import { useToast } from '../toast';
import { fmt } from '../components/AuctionCard';

const TABS = ['bids', 'winnings', 'listings', 'watchlist', 'payments', 'wallet', 'notifications', 'following', 'seller', 'settings', 'security'];
const DEPOSITS = [100_000, 1_000_000, 5_000_000];

const STAT_DEFS = [
  ['bidsPlaced', 'Bids placed'],
  ['auctionsWon', 'Auctions won'],
  ['listings', 'Listings'],
  ['itemsSold', 'Items sold'],
  ['spentCents', 'Total spent', fmt],
  ['earnedCents', 'Total earned', fmt],
];

export default function ProfilePage() {
  const { user, refresh } = useAuth();
  const notify = useToast();
  const [tab, setTab] = useState('bids');
  const [data, setData] = useState({ bids: [], winnings: [], listings: [], watchlist: [], payments: [], walletTx: [], notifications: [], following: [], blocked: [] });
  const [badges, setBadges] = useState([]);
  const [summary, setSummary] = useState(null);
  const [sellerDash, setSellerDash] = useState(null);
  const [settings, setSettings] = useState(null);
  const [flags, setFlags] = useState({ emailVerified: false });
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState({ name: '', avatarEmoji: '', bio: '' });
  const [withdrawAmount, setWithdrawAmount] = useState('');
  const [pwForm, setPwForm] = useState({ currentPassword: '', newPassword: '' });
  const [feedback, setFeedback] = useState('');
  const [shipments, setShipments] = useState({});

  const load = useCallback(() => {
    refresh().catch(() => {});
    const fetchers = {
      bids: () => api.myBids(),
      winnings: () => api.winnings(),
      listings: () => api.listings(),
      watchlist: () => api.watchlist(),
      payments: () => api.payments(),
      walletTx: () => api.walletTx(),
      notifications: () => api.notifications(),
      following: () => api.following(),
      blocked: () => api.blockedUsers(),
    };
    const f = fetchers[tab];
    if (f) {
      f().then((rows) => setData((d) => ({ ...d, [tab]: rows }))).catch(() => {});
    }
    if (tab === 'notifications') {
      api.markAllRead().then(() => refresh()).catch(() => {});
    }
    if (tab === 'seller') {
      api.sellerDashboard().then(setSellerDash).catch(() => {});
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, refresh]);

  useEffect(load, [load]);

  useEffect(() => {
    if (!user) return;
    setForm({ name: user.name || '', avatarEmoji: user.avatarEmoji || '', bio: user.bio || '' });
    api.myBadges().then(setBadges).catch(() => {});
    api.settings().then(setSettings).catch(() => {});
    api.mySummary().then(setSummary).catch(() => {});
    api.myFlags().then(setFlags).catch(() => {});
  }, [user?.id]);

  // load shipment tracking for winnings
  useEffect(() => {
    if (tab !== 'winnings') return;
    data.winnings.filter((a) => a.paid).forEach((a) => {
      api.shipment(a.id).then((s) => setShipments((prev) => ({ ...prev, [a.id]: s }))).catch(() => {});
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, data.winnings.length]);

  const deposit = async (amountCents) => {
    try {
      await api.deposit(amountCents);
      await refresh();
      notify(`${fmt(amountCents)} added to your wallet`, 'success');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const withdraw = async () => {
    const cents = Math.round(parseFloat(withdrawAmount) * 100);
    if (!Number.isFinite(cents) || cents <= 0) return;
    try {
      await api.withdraw(cents);
      await refresh();
      setWithdrawAmount('');
      notify(`${fmt(cents)} withdrawn to your bank (demo)`, 'success');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const saveProfile = async (e) => {
    e.preventDefault();
    try {
      await api.updateMe(form);
      await refresh();
      setEditing(false);
      notify('Profile updated', 'success');
    } catch (err) {
      notify(err.message, 'error');
    }
  };

  const toggleSetting = async (key) => {
    const next = { ...settings, [key]: !settings[key] };
    setSettings(next);
    try {
      await api.updateSettings({ [key]: next[key] });
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const verifyEmail = async () => {
    try {
      await api.verifyEmail();
      setFlags({ emailVerified: true });
      notify('Email verified!', 'success');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const changePassword = async (e) => {
    e.preventDefault();
    try {
      await api.changePassword(pwForm.currentPassword, pwForm.newPassword);
      setPwForm({ currentPassword: '', newPassword: '' });
      notify('Password changed', 'success');
    } catch (e2) {
      notify(e2.message, 'error');
    }
  };

  const exportData = async () => {
    try {
      const blob = await api.exportData();
      const url = URL.createObjectURL(new Blob([JSON.stringify(blob, null, 2)], { type: 'application/json' }));
      const link = document.createElement('a');
      link.href = url;
      link.download = 'boltbid-my-data.json';
      link.click();
      URL.revokeObjectURL(url);
      notify('Data export downloaded', 'success');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const unblock = async (id) => {
    try {
      await api.unblockUser(id);
      setData((d) => ({ ...d, blocked: d.blocked.filter((u) => u.id !== id) }));
      notify('User unblocked', 'info');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const sendFeedback = async (e) => {
    e.preventDefault();
    try {
      await api.sendFeedback(feedback);
      setFeedback('');
      notify('Thanks for the feedback!', 'success');
    } catch (e2) {
      notify(e2.message, 'error');
    }
  };

  if (!user) return null;

  return (
    <main className="detail">
      {/* ---------- cover header ---------- */}
      <div className="profile-cover">
        <div className="cover-gradient" />
        <div className="cover-body">
          <div className="avatar-ring">
            <span className="avatar-xl">{user.avatarEmoji || '\uD83D\uDC64'}</span>
          </div>
          <div className="cover-info">
            <h2>
              {user.name}{' '}
              {flags.emailVerified && <span className="verified-badge" title="Email verified">✓ verified</span>}
            </h2>
            <p className="muted">@{user.email.split('@')[0]} · {user.role}</p>
            {user.bio && <p className="cover-bio">{user.bio}</p>}
            {badges.length > 0 && (
              <p className="badge-row">
                {badges.map((b) => <span key={b} className="badge badge-live trophy">{b}</span>)}
              </p>
            )}
          </div>
          <div className="cover-side">
            {summary && (
              <div className="level-box">
                <p className="muted small">Level {summary.level}</p>
                <div className="level-bar"><div className="level-fill" style={{ width: `${summary.xpProgressPct}%` }} /></div>
                <p className="muted small">{summary.xp} XP · {summary.streakDays} day streak</p>
              </div>
            )}
            <button className="ghost small" onClick={() => setEditing((v) => !v)}>{editing ? 'Close editor' : 'Edit profile'}</button>
          </div>
        </div>
        {editing && (
          <form className="inline-edit cover-editor" onSubmit={saveProfile}>
            <input value={form.name} onChange={(e) => setForm((f) => ({ ...f, name: e.target.value }))} maxLength={40} placeholder="Name" />
            <input value={form.avatarEmoji} onChange={(e) => setForm((f) => ({ ...f, avatarEmoji: e.target.value }))} maxLength={8} placeholder="Avatar emoji" />
            <textarea value={form.bio} onChange={(e) => setForm((f) => ({ ...f, bio: e.target.value }))} rows={2} maxLength={300} placeholder="Bio" />
            <div><button type="submit">Save</button></div>
          </form>
        )}
      </div>

      {/* ---------- stat cards ---------- */}
      {summary && (
        <div className="stats-grid profile-stats">
          {STAT_DEFS.map(([key, label, format]) => (
            <div key={key} className="stat-card">
              <p className="muted">{label}</p>
              <p className="stat-num">{format ? format(summary[key] || 0) : summary[key] || 0}</p>
            </div>
          ))}
        </div>
      )}

      {/* ---------- wallet ---------- */}
      <div className="wallet-card profile-wallet">
        <div>
          <p className="muted">Wallet balance</p>
          <p className="price big">{fmt(user.balanceCents ?? 0)}</p>
          <div className="deposit-row">
            {DEPOSITS.map((c) => (
              <button key={c} className="ghost small" onClick={() => deposit(c)}>+{fmt(c)}</button>
            ))}
          </div>
        </div>
        <div className="withdraw-row">
          <input
            type="number"
            min="0"
            step="0.01"
            placeholder="Withdraw amount ($)"
            value={withdrawAmount}
            onChange={(e) => setWithdrawAmount(e.target.value)}
          />
          <button className="ghost" onClick={withdraw}>Withdraw (demo)</button>
        </div>
      </div>

      {/* ---------- tabs ---------- */}
      <div className="tabs">
        {TABS.map((t) => (
          <button key={t} className={`chip ${tab === t ? 'chip-active' : ''}`} onClick={() => setTab(t)}>{t}</button>
        ))}
      </div>

      {tab === 'bids' && (
        <ul className="bids">
          {data.bids.map((b) => (
            <li key={b.id}>
              <span><Link to={`/auction/${b.auctionId}`} className="seller-link">{b.auctionTitle}</Link></span>
              <span>{fmt(b.amountCents)}</span>
              <span className="muted">{new Date(b.at).toLocaleString()}</span>
            </li>
          ))}
          {data.bids.length === 0 && <li className="muted">You haven't placed any bids yet.</li>}
        </ul>
      )}

      {tab === 'winnings' && (
        <ul className="bids">
          {data.winnings.map((a) => (
            <li key={a.id}>
              <span><Link to={`/auction/${a.id}`} className="seller-link">{a.title}</Link></span>
              <span>{fmt(a.currentBidCents)}</span>
              <span className={a.paid ? 'badge badge-live' : 'badge badge-ended'}>
                {a.paid ? (shipments[a.id] ? `tracking: ${shipments[a.id].status.replace('_', ' ').toLowerCase()}` : 'PAID') : 'AWAITING PAYMENT'}
              </span>
            </li>
          ))}
          {data.winnings.length === 0 && <li className="muted">No winnings yet — go win something!</li>}
        </ul>
      )}

      {tab === 'listings' && (
        <ul className="bids">
          {data.listings.map((a) => (
            <li key={a.id}>
              <span><Link to={`/auction/${a.id}`} className="seller-link">{a.title}</Link></span>
              <span>{fmt(a.currentBidCents)}</span>
              <span className={`badge ${a.status === 'ACTIVE' ? 'badge-live' : 'badge-ended'}`}>{a.status}{a.paid ? ' · PAID' : ''}</span>
            </li>
          ))}
          {data.listings.length === 0 && <li className="muted">You have no listings. <Link to="/sell">Sell something!</Link></li>}
        </ul>
      )}

      {tab === 'watchlist' && (
        <ul className="bids">
          {data.watchlist.map((a) => (
            <li key={a.id}>
              <span><Link to={`/auction/${a.id}`} className="seller-link">{a.title}</Link></span>
              <span>{fmt(a.currentBidCents)}</span>
              <span className={`badge ${a.status === 'ACTIVE' ? 'badge-live' : 'badge-ended'}`}>{a.status}</span>
            </li>
          ))}
          {data.watchlist.length === 0 && <li className="muted">Your watchlist is empty — tap the star on any auction.</li>}
        </ul>
      )}

      {tab === 'payments' && (
        <ul className="bids">
          {data.payments.map((p) => (
            <li key={p.id}>
              <span>Receipt {p.id}</span>
              <span>{fmt(p.amountCents)} (fee {fmt(p.feeCents)})</span>
              <span className="muted">{new Date(p.paidAt).toLocaleString()}</span>
            </li>
          ))}
          {data.payments.length === 0 && <li className="muted">No payments yet.</li>}
        </ul>
      )}

      {tab === 'wallet' && (
        <ul className="bids">
          {data.walletTx.map((tx, i) => (
            <li key={i}>
              <span className="badge badge-ended">{tx.type}</span>
              <span className={tx.amount < 0 ? 'error' : ''}>{tx.amount < 0 ? '-' : '+'}{fmt(Math.abs(tx.amount))}</span>
              <span className="muted">balance {fmt(tx.balance)} · {new Date(tx.at).toLocaleString()}</span>
            </li>
          ))}
          {data.walletTx.length === 0 && <li className="muted">No wallet movements yet.</li>}
        </ul>
      )}

      {tab === 'notifications' && (
        <ul className="bids">
          {data.notifications.map((n) => (
            <li key={n.id} className={n.read ? '' : 'mine'}>
              <span>
                {n.text}{' '}
                {n.auctionId && <Link to={`/auction/${n.auctionId}`} className="seller-link small">view</Link>}
              </span>
              <span className="muted">{new Date(n.at).toLocaleString()}</span>
            </li>
          ))}
          {data.notifications.length === 0 && <li className="muted">No notifications yet — bid on something!</li>}
        </ul>
      )}

      {tab === 'following' && (
        <ul className="bids">
          {data.following.map((u) => (
            <li key={u.id}>
              <span><Link to={`/user/${u.id}`} className="seller-link">{u.avatarEmoji} {u.name}</Link></span>
              <span className="muted">{u.role}</span>
              <span className="muted">{fmt(u.balanceCents)}</span>
            </li>
          ))}
          {data.following.length === 0 && <li className="muted">You're not following anyone yet.</li>}
        </ul>
      )}

      {tab === 'seller' && sellerDash && (
        <>
          <div className="stats-grid">
            <div className="stat-card"><p className="muted">Active listings</p><p className="stat-num">{sellerDash.activeListings}</p></div>
            <div className="stat-card"><p className="muted">Scheduled</p><p className="stat-num">{sellerDash.scheduledListings}</p></div>
            <div className="stat-card"><p className="muted">Items sold</p><p className="stat-num">{sellerDash.itemsSold}</p></div>
            <div className="stat-card"><p className="muted">Revenue</p><p className="stat-num">{fmt(sellerDash.revenueCents)}</p></div>
            <div className="stat-card"><p className="muted">Avg sale</p><p className="stat-num">{fmt(sellerDash.avgSaleCents)}</p></div>
            <div className="stat-card"><p className="muted">Open shipments</p><p className="stat-num">{sellerDash.openShipments}</p></div>
          </div>
          <p className="muted small" style={{ marginTop: '0.6rem' }}>
            Tip: listings with a Buy It Now price sell faster. Scheduled listings go live automatically.
          </p>
        </>
      )}

      {tab === 'settings' && settings && (
        <div className="auth-card">
          <h3>Notification preferences</h3>
          {Object.entries(settings).map(([key, value]) => (
            <label key={key} className="setting-toggle">
              <input type="checkbox" checked={value} onChange={() => toggleSetting(key)} />
              {{ notifyOutbid: 'Notify me when I am outbid', notifyEndingSoon: 'Notify me when watched auctions are ending soon', notifySold: 'Notify me about sales, questions and answers', notifyRating: 'Notify me when I receive a rating' }[key]}
            </label>
          ))}
          <form className="feedback-form" onSubmit={sendFeedback}>
            <label>Send feedback to the platform team</label>
            <textarea rows={3} value={feedback} onChange={(e) => setFeedback(e.target.value)} maxLength={500} placeholder="Ideas, bugs, praise..." />
            <button type="submit" className="ghost">Send feedback</button>
          </form>
        </div>
      )}

      {tab === 'security' && (
        <div className="auth-card">
          <h3>Security</h3>
          <p>
            Email status:{' '}
            {flags.emailVerified
              ? <span className="badge badge-live">verified</span>
              : <button className="link-btn" onClick={verifyEmail}>Verify email (demo)</button>}
          </p>
          <form className="inline-edit" onSubmit={changePassword}>
            <label>Change password</label>
            <input type="password" placeholder="Current password" value={pwForm.currentPassword}
              onChange={(e) => setPwForm((f) => ({ ...f, currentPassword: e.target.value }))} required />
            <input type="password" placeholder="New password (min 8 chars)" value={pwForm.newPassword}
              onChange={(e) => setPwForm((f) => ({ ...f, newPassword: e.target.value }))} required minLength={8} />
            <button type="submit">Change password</button>
          </form>
          <button className="ghost" onClick={exportData}>Download my data (JSON export)</button>
          <h3>Blocked users</h3>
          {data.blocked.length === 0 && <p className="muted">No blocked users. Block someone from their public page.</p>}
          <ul className="bids">
            {data.blocked.map((u) => (
              <li key={u.id}>
                <span>{u.avatarEmoji} {u.name}</span>
                <span className="muted">{u.email}</span>
                <button className="ghost small" onClick={() => unblock(u.id)}>Unblock</button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </main>
  );
}
