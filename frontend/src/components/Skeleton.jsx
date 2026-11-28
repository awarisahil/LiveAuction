export function CardSkeleton() {
  return (
    <div className="card skeleton-card">
      <div className="sk sk-emoji" />
      <div className="sk sk-line w60" />
      <div className="sk sk-line w40" />
      <div className="sk sk-line w30" />
    </div>
  );
}

export function TableSkeleton({ rows = 5 }) {
  return (
    <div className="skeleton-table">
      {Array.from({ length: rows }).map((_, i) => (
        <div key={i} className="sk sk-line w100" />
      ))}
    </div>
  );
}

export function FeedSkeleton() {
  return (
    <div className="grid">
      {Array.from({ length: 4 }).map((_, i) => <CardSkeleton key={i} />)}
    </div>
  );
}
