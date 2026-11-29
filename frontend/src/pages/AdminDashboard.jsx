import React, { useState, useEffect, useCallback } from 'react';
import { Link, Navigate } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { authService } from '../services/authService';
import { bidService } from '../services/bidService';
import { paymentService } from '../services/paymentService';
import { useAuth } from '../hooks/useAuth';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import { StatusBadge } from '../components/StatusBadge';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { formatCurrency, formatDateTime } from '../utils/formatters';
import {
  ShieldAlert,
  Play,
  StopCircle,
  Trash2,
  Edit3,
  ExternalLink,
  AlertCircle,
  CheckCircle,
  Layers,
  Activity,
  DollarSign,
  CreditCard,
  RefreshCw,
  Users,
  Gavel
} from 'lucide-react';

export const AdminDashboard = () => {
  const { user, isAuthenticated, loading: authLoading } = useAuth();
  const [auctions, setAuctions] = useState([]);
  const [usersCount, setUsersCount] = useState(0);
  const [bidsCount, setBidsCount] = useState(0);
  const [paymentsCount, setPaymentsCount] = useState(0);
  const [loading, setLoading] = useState(true);
  const [actionLoadingId, setActionLoadingId] = useState(null);
  const [error, setError] = useState('');
  const [msg, setMsg] = useState('');

  const isAdmin = user?.role === 'ADMIN';

  const fetchData = useCallback(async () => {
    if (!isAdmin) return;
    try {
      const [auctionData, adminUsers, allBids, allPayments] = await Promise.all([
        auctionService.getAllAuctions(),
        authService.getAdminUsers().catch(() => []),
        bidService.getAllBidsForAdmin().catch(() => []),
        paymentService.getAllPaymentsForAdmin().catch(() => []),
      ]);
      setAuctions(auctionData || []);
      setUsersCount((adminUsers || []).length);
      setBidsCount((allBids || []).length);
      setPaymentsCount((allPayments || []).length);
      setError('');
    } catch (err) {
      console.error('Failed to load admin data:', err);
      setError('Could not retrieve administrative records from Gateway.');
    } finally {
      setLoading(false);
    }
  }, [isAdmin]);

  useEffect(() => {
    if (isAdmin) {
      fetchData();
    }
  }, [isAdmin, fetchData]);

  usePeriodicRefresh(fetchData, 5000, Boolean(isAdmin));

  if (authLoading) {
    return <LoadingSpinner message="Checking permissions..." />;
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  if (!isAdmin) {
    return (
      <div className="page-container">
        <div className="error-card">
          <ShieldAlert size={36} color="#f43f5e" />
          <h2>403 — Access Denied</h2>
          <p>Only administrators can access the marketplace administration console.</p>
          <Link to="/dashboard" className="btn-secondary">
            Return to Dashboard
          </Link>
        </div>
      </div>
    );
  }

  const handleStart = async (id) => {
    try {
      setActionLoadingId(id);
      setError('');
      setMsg('');
      await auctionService.startAuction(id);
      setMsg(`Auction #${id} forcibly started by administrator!`);
      await fetchData();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to start auction #${id}`);
    } finally {
      setActionLoadingId(null);
    }
  };

  const handleClose = async (id) => {
    try {
      setActionLoadingId(id);
      setError('');
      setMsg('');
      await auctionService.closeAuction(id);
      setMsg(`Auction #${id} forcibly closed and cleared by administrator!`);
      await fetchData();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to close auction #${id}`);
    } finally {
      setActionLoadingId(null);
    }
  };

  const handleDelete = async (id) => {
    if (!window.confirm(`Are you sure you want to delete auction #${id}?`)) return;
    try {
      setActionLoadingId(id);
      setError('');
      setMsg('');
      await auctionService.deleteAuction(id);
      setMsg(`Auction #${id} successfully removed from the marketplace.`);
      await fetchData();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to delete auction #${id}`);
    } finally {
      setActionLoadingId(null);
    }
  };

  const activeCount = auctions.filter((a) => a.status === 'ACTIVE').length;
  const closedCount = auctions.filter((a) => a.status === 'CLOSED').length;
  const totalVolume = auctions.reduce((acc, a) => {
    const val = Number(a.currentHighestBid || a.startingPrice || 0);
    return acc + val;
  }, 0);

  return (
    <div className="page-container">
      <div className="page-header-box">
        <div className="header-title-wrap">
          <ShieldAlert className="header-icon text-warning" size={28} />
          <div>
            <h1 className="page-title">Marketplace Administration</h1>
            <p className="page-subtitle">
              Global clearance supervision, auction lifecycle control, and system metrics
            </p>
          </div>
        </div>
        <button onClick={fetchData} className="btn-secondary" title="Refresh records">
          <RefreshCw size={14} />
          <span>Refresh</span>
        </button>
      </div>

      {error && (
        <div className="alert-error" style={{ marginBottom: '1.5rem' }}>
          <AlertCircle size={18} />
          <span>{error}</span>
        </div>
      )}

      {msg && (
        <div className="alert-success" style={{ marginBottom: '1.5rem' }}>
          <CheckCircle size={18} />
          <span>{msg}</span>
        </div>
      )}

      {/* Metric Cards */}
      <div className="stats-grid" style={{ marginBottom: '2rem' }}>
        <div className="stat-card">
          <div className="stat-icon-wrap bg-primary-subtle">
            <Users size={22} className="text-primary" />
          </div>
          <div>
            <div className="stat-label">Total Users</div>
            <div className="stat-value">{usersCount}</div>
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-icon-wrap bg-primary-subtle">
            <Layers size={22} className="text-primary" />
          </div>
          <div>
            <div className="stat-label">Total Auctions</div>
            <div className="stat-value">{auctions.length}</div>
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-icon-wrap bg-success-subtle">
            <Activity size={22} className="text-success" />
          </div>
          <div>
            <div className="stat-label">Active Auctions</div>
            <div className="stat-value">{activeCount}</div>
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-icon-wrap bg-info-subtle">
            <CheckCircle size={22} className="text-info" />
          </div>
          <div>
            <div className="stat-label">Completed Auctions</div>
            <div className="stat-value">{closedCount}</div>
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-icon-wrap bg-warning-subtle">
            <Gavel size={22} className="text-warning" />
          </div>
          <div>
            <div className="stat-label">Total Bids</div>
            <div className="stat-value">{bidsCount}</div>
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-icon-wrap bg-info-subtle">
            <CreditCard size={22} className="text-info" />
          </div>
          <div>
            <div className="stat-label">Total Payments</div>
            <div className="stat-value">{paymentsCount}</div>
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-icon-wrap bg-warning-subtle">
            <DollarSign size={22} className="text-warning" />
          </div>
          <div>
            <div className="stat-label">Marketplace Value</div>
            <div className="stat-value">{formatCurrency(totalVolume)}</div>
          </div>
        </div>
      </div>

      {/* Auctions Table */}
      <div className="table-card">
        <div className="table-header-bar" style={{ padding: '1rem 1.5rem', borderBottom: '1px solid var(--border)' }}>
          <h3 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 600 }}>All Marketplace Auctions</h3>
        </div>
        {loading && auctions.length === 0 ? (
          <LoadingSpinner message="Loading marketplace records..." />
        ) : (
          <div className="table-responsive">
            <table className="standard-table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Item Name</th>
                  <th>Seller</th>
                  <th>Status</th>
                  <th>Highest Bid</th>
                  <th>Winner / Highest Bidder</th>
                  <th>Ends At</th>
                  <th>Admin Actions</th>
                </tr>
              </thead>
              <tbody>
                {auctions.map((a) => (
                  <tr key={a.id}>
                    <td className="code-text">#{a.id}</td>
                    <td>
                      <span className="font-semibold">{a.itemName}</span>
                    </td>
                    <td>
                      <span className="code-text">User #{a.sellerId}</span>
                    </td>
                    <td>
                      <StatusBadge status={a.status} />
                    </td>
                    <td className="text-primary-gradient font-semibold">
                      {formatCurrency(a.currentHighestBid || a.startingPrice)}
                    </td>
                    <td>
                      {a.highestBidder ? (
                        <span className="code-text">User #{a.highestBidder}</span>
                      ) : (
                        <span className="text-muted-sm">No bids</span>
                      )}
                    </td>
                    <td>{formatDateTime(a.endTime)}</td>
                    <td>
                      <div className="action-buttons-cell">
                        <Link
                          to={`/auctions/${a.id}`}
                          className="btn-table-action"
                          title="View Details"
                        >
                          <span>View</span>
                          <ExternalLink size={13} />
                        </Link>

                        {a.status === 'UPCOMING' && (
                          <>
                            <Link
                              to={`/edit-auction/${a.id}`}
                              className="btn-table-action"
                              title="Edit Auction"
                            >
                              <Edit3 size={13} />
                            </Link>
                            <button
                              onClick={() => handleStart(a.id)}
                              disabled={actionLoadingId === a.id}
                              className="btn-action-start"
                              title="Force Start"
                            >
                              <Play size={13} />
                              <span>Start</span>
                            </button>
                          </>
                        )}

                        {a.status === 'ACTIVE' && (
                          <button
                            onClick={() => handleClose(a.id)}
                            disabled={actionLoadingId === a.id}
                            className="btn-action-close"
                            title="Force Close"
                          >
                            <StopCircle size={13} />
                            <span>Close</span>
                          </button>
                        )}

                        <button
                          onClick={() => handleDelete(a.id)}
                          disabled={actionLoadingId === a.id}
                          className="btn-table-action text-danger"
                          title="Delete Auction"
                          style={{ borderColor: 'rgba(239, 68, 68, 0.3)' }}
                        >
                          <Trash2 size={13} />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
};
