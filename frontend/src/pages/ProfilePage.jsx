import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';
import { useToast } from '../toast';
import { fmt } from '../components/AuctionCard';

const TABS = ['bids', 'winnings', 'listings', 'watchlist', 'payments', 'wallet', 'notifications', 'following', 'settings'];
const DEPOSITS = [100_000, 1_000_000, 5_000_000];

export default function ProfilePage() {
  const { user, refresh } = useAuth();
  const notify = useToast();
  const [tab, setTab] = useState('bids');
  const [data, setData] = useState({ bids: [], winnings: [], listings: [], watchlist: [], payments: [], walletTx: [], notifications: [], following: [] });
  const [badges, setBadges] = useState([]);
  const [settings, setSettings] = useState(null);
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState({ name: '', avatarEmoji: '', bio: '' });
  const [withdrawAmount, setWithdrawAmount] = useState('');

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
    };
    const f = fetchers[tab];
    if (f) {
      f().then((rows) => setData((d) => ({ ...d, [tab]: rows }))).catch(() => {});
    }
    if (tab === 'notifications') {
      api.markAllRead().then(() => refresh()).catch(() => {});
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, refresh]);

  useEffect(load, [load]);

  useEffect(() => {
    if (user) {
      setForm({ name: user.name || '', avatarEmoji: user.avatarEmoji || '', bio: user.bio || '' });
      api.myBadges().then(setBadges).catch(() => {});
      api.settings().then(setSettings).catch(() => {});
    }
  }, [user?.id]);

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

  if (!user) return null;

  return (
    <main className="detail">
      <div className="profile-card">
        <div className="avatar-lg">{user.avatarEmoji || '\uD83D\uDC64'}</div>
        <div className="profile-head">
          {editing ? (
            <form className="inline-edit" onSubmit={saveProfile}>
              <input value={form.name} onChange={(e) => setForm((f) => ({ ...f, name: e.target.value }))} maxLength={40} />
              <input value={form.avatarEmoji} onChange={(e) => setForm((f) => ({ ...f, avatarEmoji: e.target.value }))} maxLength={8} placeholder="Avatar emoji" />
              <textarea value={form.bio} onChange={(e) => setForm((f) => ({ ...f, bio: e.target.value }))} rows={2} maxLength={300} placeholder="Tell other members about yourself..." />
              <div>
                <button type="submit">Save</button>{' '}
                <button type="button" className="ghost" onClick={() => setEditing(false)}>Cancel</button>
              </div>
            </form>
          ) : (
            <>
              <h2>{user.name}</h2>
              <p className="muted">{user.email} · {user.role}</p>
              {user.bio && <p>{user.bio}</p>}
              {badges.length > 0 && (
                <p className="badge-row">
                  {badges.map((b) => <span key={b} className="badge badge-live">{b}</span>)}
                </p>
              )}
              <button className="ghost small" onClick={() => setEditing(true)}>Edit profile</button>
            </>
          )}
        </div>
        <div className="wallet-card">
          <p className="muted">Wallet balance</p>
          <p className="price big">{fmt(user.balanceCents ?? 0)}</p>
          <div className="deposit-row">
            {DEPOSITS.map((c) => (
              <button key={c} className="ghost small" onClick={() => deposit(c)}>+{fmt(c)}</button>
            ))}
          </div>
          <p className="muted small">Demo card processor — instant top-ups.</p>
        </div>
      </div>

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
              <span className={a.paid ? 'badge badge-live' : 'badge badge-ended'}>{a.paid ? 'PAID' : 'AWAITING PAYMENT'}</span>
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
        <>
          <div className="withdraw-row">
            <input
              type="number"
              min="0"
              step="0.01"
              placeholder="Amount to withdraw ($)"
              value={withdrawAmount}
              onChange={(e) => setWithdrawAmount(e.target.value)}
            />
            <button className="ghost" onClick={withdraw}>Withdraw to bank (demo)</button>
          </div>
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
        </>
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

      {tab === 'settings' && settings && (
        <div className="auth-card">
          <h3>Notification preferences</h3>
          {Object.entries(settings).map(([key, value]) => (
            <label key={key} className="setting-toggle">
              <input type="checkbox" checked={value} onChange={() => toggleSetting(key)} />
              {{ notifyOutbid: 'Notify me when I am outbid', notifyEndingSoon: 'Notify me when watched auctions are ending soon', notifySold: 'Notify me about sales, questions and answers', notifyRating: 'Notify me when I receive a rating' }[key]}
            </label>
          ))}
        </div>
      )}
    </main>
  );
}
