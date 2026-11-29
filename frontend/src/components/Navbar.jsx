import React from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import {
  Gavel,
  LayoutDashboard,
  PlusCircle,
  History,
  CreditCard,
  LogOut,
  LogIn,
  UserPlus,
  Shield,
  ShieldAlert,
} from 'lucide-react';

export const Navbar = () => {
  const { user, isAuthenticated, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/login', { replace: true });
  };

  const role = (user?.role || '').toUpperCase();
  const isAdmin = role === 'ADMIN';
  const isSeller = role === 'SELLER';
  const isBidder = role === 'BIDDER';

  return (
    <header className="navbar-container">
      <div className="navbar-inner">
        {/* Brand */}
        <Link to="/" className="brand-logo">
          <div className="brand-icon-wrapper">
            <Gavel className="brand-icon" size={22} />
          </div>
          <div className="brand-text-wrapper">
            <span className="brand-title">BidVelocity</span>
            <span className="brand-badge">Marketplace</span>
          </div>
        </Link>

        {/* Nav Links */}
        <nav className="nav-links">
          <NavLink
            to="/auctions"
            className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
          >
            <Gavel size={16} />
            <span>Auctions</span>
          </NavLink>

          {isAuthenticated && isBidder && (
            <>
              <NavLink
                to="/dashboard"
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              >
                <LayoutDashboard size={16} />
                <span>Dashboard</span>
              </NavLink>

              <NavLink
                to="/my-bids"
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              >
                <History size={16} />
                <span>My Bids</span>
              </NavLink>

              <NavLink
                to="/my-auctions"
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              >
                <Shield size={16} />
                <span>My Auctions</span>
              </NavLink>

              <NavLink
                to="/payments"
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              >
                <CreditCard size={16} />
                <span>Payments</span>
              </NavLink>

              <NavLink
                to="/create-auction"
                className={({ isActive }) => `nav-link create-btn ${isActive ? 'active' : ''}`}
              >
                <PlusCircle size={16} />
                <span>Create Auction</span>
              </NavLink>
            </>
          )}

          {isAuthenticated && isSeller && (
            <>
              <NavLink
                to="/my-auctions"
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              >
                <Shield size={16} />
                <span>My Auctions</span>
              </NavLink>

              <NavLink
                to="/create-auction"
                className={({ isActive }) => `nav-link create-btn ${isActive ? 'active' : ''}`}
              >
                <PlusCircle size={16} />
                <span>Create Auction</span>
              </NavLink>
            </>
          )}

          {isAuthenticated && isAdmin && (
            <>
              <NavLink
                to="/admin"
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
                style={{ color: '#f59e0b' }}
              >
                <ShieldAlert size={16} />
                <span>Admin</span>
              </NavLink>

              <NavLink
                to="/create-auction"
                className={({ isActive }) => `nav-link create-btn ${isActive ? 'active' : ''}`}
              >
                <PlusCircle size={16} />
                <span>Create Auction</span>
              </NavLink>
            </>
          )}
        </nav>

        {/* Auth / Profile Area */}
        <div className="navbar-actions">
          {isAuthenticated ? (
            <div className="user-profile-bar">
              <div className="user-info">
                <span className="user-name">{user?.username}</span>
                <span className="user-role-pill">{user?.role || 'BIDDER'}</span>
              </div>
              <button
                onClick={handleLogout}
                className="btn-logout"
                title="Logout"
                aria-label="Logout"
              >
                <LogOut size={16} />
                <span className="logout-text">Exit</span>
              </button>
            </div>
          ) : (
            <div className="auth-buttons">
              <Link to="/login" className="btn-secondary-sm">
                <LogIn size={15} />
                <span>Sign In</span>
              </Link>
              <Link to="/register" className="btn-primary-sm">
                <UserPlus size={15} />
                <span>Register</span>
              </Link>
            </div>
          )}
        </div>
      </div>
    </header>
  );
};
