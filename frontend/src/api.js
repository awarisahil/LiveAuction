const TOKEN_KEY = 'auction.token';
const USER_KEY = 'auction.user';

export const getToken = () => localStorage.getItem(TOKEN_KEY);

export function setSession({ token, user }) {
  localStorage.setItem(TOKEN_KEY, token);
  localStorage.setItem(USER_KEY, JSON.stringify(user));
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

export const getStoredUser = () => {
  try {
    return JSON.parse(localStorage.getItem(USER_KEY) || 'null');
  } catch {
    return null;
  }
};

export function newIdemKey() {
  return crypto.randomUUID
    ? crypto.randomUUID()
    : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
}

async function request(path, options = {}) {
  const { headers, ...rest } = options;
  const token = getToken();
  const res = await fetch(`/api${path}`, {
    ...rest,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) {
    const err = new Error(body.message || `Request failed (${res.status})`);
    err.code = body.error;
    err.status = res.status;
    err.minNextCents = body.minNextCents;
    throw err;
  }
  return body;
}

export const api = {
  // auth
  login: (email, password) =>
    request('/auth/login', { method: 'POST', body: JSON.stringify({ email, password }) }),
  register: (payload) =>
    request('/auth/register', { method: 'POST', body: JSON.stringify(payload) }),
  resetPassword: (email, newPassword) =>
    request('/auth/reset-password', { method: 'POST', body: JSON.stringify({ email, newPassword }) }),

  // auctions
  auctions: (q = '', category = '', { sort, minCents, maxCents } = {}) => {
    const params = new URLSearchParams();
    if (q) params.set('q', q);
    if (category) params.set('category', category);
    if (sort) params.set('sort', sort);
    if (minCents) params.set('minCents', minCents);
    if (maxCents) params.set('maxCents', maxCents);
    const suffix = params.toString() ? `?${params}` : '';
    return request(`/auctions${suffix}`);
  },
  auction: (id) => request(`/auctions/${id}`),
  createAuction: (payload) =>
    request('/auctions', { method: 'POST', body: JSON.stringify(payload) }),
  placeBid: (id, amountCents, idemKey, maxAmountCents) =>
    request(`/auctions/${id}/bids`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idemKey },
      body: JSON.stringify(maxAmountCents ? { amountCents, maxAmountCents } : { amountCents }),
    }),
  retractBid: (auctionId, bidId) =>
    request(`/auctions/${auctionId}/bids/${bidId}/retract`, { method: 'POST', body: '{}' }),
  buyNow: (id, idemKey) =>
    request(`/auctions/${id}/buy-now`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idemKey },
      body: '{}',
    }),
  extendAuction: (id, minutes) =>
    request(`/auctions/${id}/extend`, { method: 'POST', body: JSON.stringify({ minutes }) }),
  relist: (id, durationMinutes) =>
    request(`/auctions/${id}/relist?durationMinutes=${durationMinutes}`, { method: 'POST', body: '{}' }),
  askQuestion: (id, text) =>
    request(`/auctions/${id}/questions`, { method: 'POST', body: JSON.stringify({ text }) }),
  answerQuestion: (id, questionId, text) =>
    request(`/auctions/${id}/questions/${questionId}/answer`, { method: 'POST', body: JSON.stringify({ text }) }),
  watchers: (id) => request(`/auctions/${id}/watchers`),
  reportAuction: (id, reason) =>
    request(`/auctions/${id}/report`, { method: 'POST', body: JSON.stringify({ reason }) }),
  shipment: (id) => request(`/auctions/${id}/shipment`),
  confirmDelivery: (auctionId) =>
    request(`/me/purchases/${auctionId}/confirm-delivery`, { method: 'POST', body: '{}' }),
  pay: (id, idemKey) =>
    request(`/auctions/${id}/payments`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idemKey },
      body: '{}',
    }),

  // me
  me: () => request('/me'),
  updateMe: (payload) => request('/me', { method: 'PATCH', body: JSON.stringify(payload) }),
  deposit: (amountCents) =>
    request('/me/wallet/deposit', { method: 'POST', body: JSON.stringify({ amountCents }) }),
  myBids: () => request('/me/bids'),
  winnings: () => request('/me/winnings'),
  listings: () => request('/me/listings'),
  payments: () => request('/me/payments'),
  watchlist: () => request('/me/watchlist'),
  watch: (id) => request(`/me/watchlist/${id}`, { method: 'PUT' }),
  unwatch: (id) => request(`/me/watchlist/${id}`, { method: 'DELETE' }),

  // public profiles
  user: (id) => request(`/users/${id}`),
  userRatings: (id) => request(`/users/${id}/ratings`),
  rateUser: (id, stars, comment) =>
    request(`/users/${id}/ratings`, { method: 'POST', body: JSON.stringify({ sellerId: id, stars, comment }) }),
  follow: (id) => request(`/me/follow/${id}`, { method: 'PUT' }),
  unfollow: (id) => request(`/me/follow/${id}`, { method: 'DELETE' }),
  following: () => request('/me/following'),

  // notifications & prefs
  notifications: () => request('/me/notifications'),
  unreadCount: () => request('/me/notifications/unread-count'),
  markAllRead: () => request('/me/notifications/read-all', { method: 'POST', body: '{}' }),
  myBadges: () => request('/me/badges'),
  settings: () => request('/me/settings'),
  updateSettings: (prefs) => request('/me/settings', { method: 'PUT', body: JSON.stringify(prefs) }),

  // wallet extras
  walletTx: () => request('/me/wallet/transactions'),
  withdraw: (amountCents) =>
    request('/me/wallet/withdraw', { method: 'POST', body: JSON.stringify({ amountCents }) }),

  // discovery
  endingSoon: () => request('/discovery/ending'),
  trending: () => request('/discovery/trending'),
  newest: () => request('/discovery/newest'),
  categories: () => request('/categories'),
  suggest: (q) => request(`/search/suggest?q=${encodeURIComponent(q)}`),
  platformSummary: () => request('/platform/summary'),
  leaderboard: () => request('/platform/leaderboard'),
  announcement: () => request('/platform/announcement'),
  facets: (q = '', category = '') => {
    const params = new URLSearchParams();
    if (q) params.set('q', q);
    if (category) params.set('category', category);
    const suffix = params.toString() ? `?${params}` : '';
    return request(`/search/facets${suffix}`);
  },

  // profile dashboard & security
  mySummary: () => request('/me/summary'),
  sellerDashboard: () => request('/me/seller-dashboard'),
  myFlags: () => request('/me/flags'),
  verifyEmail: () => request('/me/verify-email', { method: 'POST', body: '{}' }),
  changePassword: (currentPassword, newPassword) =>
    request('/me/auth/change-password', { method: 'POST', body: JSON.stringify({ currentPassword, newPassword }) }),
  exportData: () => request('/me/export'),
  blockUser: (id) => request(`/me/block/${id}`, { method: 'PUT' }),
  unblockUser: (id) => request(`/me/block/${id}`, { method: 'DELETE' }),
  blockedUsers: () => request('/me/blocked'),
  sendFeedback: (text) => request('/me/feedback', { method: 'POST', body: JSON.stringify({ text }) }),

  // admin
  adminStats: () => request('/admin/stats'),
  adminUsers: () => request('/admin/users'),
  adminUpdateUser: (id, payload) =>
    request(`/admin/users/${id}`, { method: 'PATCH', body: JSON.stringify(payload) }),
  adminAuctions: () => request('/admin/auctions'),
  adminCancel: (id) => request(`/admin/auctions/${id}/cancel`, { method: 'POST', body: '{}' }),
  adminActivity: () => request('/admin/activity'),
  adminPlatform: () => request('/admin/platform'),
  adminRefund: (id) => request(`/admin/auctions/${id}/refund`, { method: 'POST', body: '{}' }),
  adminReports: () => request('/admin/reports'),
  adminFeedback: () => request('/admin/feedback'),
  adminClearFeedback: () => request('/admin/feedback', { method: 'DELETE' }),
  adminSetAnnouncement: (text) =>
    request('/admin/announcement', { method: 'POST', body: JSON.stringify({ text }) }),
  adminClearAnnouncement: () => request('/admin/announcement', { method: 'DELETE' }),
};
