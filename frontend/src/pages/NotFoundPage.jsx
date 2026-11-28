import { Link } from 'react-router-dom';

export default function NotFoundPage() {
  return (
    <main className="auth-page">
      <div className="auth-card notfound">
        <p className="notfound-code">404</p>
        <h2>This lot doesn't exist</h2>
        <p className="muted">The auction may have ended, been cancelled, or the link is wrong.</p>
        <Link to="/"><button>Browse live auctions</button></Link>
      </div>
    </main>
  );
}
