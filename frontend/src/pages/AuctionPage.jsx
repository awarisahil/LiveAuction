import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, newIdemKey } from '../api';
import { useAuth } from '../auth';
import { subscribe } from '../ws';
import { useToast } from '../toast';
import { beep } from '../beep';
import Countdown from '../components/Countdown';
import BidForm from '../components/BidForm';
import PayButton from '../components/PayButton';
import WatchButton from '../components/WatchButton';
import AuctionCard, { fmt } from '../components/AuctionCard';
import Sparkline from '../components/Sparkline';
import ShipmentTimeline from '../components/ShipmentTimeline';

export default function AuctionPage() {
  const { id } = useParams();
  const { user } = useAuth();
  const notify = useToast();
  const [detail, setDetail] = useState(null);
  const [bids, setBids] = useState([]);
  const [questions, setQuestions] = useState([]);
  const [similar, setSimilar] = useState([]);
  const [offset, setOffset] = useState(0);
  const [loadError, setLoadError] = useState('');
  const [bidError, setBidError] = useState('');
  const [pending, setPending] = useState(false);
  const [binPending, setBinPending] = useState(false);
  const [watched, setWatched] = useState(false);
  const [bidLimit, setBidLimit] = useState(10);
  const [askText, setAskText] = useState('');
  const [answerTexts, setAnswerTexts] = useState({});
  const [watchers, setWatchers] = useState(null);
  const [shipment, setShipment] = useState(null);
  const [confirming, setConfirming] = useState(false);
  const [reportOpen, setReportOpen] = useState(false);
  const [reportReason, setReportReason] = useState('');
  const idemKey = useRef(newIdemKey());
  const prevLeader = useRef(null);

  const setAuction = (a) => setDetail((d) => ({ ...(d || { recentBids: [], questions: [], serverNow: Date.now() }), auction: a }));

  useEffect(() => {
    let alive = true;
    const unsubscribers = [];

    api.auction(id)
      .then((d) => {
        if (!alive) return;
        setDetail(d);
        setBids(d.recentBids);
        setQuestions(d.questions || []);
        setOffset(d.serverNow - Date.now());
      })
      .catch((e) => alive && setLoadError(e.message));

    subscribe(`/topic/auction/${id}/bids`, (bid) => {
      setBids((prev) => [bid, ...prev.filter((b) => b.id !== bid.id)].slice(0, 50));
    })
      .then((u) => unsubscribers.push(u))
      .catch(() => {});

    subscribe(`/topic/auction/${id}/events`, (event) => {
      if (event.type === 'BID_ACCEPTED' && event.auction) {
        const prev = prevLeader.current;
        const next = event.auction.leader;
        setAuction(event.auction);
        if (user && prev && prev === user.id && next && next !== user.id) {
          notify(`You were outbid on "${event.auction.title}"`, 'warn');
          beep('outbid');
        }
      } else if ((event.type === 'AUCTION_ENDED' || event.type === 'AUCTION_STARTED' || event.type === 'AUCTION_CANCELLED' || event.type === 'AUCTION_EXTENDED') && event.auction) {
        setAuction(event.auction);
        if (event.type === 'AUCTION_ENDED' && user && event.auction.leader === user.id) {
          notify(`You won "${event.auction.title}"!`, 'success');
          beep('win');
        }
        if (event.type === 'AUCTION_CANCELLED') {
          notify(`"${event.auction.title}" was cancelled.`, 'error');
        }
      } else if (event.type === 'PAYMENT_COMPLETED' && event.receipt) {
        setDetail((d) => d && { ...d, auction: { ...d.auction, paid: true } });
        if (user && event.receipt.payer === user.id) {
          notify(`Payment confirmed (receipt ${event.receipt.id})`, 'success');
        }
        api.shipment(id).then(setShipment).catch(() => {});
      } else if (event.type === 'SHIPMENT_UPDATE') {
        api.shipment(id).then(setShipment).catch(() => {});
      }
    })
      .then((u) => unsubscribers.push(u))
      .catch(() => {});

    api.auctions('', '', {}).then((d) => {
      if (!alive) return;
      setSimilar(d.auctions.filter((a) => a.id !== id).slice(0, 4));
    }).catch(() => {});

    return () => {
      alive = false;
      unsubscribers.forEach((u) => u());
    };
  }, [id]);

  const auction = detail?.auction;
  useEffect(() => {
    prevLeader.current = auction?.leader ?? null;
  }, [auction?.leader]);

  useEffect(() => {
    api.watchers(id).then((d) => setWatchers(d.count)).catch(() => {});
  }, [id, watched]);

  useEffect(() => {
    if (auction?.paid) {
      api.shipment(id).then(setShipment).catch(() => {});
    }
  }, [id, auction?.paid]);

  const confirmDelivery = async () => {
    setConfirming(true);
    try {
      const s = await api.confirmDelivery(id);
      setShipment(s);
      notify('Delivery confirmed — enjoy your item!', 'success');
    } catch (e) {
      notify(e.message, 'error');
    } finally {
      setConfirming(false);
    }
  };

  const share = async () => {
    const url = window.location.href;
    try {
      await navigator.clipboard.writeText(url);
      notify('Link copied to clipboard', 'success');
    } catch {
      notify(url, 'info');
    }
  };

  const report = async (e) => {
    e.preventDefault();
    try {
      await api.reportAuction(id, reportReason);
      setReportOpen(false);
      setReportReason('');
      notify('Listing reported — our team will review it', 'success');
    } catch (e2) {
      notify(e2.message, 'error');
    }
  };

  useEffect(() => {
    if (!user) return;
    api.watchlist().then((list) => setWatched(list.some((a) => a.id === id))).catch(() => {});
  }, [user, id]);

  const minBidCents = auction ? auction.currentBidCents + auction.minIncrementCents : 0;
  const live = auction?.status === 'ACTIVE';
  const mine = user && auction && auction.leader === user.id;
  const ownListing = user && auction && auction.sellerId === user.id;
  const canBuyNow = live && !ownListing && auction?.buyNowPriceCents > 0 && user;

  const submitBid = async (amountCents, maxAmountCents) => {
    setBidError('');
    setPending(true);
    try {
      const d = await api.placeBid(id, amountCents, idemKey.current, maxAmountCents);
      setAuction(d.auction);
      idemKey.current = newIdemKey();
      notify(maxAmountCents ? 'Bid placed with auto-bid armed' : 'Bid placed', 'success');
    } catch (e) {
      if (e.code === 'BID_TOO_LOW' && e.minNextCents) {
        setBidError(`Minimum next bid is ${fmt(e.minNextCents)}.`);
      } else if (e.status === 401) {
        setBidError('Please log in to bid.');
      } else {
        setBidError(e.message);
      }
    } finally {
      setPending(false);
    }
  };

  const buyNow = async () => {
    setBinPending(true);
    try {
      const ended = await api.buyNow(id, newIdemKey());
      setAuction(ended);
      notify(`You bought "${ended.title}"!`, 'success');
      beep('win');
    } catch (e) {
      notify(e.message, 'error');
    } finally {
      setBinPending(false);
    }
  };

  const retract = async (bidId) => {
    try {
      await api.retractBid(id, bidId);
      notify('Bid retracted', 'info');
      const d = await api.auction(id);
      setDetail(d);
      setBids(d.recentBids);
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const extend = async () => {
    try {
      const a = await api.extendAuction(id, 5);
      setAuction(a);
      notify('Deadline extended by 5 minutes', 'success');
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const relist = async () => {
    try {
      const a = await api.relist(id, 10);
      notify(`Relisted as "${a.title}"`, 'success');
      window.location.href = `/auction/${a.id}`;
    } catch (e) {
      notify(e.message, 'error');
    }
  };

  const ask = async (e) => {
    e.preventDefault();
    try {
      await api.askQuestion(id, askText);
      setAskText('');
      const d = await api.auction(id);
      setQuestions(d.questions || []);
      notify('Question posted', 'success');
    } catch (e2) {
      notify(e2.message, 'error');
    }
  };

  const answer = async (questionId) => {
    try {
      await api.answerQuestion(id, questionId, answerTexts[questionId] || '');
      setAnswerTexts((t) => ({ ...t, [questionId]: '' }));
      const d = await api.auction(id);
      setQuestions(d.questions || []);
      notify('Answer posted', 'success');
    } catch (e2) {
      notify(e2.message, 'error');
    }
  };

  if (loadError && !auction) {
    return <main className="detail"><p className="error">{loadError}</p></main>;
  }
  if (!auction) {
    return <main className="detail"><p className="muted">Loading…</p></main>;
  }

  const winnerBanner = !live && mine && !auction.paid;

  return (
    <main className="detail">
      {winnerBanner && (
        <div className="won-banner">You won this auction! Settle below before the seller changes their mind.</div>
      )}
      <div className="detail-head">
        {auction.imageUrl ? (
          <img className="detail-img" src={auction.imageUrl} alt={auction.title} />
        ) : (
          <div className="card-emoji large">{auction.imageEmoji}</div>
        )}
        <div className="detail-info">
          <div className="detail-top">
            <span className="cat-badge">{auction.category}</span>
            {auction.buyNowPriceCents > 0 && live && (
              <span className="bin-badge">Buy it now {fmt(auction.buyNowPriceCents)}</span>
            )}
            {user && !ownListing && (
              <WatchButton auctionId={auction.id} initial={watched} onChange={setWatched} />
            )}
            <button className="link-btn small" onClick={share}>share</button>
            {user && !ownListing && (
              <button className="link-btn small" onClick={() => setReportOpen((v) => !v)}>report</button>
            )}
          </div>
          {reportOpen && (
            <form className="qa-answer-form" onSubmit={report}>
              <input
                placeholder="Why are you reporting this listing?"
                value={reportReason}
                onChange={(e) => setReportReason(e.target.value)}
                maxLength={300}
                required
              />
              <button className="ghost small" type="submit">Submit</button>
            </form>
          )}
          <h2>{auction.title}</h2>
          <p className="muted">{auction.description}</p>
          <p className="price big">{fmt(auction.currentBidCents)}</p>
          <p className="muted">
            <span className={auction.bidCount > 0 ? 'bid-chip' : ''}>{auction.bidCount} bids</span>
            {watchers !== null && <span> · {watchers} watching</span>}
            {auction.leaderName
              ? ` · leading: ${auction.leaderName}${mine ? ' (you)' : ''}`
              : ' · no bids yet'}
          </p>
          <p className="muted">
            Seller: <Link to={`/user/${auction.sellerId}`} className="seller-link">{auction.sellerName}</Link>
          </p>
          <Countdown endsAt={auction.endsAt} offset={offset} ended={!live} />
          {live && <p className="muted small">Late bids extend the deadline by 30s (anti-sniping).</p>}
          {live && ownListing && (
            <p className="muted small">
              Seller tools:{' '}
              <button className="link-btn" onClick={extend}>+5 min</button> ·{' '}
              <Link className="link-btn" to={`/user/${auction.sellerId}`}>view your public page</Link>
            </p>
          )}
          {!live && ownListing && !auction.paid && !auction.leader && (
            <p className="muted small">
              Unsold?{' '}
              <button className="link-btn" onClick={relist}>Relist for 10 minutes</button>
            </p>
          )}
        </div>
      </div>

      {live && !ownListing && (
        user ? (
          <>
            {canBuyNow && (
              <div className="bin-box">
                <span>Don't want to wait?</span>
                <button onClick={buyNow} disabled={binPending}>
                  {binPending ? 'Processing…' : `Buy it now — ${fmt(auction.buyNowPriceCents)}`}
                </button>
              </div>
            )}
            <BidForm minBidCents={minBidCents} onBid={submitBid} pending={pending} error={bidError} />
          </>
        ) : (
          <p className="muted"><Link to="/login">Log in</Link> to bid.</p>
        )
      )}
      {live && ownListing && <p className="muted">This is your listing — you cannot bid on it.</p>}

      {winnerBanner && (
        <PayButton auctionId={auction.id} onPaid={() => setAuction({ ...auction, paid: true })} />
      )}
      {!live && mine && auction.paid && <p className="badge badge-live">PAID — enjoy your item!</p>}
      {!live && !mine && (
        <p className="badge badge-ended">
          {auction.status === 'CANCELLED' ? 'CANCELLED' : auction.paid ? 'SOLD & PAID' : 'ENDED'}
        </p>
      )}

      {auction.paid && shipment && (mine || ownListing) && (
        <ShipmentTimeline
          shipment={shipment}
          isBuyer={Boolean(mine)}
          onConfirm={confirmDelivery}
          confirming={confirming}
        />
      )}

      <h3>Recent bids</h3>
      {bids.length >= 2 && (
        <Sparkline points={[...bids].reverse().map((b) => b.amountCents)} />
      )}
      <ul className="bids">
        {bids.slice(0, bidLimit).map((b) => (
          <li key={b.id} className={user && b.bidderId === user.id ? 'mine' : ''}>
            <span>
              {b.bidder}{user && b.bidderId === user.id ? ' (you)' : ''}
              {b.auto && <span className="badge badge-ended" title="Placed automatically by the bidder's max-bid"> auto</span>}
              {b.buyNow && <span className="badge badge-live"> buy now</span>}
            </span>
            <span>{fmt(b.amountCents)}</span>
            <span className="muted">
              {new Date(b.at).toLocaleTimeString()}{' '}
              {user && b.bidderId === user.id && live && auction.leader !== user.id && (
                <button className="link-btn small" onClick={() => retract(b.id)}>retract</button>
              )}
            </span>
          </li>
        ))}
        {bids.length === 0 && <li className="muted">No bids yet — be the first!</li>}
      </ul>
      {bids.length > bidLimit && (
        <button className="ghost small" onClick={() => setBidLimit((l) => l + 20)}>Show more bids</button>
      )}

      <h3>Questions &amp; answers</h3>
      <div className="qa-box">
        {questions.length === 0 && <p className="muted small">No questions yet.</p>}
        {questions.map((qItem) => (
          <div key={qItem.id} className="qa-item">
            <p><strong>{qItem.askerName}:</strong> {qItem.text}</p>
            {qItem.answer ? (
              <p className="qa-answer"><strong>{auction.sellerName}:</strong> {qItem.answer}</p>
            ) : ownListing ? (
              <div className="qa-answer-form">
                <input
                  placeholder="Answer this question..."
                  value={answerTexts[qItem.id] || ''}
                  onChange={(e) => setAnswerTexts((t) => ({ ...t, [qItem.id]: e.target.value }))}
                />
                <button className="ghost small" onClick={() => answer(qItem.id)}>Answer</button>
              </div>
            ) : (
              <p className="muted small">Awaiting seller's answer</p>
            )}
          </div>
        ))}
        {user && !ownListing && live && (
          <form className="qa-answer-form" onSubmit={ask}>
            <input
              placeholder="Ask the seller a question..."
              value={askText}
              onChange={(e) => setAskText(e.target.value)}
              maxLength={300}
              required
            />
            <button className="ghost small" type="submit">Ask</button>
          </form>
        )}
      </div>

      {similar.length > 0 && (
        <>
          <h3>Similar auctions</h3>
          <div className="grid grid-tight">
            {similar.map((a) => <AuctionCard key={a.id} auction={a} />)}
          </div>
        </>
      )}
    </main>
  );
}
