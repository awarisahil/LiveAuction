import { Component } from 'react';

export default class ErrorBoundary extends Component {
  constructor(props) {
    super(props);
    this.state = { error: null };
  }

  static getDerivedStateFromError(error) {
    return { error };
  }

  render() {
    if (this.state.error) {
      return (
        <main className="auth-page">
          <div className="auth-card">
            <h2>Something went wrong</h2>
            <p className="muted">{String(this.state.error)}</p>
            <button onClick={() => window.location.reload()}>Reload the app</button>
          </div>
        </main>
      );
    }
    return this.props.children;
  }
}
