import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '../api';

export default function SearchBar({ q, onChange }) {
  const [suggestions, setSuggestions] = useState([]);
  const [open, setOpen] = useState(false);
  const wrapRef = useRef(null);
  const navigate = useNavigate();

  useEffect(() => {
    if (!q || q.length < 2) {
      setSuggestions([]);
      return;
    }
    const t = setTimeout(() => {
      api.suggest(q).then((d) => {
        setSuggestions(d.suggestions);
        setOpen(d.suggestions.length > 0);
      }).catch(() => setSuggestions([]));
    }, 250);
    return () => clearTimeout(t);
  }, [q]);

  useEffect(() => {
    const close = (e) => {
      if (wrapRef.current && !wrapRef.current.contains(e.target)) setOpen(false);
    };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);

  const pick = (s) => {
    onChange(s);
    setOpen(false);
  };

  return (
    <div className="search-wrap" ref={wrapRef}>
      <input
        className="search"
        placeholder="Search auctions..."
        value={q}
        onChange={(e) => onChange(e.target.value)}
        onFocus={() => suggestions.length > 0 && setOpen(true)}
      />
      {open && (
        <div className="suggest-panel">
          {suggestions.map((s) => (
            <button key={s} className="suggest-item" onClick={() => pick(s)}>{s}</button>
          ))}
          <button
            className="suggest-item muted"
            onClick={() => {
              setOpen(false);
              navigate(`/?q=${encodeURIComponent(q)}`);
            }}
          >
            See all results for "{q}"
          </button>
        </div>
      )}
    </div>
  );
}
