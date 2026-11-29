import React, { useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { bidService } from '../services/bidService';
import { useAuth } from '../hooks/useAuth';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import { StatusBadge } from '../components/StatusBadge';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { formatCurrency, formatDateTime } from '../utils/formatters';
import { Shield, PlusCircle, Play, StopCircle, ExternalLink, AlertCircle, CheckCircle, Edit3, Trash2 } from 'lucide-react';

export const MyAuctions = () => {
  const { user } = useAuth();
  const [auctions, setAuctions] = useState([]);
  const [bidCounts, setBidCounts] = useState({});
  const [loading, setLoading] = useState(true);
  const [actionLoadingId, setActionLoadingId] = useState(null);
  const [error, setError] = useState('');
  const [msg, setMsg] = useState('');

  const fetchMyAuctions = useCallback(async () => {
    if (!user?.userId) return;
    try {
      let mine;
      try {
        mine = await auctionService.getAuctionsBySeller(user.userId);
      } catch (e) {
        const all = await auctionService.getAllAuctions();
        mine = (all || []).filter(
          (a) => Number(a.sellerId) === Number(user.userId)
        );
      }
      const list = mine || [];
      setAuctions(list);

      const countsEntries = await Promise.all(
        list.map(async (a) => {
          try {
            const auctionBids = await bidService.getAuctionBids(a.id);
            return [a.id, (auctionBids || []).length];
          } catch {
            return [a.id, 0];
          }
        })
      );
      setBidCounts(Object.fromEntries(countsEntries));
      setError('');
    } catch (err) {
      console.error('Failed to load my auctions:', err);
      setError('Could not fetch auctions from Auction Service.');
    } finally {
      setLoading(false);
    }
  }, [user?.userId]);

  React.useEffect(() => {
    setAuctions([]);
    setBidCounts({});
    setError('');
    setMsg('');
    setLoading(Boolean(user?.userId));
  }, [user?.userId]);

  usePeriodicRefresh(fetchMyAuctions, 4000, Boolean(user?.userId));

  const handleStart = async (id) => {
    try {
      setActionLoadingId(id);
      setError('');
      setMsg('');
      await auctionService.startAuction(id);
      setMsg(`Auction #${id} has been started!`);
      await fetchMyAuctions();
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
      setMsg(`Auction #${id} closed and clearance finalized!`);
      await fetchMyAuctions();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to close auction #${id}`);
    } finally {
      setActionLoadingId(null);
    }
  };

  const handleDelete = async (id, itemName) => {
    if (!window.confirm(`Are you sure you want to delete auction #${id} (${itemName || 'item'})? This action cannot be undone.`)) {
      return;
    }
    try {
      setActionLoadingId(id);
      setError('');
      setMsg('');
      await auctionService.deleteAuction(id);
      setMsg(`Auction #${id} was deleted successfully.`);
      await fetchMyAuctions();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to delete auction #${id}`);
    } finally {
      setActionLoadingId(null);
    }
  };

  return (
    <div className="page-container">
      <div className="page-header-box">
        <div className="header-title-wrap">
          <Shield className="header-icon" size={26} />
          <div>
            <h1 className="page-title">My Auction Listings</h1>
            <p className="page-subtitle">
              Manage your listed items, lifecycle state, and clearance clearance
            </p>
          </div>
        </div>

        <Link to="/create-auction" className="btn-primary">
          <PlusCircle size={16} />
          <span>New Auction</span>
        </Link>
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

      {loading && auctions.length === 0 ? (
        <LoadingSpinner message="Retrieving your auction listings..." />
      ) : auctions.length === 0 ? (
        <div className="empty-state">
          <div className="empty-icon-wrap">
            <Shield size={32} />
          </div>
          <h3>No auctions listed yet</h3>
          <p>You haven't listed any auctions on the BidVelocity Marketplace.</p>
          <Link to="/create-auction" className="btn-primary" style={{ marginTop: '1rem' }}>
            <PlusCircle size={16} /> Create Your First Auction
          </Link>
        </div>
      ) : (
        <div className="table-card">
          <div className="table-responsive">
            <table className="standard-table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Item Name</th>
                  <th>Status</th>
                  <th>Starting Price</th>
                  <th>Current Bid</th>
                  <th>Total Bids</th>
                  <th>Ends At</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {auctions.map((a) => {
                  const isEligibleDelete = a.status !== 'ACTIVE' && a.highestBidder == null && Number(a.currentHighestBid || 0) <= Number(a.startingPrice || 0);
                  return (
                    <tr key={a.id}>
                      <td className="code-text">#{a.id}</td>
                      <td>
                        <span className="font-semibold">{a.itemName}</span>
                      </td>
                      <td>
                        <StatusBadge status={a.status} />
                      </td>
                      <td>{formatCurrency(a.startingPrice)}</td>
                      <td className="text-primary-gradient font-semibold">
                        {formatCurrency(a.currentHighestBid || a.startingPrice)}
                      </td>
                      <td>
                        <span className="code-text">{bidCounts[a.id] ?? 0}</span>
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
                                <span>Edit</span>
                              </Link>
                              <button
                                onClick={() => handleStart(a.id)}
                                disabled={actionLoadingId === a.id}
                                className="btn-action-start"
                                title="Start Auction"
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
                              title="Close Auction"
                            >
                              <StopCircle size={13} />
                              <span>Close</span>
                            </button>
                          )}

                          {isEligibleDelete && (
                            <button
                              onClick={() => handleDelete(a.id, a.itemName)}
                              disabled={actionLoadingId === a.id}
                              className="btn-table-action text-danger"
                              title="Delete Auction"
                              style={{ borderColor: 'rgba(239, 68, 68, 0.3)' }}
                            >
                              <Trash2 size={13} />
                              <span>Delete</span>
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
};
