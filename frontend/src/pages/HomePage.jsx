import { useEffect, useMemo, useState } from 'react';
import { api } from '../api';
import { useAuth } from '../auth';
import AuctionCard, { fmt } from '../components/AuctionCard';
import SearchBar from '../components/SearchBar';
import { FeedSkeleton } from '../components/Skeleton';

const CATEGORIES = ['ELECTRONICS', 'FASHION', 'COLLECTIBLES', 'HOME', 'ART', 'SPORTS', 'VEHICLES', 'OTHER'];
const SORTS = [
  { value: 'ending', label: 'Ending soonest' },
  { value: 'newest', label: 'Newest listed' },
  { value: 'bids', label: 'Most bids' },
  { value: 'priceAsc', label: 'Price: low to high' },
  { value: 'priceDesc', label: 'Price: high to low' },
];
const FEEDS = [
  { key: 'ending', label: 'Ending soon', fetch: () => api.endingSoon() },
  { key: 'trending', label: 'Trending', fetch: () => api.trending() },
  { key: 'newest', label: 'New listings', fetch: () => api.newest() },
];

export default function HomePage() {
  const { user } = useAuth();
  const [auctions, setAuctions] = useState(null);
  const [watching, setWatching] = useState(new Set());
  const [q, setQ] = useState(() => new URLSearchParams(window.location.search).get('q') || '');
  const [category, setCategory] = useState('');
  const [sort, setSort] = useState('ending');
  const [minPrice, setMinPrice] = useState('');
  const [maxPrice, setMaxPrice] = useState('');
  const [summary, setSummary] = useState(null);
  const [feed, setFeed] = useState('ending');
  const [feedItems, setFeedItems] = useState(null);

  const filters = useMemo(() => ({ q, category, sort, minPrice, maxPrice }), [q, category, sort, minPrice, maxPrice]);

  useEffect(() => {
    let alive = true;
    const load = () =>
      api.auctions(filters.q, filters.category, {
        sort: filters.sort,
        minCents: filters.minPrice ? Math.round(parseFloat(filters.minPrice) * 100) : undefined,
        maxCents: filters.maxPrice ? Math.round(parseFloat(filters.maxPrice) * 100) : undefined,
      })
        .then((d) => alive && setAuctions(d.auctions))
        .catch(() => {});
    load();
    const timer = setInterval(load, 5000);
    return () => {
      alive = false;
      clearInterval(timer);
    };
  }, [filters]);

  useEffect(() => {
    api.platformSummary().then(setSummary).catch(() => {});
  }, []);

  useEffect(() => {
    if (user) {
      api.watchlist().then((list) => setWatching(new Set(list.map((a) => a.id)))).catch(() => {});
    }
  }, [user]);

  useEffect(() => {
    setFeedItems(null);
    const f = FEEDS.find((x) => x.key === feed);
    f.fetch().then((d) => setFeedItems(d.auctions)).catch(() => setFeedItems([]));
  }, [feed]);

  const filtering = q || category || minPrice || maxPrice;

  return (
    <main>
      {summary && (
        <div className="stats-strip">
          <span><strong>{summary.activeAuctions}</strong> live auctions</span>
          <span><strong>{summary.members}</strong> members</span>
          <span><strong>{summary.bidsToday}</strong> bids today</span>
          <span><strong>{fmt(summary.grossMerchandiseValueCents)}</strong> sold to date</span>
        </div>
      )}

      <div className="toolbar">
        <SearchBar q={q} onChange={setQ} />
        <div className="toolbar-row">
          <select className="sort-select" value={sort} onChange={(e) => setSort(e.target.value)}>
            {SORTS.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
          </select>
          <input
            className="price-input"
            type="number"
            min="0"
            placeholder="Min $"
            value={minPrice}
            onChange={(e) => setMinPrice(e.target.value)}
          />
          <input
            className="price-input"
            type="number"
            min="0"
            placeholder="Max $"
            value={maxPrice}
            onChange={(e) => setMaxPrice(e.target.value)}
          />
        </div>
        <div className="chips">
          <button className={`chip ${category === '' ? 'chip-active' : ''}`} onClick={() => setCategory('')}>All</button>
          {CATEGORIES.map((c) => (
            <button key={c} className={`chip ${category === c ? 'chip-active' : ''}`} onClick={() => setCategory(category === c ? '' : c)}>
              {c.toLowerCase()}
            </button>
          ))}
        </div>
      </div>

      {!filtering && (
        <section className="feed-section">
          <div className="tabs">
            {FEEDS.map((f) => (
              <button key={f.key} className={`chip ${feed === f.key ? 'chip-active' : ''}`} onClick={() => setFeed(f.key)}>
                {f.label}
              </button>
            ))}
          </div>
          {!feedItems ? <FeedSkeleton /> : (
            <div className="grid">
              {feedItems.map((a) => <AuctionCard key={a.id} auction={a} watched={watching.has(a.id)} />)}
              {feedItems.length === 0 && <p className="empty">Nothing here right now.</p>}
            </div>
          )}
        </section>
      )}

      <h3>{filtering ? 'Results' : 'All live auctions'}</h3>
      {!auctions ? <FeedSkeleton /> : (
        <div className="grid">
          {auctions.map((a) => <AuctionCard key={a.id} auction={a} watched={watching.has(a.id)} />)}
          {auctions.length === 0 && <p className="empty">No live auctions match — try widening your filters.</p>}
        </div>
      )}
    </main>
  );
}
