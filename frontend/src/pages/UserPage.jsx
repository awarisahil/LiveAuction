import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';
import { useToast } from '../toast';
import AuctionCard, { fmt } from '../components/AuctionCard';

export default function UserPage() {
  const { id } = useParams();
  const { user } = useAuth();
  const notify = useToast();
  const [profile, setProfile] = useState(null);
  const [ratings, setRatings] = useState([]);
  const [listings, setListings] = useState([]);
  const [error, setError] = useState('');
  const [stars, setStars] = useState(5);
  const [comment, setComment] = useState('');
  const [followBusy, setFollowBusy] = useState(false);

  useEffect(() => {
    api.user(id).then(setProfile).catch((e) => setError(e.message));
    api.userRatings(id).then(setRatings).catch(() => {});
    api.auctions().then((d) => setListings(d.auctions.filter((a) => a.sellerId === id)));
  }, [id]);

  const toggleFollow = async () => {
    setFollowBusy(true);
    try {
      if (profile.following) {
        await api.unfollow(id);
        setProfile((p) => ({ ...p, following: false, followerCount: p.followerCount - 1 }));
      } else {
        await api.follow(id);
        setProfile((p) => ({ ...p, following: true, followerCount: p.followerCount + 1 }));
      }
    } catch (e) {
      notify(e.message, 'error');
    } finally {
      setFollowBusy(false);
    }
  };

  const rate = async (e) => {
    e.preventDefault();
    try {
      await api.rateUser(id, stars, comment);
      setComment('');
      const [agg, list] = [await api.user(id), await api.userRatings(id)];
      setProfile(agg);
      setRatings(list);
      notify('Rating submitted — thank you!', 'success');
    } catch (e2) {
      notify(e2.message, 'error');
    }
  };

  if (error) return <main className="detail"><p className="error">{error}</p></main>;
  if (!profile) return <main className="detail"><p className="muted">Loading…</p></main>;

  return (
    <main className="detail">
      <div className="profile-card">
        <div className="avatar-lg">{profile.avatarEmoji || '\uD83D\uDC64'}</div>
        <div className="profile-head">
          <h2>{profile.name}</h2>
          <p className="muted">
            {profile.role} · member since {new Date(profile.createdAt).toLocaleDateString()} ·{' '}
            {profile.followerCount} follower{profile.followerCount === 1 ? '' : 's'}
          </p>
          {profile.ratings?.count > 0 && (
            <p className="stars" title={`${profile.ratings.average} out of 5`}>
              {'★'.repeat(Math.round(profile.ratings.average))}
              {'☆'.repeat(5 - Math.round(profile.ratings.average))}{' '}
              <span className="muted">{profile.ratings.average} ({profile.ratings.count} ratings)</span>
            </p>
          )}
          {profile.bio && <p>{profile.bio}</p>}
          <p className="muted">
            {profile.bidsPlaced} bids placed · {profile.auctionsWon} auctions won · {profile.listings} listings
          </p>
          {user && user.id !== id && (
            <span className="follow-row">
              <button className="ghost small" onClick={toggleFollow} disabled={followBusy}>
                {profile.following ? 'Unfollow' : 'Follow seller'}
              </button>{' '}
              <button className="ghost small" onClick={async () => {
                try {
                  await api.blockUser(id);
                  notify('User blocked — they can no longer bid on your listings', 'info');
                } catch (e) {
                  notify(e.message, 'error');
                }
              }}>Block</button>
            </span>
          )}
        </div>
      </div>

      <h3>Ratings &amp; reviews</h3>
      <div className="qa-box">
        {ratings.length === 0 && <p className="muted small">No ratings yet.</p>}
        {ratings.map((r) => (
          <div key={r.id} className="qa-item">
            <p className="stars">{'★'.repeat(r.stars)}{'☆'.repeat(5 - r.stars)} <strong>{r.raterName}</strong></p>
            {r.comment && <p>{r.comment}</p>}
            <p className="muted small">{new Date(r.at).toLocaleDateString()}</p>
          </div>
        ))}
        {profile.canRate && (
          <form className="rate-form" onSubmit={rate}>
            <label>Rate this seller:</label>
            <select value={stars} onChange={(e) => setStars(Number(e.target.value))}>
              {[5, 4, 3, 2, 1].map((s) => <option key={s} value={s}>{s} stars</option>)}
            </select>
            <input
              placeholder="Share details of your purchase (optional)"
              value={comment}
              onChange={(e) => setComment(e.target.value)}
              maxLength={300}
            />
            <button type="submit">Submit rating</button>
          </form>
        )}
      </div>

      <h3>Active listings</h3>
      <div className="grid">
        {listings.map((a) => <AuctionCard key={a.id} auction={a} />)}
        {listings.length === 0 && <p className="muted">No live listings right now.</p>}
      </div>
    </main>
  );
}
