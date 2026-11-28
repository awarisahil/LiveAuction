import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';

export default function NotificationBell() {
  const { user } = useAuth();
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState([]);
  const [unread, setUnread] = useState(0);
  const panelRef = useRef(null);

  useEffect(() => {
    if (!user) return;
    let alive = true;
    const load = () => {
      api.unreadCount()
        .then((d) => alive && setUnread(d.unread))
        .catch(() => {});
    };
    load();
    const timer = setInterval(load, 15000);
    return () => {
      alive = false;
      clearInterval(timer);
    };
  }, [user]);

  useEffect(() => {
    if (!open) return;
    api.notifications().then(setItems).catch(() => {});
    const close = (e) => {
      if (panelRef.current && !panelRef.current.contains(e.target)) setOpen(false);
    };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, [open]);

  const markAll = async () => {
    await api.markAllRead().catch(() => {});
    setUnread(0);
    setItems((prev) => prev.map((n) => ({ ...n, read: true })));
  };

  if (!user) return null;

  return (
    <div className="bell-wrap" ref={panelRef}>
      <button className="bell-btn" onClick={() => setOpen((o) => !o)} title="Notifications">
        &#128276;{unread > 0 && <span className="bell-badge">{unread > 9 ? '9+' : unread}</span>}
      </button>
      {open && (
        <div className="bell-panel">
          <div className="bell-head">
            <strong>Notifications</strong>
            {unread > 0 && <button className="link-btn small" onClick={markAll}>Mark all read</button>}
          </div>
          <div className="bell-list">
            {items.length === 0 && <p className="muted small">No notifications yet.</p>}
            {items.slice(0, 12).map((n) => (
              <div key={n.id} className={`bell-item ${n.read ? '' : 'bell-unread'}`}>
                <span className="bell-text">{n.text}</span>
                {n.auctionId && <Link to={`/auction/${n.auctionId}`} className="seller-link small">view</Link>}
                <span className="muted small">{new Date(n.at).toLocaleTimeString()}</span>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
