import React, { useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { bidService } from '../services/bidService';
import { paymentService } from '../services/paymentService';
import { useAuth } from '../hooks/useAuth';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { StatusBadge } from '../components/StatusBadge';
import { formatCurrency, formatDateTime } from '../utils/formatters';
import {
  Gavel,
  TrendingUp,
  CreditCard,
  PlusCircle,
  History,
  Shield,
  ArrowRight,
  Sparkles,
} from 'lucide-react';

export const Dashboard = () => {
  const { user } = useAuth();
  const [stats, setStats] = useState({
    activeAuctions: 0,
    myBids: 0,
    myAuctions: 0,
    myPayments: 0,
  });
  const [recentAuctions, setRecentAuctions] = useState([]);
  const [loading, setLoading] = useState(true);

  const fetchDashboardData = useCallback(async () => {
    try {
      const allAuctions = await auctionService.getAllAuctions();
      const active = (allAuctions || []).filter((a) => a.status === 'ACTIVE').length;
      const mine = (allAuctions || []).filter(
        (a) => user?.userId && Number(a.sellerId) === Number(user.userId)
      );

      let bidsCount = 0;
      if (user?.userId) {
        try {
          const userBids = await bidService.getBidsByBidder(user.userId);
          bidsCount = (userBids || []).length;
        } catch {}
      }

      let paymentsCount = 0;
      if (user?.userId) {
        try {
          const userPayments = await paymentService.getPaymentsByWinner(user.userId);
          paymentsCount = (userPayments || []).length;
        } catch {}
      }

      setStats({
        activeAuctions: active,
        myBids: bidsCount,
        myAuctions: mine.length,
        myPayments: paymentsCount,
      });

      setRecentAuctions((allAuctions || []).slice(0, 4));
    } catch (err) {
      console.error('Failed to fetch dashboard metrics:', err);
    } finally {
      setLoading(false);
    }
  }, [user?.userId]);

  React.useEffect(() => {
    setStats({ activeAuctions: 0, myBids: 0, myAuctions: 0, myPayments: 0 });
    setRecentAuctions([]);
    setLoading(true);
  }, [user?.userId]);

  usePeriodicRefresh(fetchDashboardData, 4000, Boolean(user?.userId));

  if (loading && recentAuctions.length === 0) {
    return <LoadingSpinner message="Calculating clearance metrics..." size="large" />;
  }

  return (
    <div className="page-container">
      {/* Welcome Banner */}
      <div className="dashboard-banner">
        <div className="banner-content">
          <div className="banner-pill">
            <Sparkles size={14} />
            <span>Real-Time Clearance Hub</span>
          </div>
          <h1 className="banner-title">
            Welcome back, <span className="gradient-text">{user?.username}</span>!
          </h1>
          <p className="banner-desc">
            Monitor real-time bidding velocity, active clearance auctions, and transaction settlements.
          </p>
        </div>

        <div className="banner-actions">
          <Link to="/auctions" className="btn-primary">
            <Gavel size={16} />
            <span>Marketplace</span>
          </Link>
          <Link to="/create-auction" className="btn-secondary">
            <PlusCircle size={16} />
            <span>Create Listing</span>
          </Link>
        </div>
      </div>

      {/* Metric Cards Grid */}
      <div className="metrics-grid">
        <div className="dashboard-metric-card">
          <div className="card-top">
            <span className="card-lbl">Live Marketplace Auctions</span>
            <div className="card-icon-wrap icon-indigo">
              <Gavel size={20} />
            </div>
          </div>
          <div className="card-val">{stats.activeAuctions}</div>
          <Link to="/auctions" className="card-link">
            <span>Browse Active</span>
            <ArrowRight size={14} />
          </Link>
        </div>

        <div className="dashboard-metric-card">
          <div className="card-top">
            <span className="card-lbl">Bids Placed by You</span>
            <div className="card-icon-wrap icon-emerald">
              <History size={20} />
            </div>
          </div>
          <div className="card-val">{stats.myBids}</div>
          <Link to="/my-bids" className="card-link">
            <span>View Bidding Log</span>
            <ArrowRight size={14} />
          </Link>
        </div>

        <div className="dashboard-metric-card">
          <div className="card-top">
            <span className="card-lbl">Your Listed Auctions</span>
            <div className="card-icon-wrap icon-violet">
              <Shield size={20} />
            </div>
          </div>
          <div className="card-val">{stats.myAuctions}</div>
          <Link to="/my-auctions" className="card-link">
            <span>Manage Listings</span>
            <ArrowRight size={14} />
          </Link>
        </div>

        <div className="dashboard-metric-card">
          <div className="card-top">
            <span className="card-lbl">Settlements & Won</span>
            <div className="card-icon-wrap icon-amber">
              <CreditCard size={20} />
            </div>
          </div>
          <div className="card-val">{stats.myPayments}</div>
          <Link to="/payments" className="card-link">
            <span>Clearance History</span>
            <ArrowRight size={14} />
          </Link>
        </div>
      </div>

      {/* Featured / Recent Auctions Section */}
      <div className="dashboard-section">
        <div className="section-title-row">
          <div className="title-with-icon">
            <TrendingUp size={18} />
            <h2>Live Marketplace Activity</h2>
          </div>
          <Link to="/auctions" className="link-inline">
            View All Auctions →
          </Link>
        </div>

        <div className="table-card">
          <div className="table-responsive">
            <table className="standard-table">
              <thead>
                <tr>
                  <th>Item</th>
                  <th>Status</th>
                  <th>Current Highest Bid</th>
                  <th>Starting Price</th>
                  <th>Closes At</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {recentAuctions.map((a) => (
                  <tr key={a.id}>
                    <td>
                      <span className="font-semibold">{a.itemName}</span>
                    </td>
                    <td>
                      <StatusBadge status={a.status} />
                    </td>
                    <td className="amount-cell text-primary-gradient">
                      {formatCurrency(a.currentHighestBid || a.startingPrice)}
                    </td>
                    <td>{formatCurrency(a.startingPrice)}</td>
                    <td>{formatDateTime(a.endTime)}</td>
                    <td>
                      <Link to={`/auctions/${a.id}`} className="btn-table-action">
                        <span>Details</span>
                        <ArrowRight size={13} />
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </div>
  );
};
