import React, { useState } from 'react';
import { Link, useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import { getDefaultRouteForRole } from '../context/AuthContext';
import { Lock, User, AlertCircle, ArrowRight } from 'lucide-react';

export const Login = () => {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const { login, sessionExpired } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();

  const canRedirectToSavedFrom = (pathname, role) => {
    if (!pathname || pathname === '/' || pathname === '/login' || pathname === '/register') {
      return false;
    }
    const upperRole = (role || '').toUpperCase();
    if (pathname.startsWith('/admin')) {
      return upperRole === 'ADMIN';
    }
    if (pathname.startsWith('/my-bids') || pathname.startsWith('/payments') || pathname.startsWith('/dashboard')) {
      return upperRole !== 'SELLER';
    }
    return true;
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    if (!username.trim() || !password) {
      setError('Please enter both username and password.');
      return;
    }

    try {
      setLoading(true);
      const loggedInUser = await login(username.trim(), password);
      const savedFrom = location.state?.from?.pathname;
      const target = canRedirectToSavedFrom(savedFrom, loggedInUser.role)
        ? savedFrom
        : getDefaultRouteForRole(loggedInUser.role);
      navigate(target, { replace: true });
    } catch (err) {
      const msg =
        err.response?.data?.error ||
        err.response?.data?.message ||
        'Authentication failed. Please check your credentials.';
      setError(msg);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="auth-page-container">
      <div className="auth-card">
        <div className="auth-header">
          <div className="auth-icon-circle">
            <Lock className="auth-icon" size={24} />
          </div>
          <h2 className="auth-title">Welcome to BidVelocity</h2>
          <p className="auth-subtitle">
            Sign in to participate in real-time auctions and clearance bidding
          </p>
        </div>

        {(error || sessionExpired) && (
          <div className="alert-error">
            <AlertCircle size={18} />
            <span>{error || 'Your session has expired. Please sign in again.'}</span>
          </div>
        )}

        <form onSubmit={handleSubmit} className="auth-form">
          <div className="form-group">
            <label htmlFor="username">Username</label>
            <div className="input-wrapper">
              <User className="input-icon" size={17} />
              <input
                id="username"
                type="text"
                placeholder="Enter your username"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                required
              />
            </div>
          </div>

          <div className="form-group">
            <label htmlFor="password">Password</label>
            <div className="input-wrapper">
              <Lock className="input-icon" size={17} />
              <input
                id="password"
                type="password"
                placeholder="Enter your password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
                required
              />
            </div>
          </div>

          <button
            type="submit"
            className="btn-primary auth-submit-btn"
            disabled={loading}
          >
            {loading ? (
              <span>Signing In...</span>
            ) : (
              <>
                <span>Sign In</span>
                <ArrowRight size={17} />
              </>
            )}
          </button>
        </form>

        <div className="auth-footer">
          <span>Don't have an account?</span>
          <Link to="/register" className="auth-link">
            Create account
          </Link>
        </div>
      </div>
    </div>
  );
};
