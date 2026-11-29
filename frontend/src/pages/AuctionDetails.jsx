import React, { useState, useEffect, useCallback } from 'react';
import { useParams, useNavigate, Link } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { bidService } from '../services/bidService';
import { paymentService } from '../services/paymentService';
import { StatusBadge } from '../components/StatusBadge';
import { AuctionImage } from '../components/AuctionImage';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useAuth } from '../hooks/useAuth';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import {
  formatCurrency,
  formatDateTime,
  formatTimeOnly,
  getTimeRemaining,
  maskBidderId,
} from '../utils/formatters';
import {
  Clock,
  Tag,
  TrendingUp,
  UserCheck,
  ShieldAlert,
  ArrowLeft,
  CheckCircle,
  AlertCircle,
  Play,
  StopCircle,
  CreditCard,
  History,
  Lock,
  Sparkles,
  Edit3,
  Trash2,
} from 'lucide-react';

export const AuctionDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();
  const { user, isAuthenticated } = useAuth();

  const [auction, setAuction] = useState(null);
  const [bids, setBids] = useState([]);
  const [payments, setPayments] = useState([]);
  const [bidAmount, setBidAmount] = useState('');
  const [loading, setLoading] = useState(true);
  const [submittingBid, setSubmittingBid] = useState(false);
  const [actionLoading, setActionLoading] = useState(false);
  const [payingLoading, setPayingLoading] = useState(false);
  const [error, setError] = useState('');
  const [successMsg, setSuccessMsg] = useState('');

  const fetchAuctionData = useCallback(async () => {
    if (!id) return;
    try {
      const data = await auctionService.getAuctionById(id);
      setAuction(data);

      // Fetch bid history only for authenticated sessions
      if (isAuthenticated) {
        try {
          const bidsData = await bidService.getAuctionBids(id);
          setBids(bidsData || []);
        } catch {
          // Keep current bids empty if unavailable
        }
      } else {
        setBids([]);
      }

      // If closed, fetch existing payment records only for the winner or ADMIN
      const canViewAuctionPayments =
        isAuthenticated &&
        data.status === 'CLOSED' &&
        (user?.role === 'ADMIN' ||
          (user?.userId && data.highestBidder && Number(user.userId) === Number(data.highestBidder)));

      if (canViewAuctionPayments) {
        try {
          const pmts = await paymentService.getPaymentsByAuction(id);
          setPayments(pmts || []);
        } catch {
          setPayments([]);
        }
      } else {
        setPayments([]);
      }
    } catch (err) {
      console.error('Error fetching auction details:', err);
      setError(
        err.response?.data?.error ||
          err.response?.data?.message ||
          'Failed to load auction. It may not exist.'
      );
    } finally {
      setLoading(false);
    }
  }, [id, isAuthenticated, user?.userId, user?.role]);

  // Periodic refresh every 3 seconds for real-time bid & status updates (Phase 20)
  usePeriodicRefresh(fetchAuctionData, 3000, Boolean(id));

  // Determine roles and states
  const isSeller = Boolean(user && auction && Number(user.userId) === Number(auction.sellerId));
  const isSellerRole = (user?.role || '').toUpperCase() === 'SELLER';
  const isAdmin = user?.role === 'ADMIN';
  const canManage = isSeller || isAdmin;
  const isEligibleForDelete = Boolean(
    auction &&
      auction.status !== 'ACTIVE' &&
      auction.highestBidder == null &&
      Number(auction.currentHighestBid || 0) <= Number(auction.startingPrice || 0)
  );
  const isHighestBidder = Boolean(
    user && auction && auction.highestBidder && Number(user.userId) === Number(auction.highestBidder)
  );
  const isWonByCurrentUser = auction?.status === 'CLOSED' && isHighestBidder;

  const currentBidPrice = Number(auction?.currentHighestBid ?? auction?.startingPrice ?? 0);
  const MIN_BID_INCREMENT = 1000;
  const minRequiredBid = currentBidPrice + MIN_BID_INCREMENT;
  const timeInfo = auction ? getTimeRemaining(auction.endTime) : { text: '' };

  // Handle placing a bid
  const handlePlaceBid = async (e) => {
    e.preventDefault();
    setError('');
    setSuccessMsg('');

    if (!isAuthenticated) {
      navigate('/login', { state: { from: { pathname: `/auctions/${id}` } } });
      return;
    }

    if (isSeller) {
      setError('You are the seller and cannot bid on your own auction.');
      return;
    }

    const numericAmount = parseFloat(bidAmount);
    if (isNaN(numericAmount) || numericAmount < minRequiredBid) {
      setError(
        `Bid must be at least ${formatCurrency(minRequiredBid)} (minimum ₹1,000 increment above ${formatCurrency(currentBidPrice)}).`
      );
      return;
    }

    try {
      setSubmittingBid(true);
      await bidService.placeBid({
        auctionId: Number(id),
        bidderId: Number(user.userId),
        amount: numericAmount,
      });

      setSuccessMsg(`Bid of ${formatCurrency(numericAmount)} placed successfully!`);
      setBidAmount('');
      // Immediately refresh data
      await fetchAuctionData();
    } catch (err) {
      console.error('Failed to place bid:', err);
      const msg =
        err.response?.data?.error ||
        err.response?.data?.message ||
        'Failed to place bid. Please try again.';
      setError(msg);
    } finally {
      setSubmittingBid(false);
    }
  };

  // Handle Start Auction (Seller only)
  const handleStartAuction = async () => {
    try {
      setActionLoading(true);
      setError('');
      await auctionService.startAuction(id);
      setSuccessMsg('Auction started successfully!');
      await fetchAuctionData();
    } catch (err) {
      setError(err.response?.data?.error || 'Failed to start auction.');
    } finally {
      setActionLoading(false);
    }
  };

  // Handle Close Auction (Seller only)
  const handleCloseAuction = async () => {
    try {
      setActionLoading(true);
      setError('');
      await auctionService.closeAuction(id);
      setSuccessMsg('Auction closed and clearance finalized!');
      await fetchAuctionData();
    } catch (err) {
      setError(err.response?.data?.error || 'Failed to close auction.');
    } finally {
      setActionLoading(false);
    }
  };

  // Handle Delete Auction (Seller or Admin)
  const handleDeleteAuction = async () => {
    if (!window.confirm(`Are you sure you want to delete auction #${id} (${auction?.itemName})? This action cannot be undone.`)) {
      return;
    }
    try {
      setActionLoading(true);
      setError('');
      await auctionService.deleteAuction(id);
      navigate('/auctions', { replace: true });
    } catch (err) {
      setError(err.response?.data?.error || err.response?.data?.message || 'Failed to delete auction.');
      setActionLoading(false);
    }
  };

  // Handle Winner Payment Clearance (processes existing PENDING payment if present)
  const handleProcessPayment = async (outcome = 'SUCCESS') => {
    if (!isWonByCurrentUser) return;
    try {
      setPayingLoading(true);
      setError('');
      setSuccessMsg('');

      const existingSuccessful = payments.find((p) => p.paymentStatus === 'SUCCESS');
      if (existingSuccessful) {
        setSuccessMsg(
          `Payment already cleared! Transaction Ref: ${existingSuccessful.transactionReference}. Status: ${existingSuccessful.paymentStatus}`
        );
        return;
      }

      let targetPayment = payments.find((p) => p.paymentStatus === 'PENDING');
      if (!targetPayment) {
        // Fallback: retrieve latest auction payments first in case polling hasn't refreshed yet
        try {
          const latestPayments = await paymentService.getPaymentsByAuction(id);
          setPayments(latestPayments || []);
          const latestSuccess = (latestPayments || []).find((p) => p.paymentStatus === 'SUCCESS');
          if (latestSuccess) {
            setSuccessMsg(
              `Payment already cleared! Transaction Ref: ${latestSuccess.transactionReference}. Status: ${latestSuccess.paymentStatus}`
            );
            return;
          }
          targetPayment = (latestPayments || []).find((p) => p.paymentStatus === 'PENDING');
        } catch {
          // Proceed to create only if none exists
        }
      }

      if (!targetPayment) {
        const paymentReq = {
          auctionId: Number(id),
          winnerId: Number(user.userId),
          amount: Number(auction.currentHighestBid),
        };
        targetPayment = await paymentService.createPayment(paymentReq);
      }

      const processed = await paymentService.processPayment(targetPayment.id, outcome);
      if (processed.paymentStatus === 'SUCCESS') {
        setSuccessMsg(
          `Payment cleared! Transaction Ref: ${processed.transactionReference}. Status: ${processed.paymentStatus}`
        );
      } else {
        setError(
          `Payment attempt failed (Ref: ${processed.transactionReference}). You can retry clearance below.`
        );
      }
      await fetchAuctionData();
    } catch (err) {
      console.error('Payment clearance failed:', err);
      setError(
        err.response?.data?.error ||
          'Payment processing failed. Please verify with payment gateway.'
      );
    } finally {
      setPayingLoading(false);
    }
  };

  if (loading && !auction) {
    return <LoadingSpinner message="Retrieving real-time auction details..." size="large" />;
  }

  if (error && !auction) {
    return (
      <div className="page-container">
        <div className="error-card">
          <AlertCircle size={36} color="#ef4444" />
          <h2>Unable to Load Auction</h2>
          <p>{error}</p>
          <Link to="/auctions" className="btn-secondary">
            <ArrowLeft size={16} /> Return to Marketplace
          </Link>
        </div>
      </div>
    );
  }

  const existingSuccessfulPayment = payments.find((p) => p.paymentStatus === 'SUCCESS');
  const existingPendingPayment = payments.find((p) => p.paymentStatus === 'PENDING');
  const existingFailedPayment = payments.find((p) => p.paymentStatus === 'FAILED');

  return (
    <div className="page-container">
      {/* Back Button */}
      <div className="back-nav-bar">
        <Link to="/auctions" className="back-link">
          <ArrowLeft size={16} />
          <span>Back to Auctions</span>
        </Link>
      </div>

      {/* Notifications */}
      {error && (
        <div className="alert-error" style={{ marginBottom: '1.5rem' }}>
          <AlertCircle size={18} />
          <span>{error}</span>
        </div>
      )}

      {successMsg && (
        <div className="alert-success" style={{ marginBottom: '1.5rem' }}>
          <CheckCircle size={18} />
          <span>{successMsg}</span>
        </div>
      )}

      {/* Winner Clearance Banner */}
      {isWonByCurrentUser && (
        <div className="winner-clearance-banner">
          <div className="winner-content">
            <div className="winner-badge">
              <Sparkles size={16} />
              <span>Winning Clearance Notice</span>
            </div>
            <h2 className="winner-title">🎉 Congratulations! You won this auction!</h2>
            <p className="winner-text">
              Final winning bid:{' '}
              <strong>{formatCurrency(auction.currentHighestBid)}</strong>.
              {existingSuccessfulPayment
                ? ` Payment cleared with Transaction Reference: ${existingSuccessfulPayment.transactionReference}.`
                : ' Please complete settlement clearance below.'}
            </p>
          </div>

              <div className="winner-action">
            {existingSuccessfulPayment ? (
              <div className="paid-badge">
                <CheckCircle size={18} />
                <span>PAYMENT CLEARED (SUCCESS)</span>
              </div>
            ) : (
              <div style={{ display: 'flex', gap: '0.75rem', flexWrap: 'wrap', alignItems: 'center' }}>
                <button
                  onClick={() => handleProcessPayment('SUCCESS')}
                  disabled={payingLoading}
                  className="btn-pay-clearance"
                >
                  <CreditCard size={18} />
                  <span>
                    {payingLoading
                      ? 'Processing Clearance...'
                      : existingPendingPayment
                        ? `Pay Pending Clearance (${formatCurrency(existingPendingPayment.amount)})`
                        : existingFailedPayment
                          ? `Retry Clearance Payment (${formatCurrency(auction.currentHighestBid)})`
                          : `Pay Clearance Amount (${formatCurrency(auction.currentHighestBid)})`}
                  </span>
                </button>
                <Link to="/payments" className="btn-secondary">
                  View Payments
                </Link>
              </div>
            )}
          </div>
        </div>
      )}

      {/* Main Grid: Details + Bidding Console */}
      <div className="auction-detail-layout">
        {/* Left Column: Specifications & Meta */}
        <div className="auction-main-card">
          <div className="auction-header-row">
            <div>
              <div className="detail-status-row">
                <StatusBadge status={auction.status} />
                <span className="auction-id-tag">Auction #{auction.id}</span>
              </div>
              <h1 className="auction-title-lg">{auction.itemName}</h1>
            </div>

            {/* Seller & Admin Controls */}
            {canManage && (
              <div className="seller-control-panel">
                <span className="seller-badge">{isAdmin && !isSeller ? 'Admin Mode' : 'Seller Mode'}</span>
                {auction.status === 'UPCOMING' && (
                  <>
                    <Link
                      to={`/edit-auction/${auction.id}`}
                      className="btn-table-action"
                      style={{ padding: '0.45rem 0.85rem', display: 'inline-flex', alignItems: 'center', gap: '0.35rem' }}
                      title="Edit Auction"
                    >
                      <Edit3 size={15} />
                      <span>Edit</span>
                    </Link>
                    <button
                      onClick={handleStartAuction}
                      disabled={actionLoading}
                      className="btn-start-auction"
                    >
                      <Play size={15} />
                      <span>Start Auction</span>
                    </button>
                  </>
                )}
                {auction.status === 'ACTIVE' && (
                  <button
                    onClick={handleCloseAuction}
                    disabled={actionLoading}
                    className="btn-close-auction"
                  >
                    <StopCircle size={15} />
                    <span>Close Auction</span>
                  </button>
                )}
                {isEligibleForDelete && (
                  <button
                    onClick={handleDeleteAuction}
                    disabled={actionLoading}
                    className="btn-table-action text-danger"
                    style={{ borderColor: 'rgba(239, 68, 68, 0.4)', padding: '0.45rem 0.85rem' }}
                    title="Delete Auction"
                  >
                    <Trash2 size={15} />
                    <span>Delete</span>
                  </button>
                )}
              </div>
            )}
          </div>

          <AuctionImage itemName={auction.itemName} imageUrl={auction.imageUrl} height={240} />

          <p className="auction-description-text">{auction.description}</p>

          {/* Key Metrics Grid */}
          <div className="metrics-spec-grid">
            <div className="metric-box highlight-box">
              <span className="metric-lbl">
                <TrendingUp size={15} />
                Current Bid
              </span>
              <span className="metric-val text-primary-gradient">
                {formatCurrency(currentBidPrice)}
              </span>
            </div>

            <div className="metric-box">
              <span className="metric-lbl">
                <Tag size={15} />
                Starting Price
              </span>
              <span className="metric-val">{formatCurrency(auction.startingPrice)}</span>
            </div>

            <div className="metric-box">
              <span className="metric-lbl">
                <Clock size={15} />
                Ends
              </span>
              <span className="metric-val">{formatTimeOnly(auction.endTime)}</span>
              <span className="metric-sub">{timeInfo.text}</span>
            </div>

            <div className="metric-box">
              <span className="metric-lbl">
                <UserCheck size={15} />
                Highest Bidder
              </span>
              <span className="metric-val bidder-status">
                {isHighestBidder ? (
                  <span className="you-bidder">You (Highest Bidder)</span>
                ) : auction.highestBidder ? (
                  <span className="privacy-masked">
                    <Lock size={12} style={{ display: 'inline', marginRight: '4px' }} />
                    {isSeller ? maskBidderId(auction.highestBidder) : 'Hidden from normal bidders'}
                  </span>
                ) : (
                  <span className="no-bids">No bids yet</span>
                )}
              </span>
            </div>
          </div>

          {/* Timing details */}
          <div className="timing-info-bar">
            <div>
              <span className="time-lbl">Start Time:</span>
              <span className="time-val">{formatDateTime(auction.startTime)}</span>
            </div>
            <div>
              <span className="time-lbl">End Time:</span>
              <span className="time-val">{formatDateTime(auction.endTime)}</span>
            </div>
          </div>

          {/* Real-time Bid History Table */}
          <div className="bid-history-section">
            <div className="section-title-row">
              <div className="title-with-icon">
                <History size={18} />
                <h3>Live Bidding Clearance Log</h3>
              </div>
              <span className="refresh-notice">Auto-refreshing every 3s</span>
            </div>

            {bids.length === 0 ? (
              <div className="no-bids-message">
                <span>No bids have been recorded yet for this item.</span>
              </div>
            ) : (
              <div className="table-responsive">
                <table className="bids-table">
                  <thead>
                    <tr>
                      <th>Bidder</th>
                      <th>Bid Amount</th>
                      <th>Timestamp</th>
                      <th>Status</th>
                    </tr>
                  </thead>
                  <tbody>
                    {bids.map((b, idx) => {
                      const isMe = user && Number(user.userId) === Number(b.bidderId);
                      return (
                        <tr key={b.id || idx} className={idx === 0 ? 'top-bid-row' : ''}>
                          <td>
                            {isMe ? (
                              <span className="badge-me">You</span>
                            ) : (
                              <span>{maskBidderId(b.bidderId)}</span>
                            )}
                          </td>
                          <td className="bid-amount-cell">
                            {formatCurrency(b.amount)}
                          </td>
                          <td className="bid-time-cell">
                            {formatDateTime(b.bidTime)}
                          </td>
                          <td>
                            <span className="valid-pill">{b.status || 'VALID'}</span>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </div>

        {/* Right Column: Interactive Bidding Console (Phase 20) */}
        <div className="bidding-console-card">
          <div className="console-header">
            <h3>Bidding Console</h3>
            <span className="live-pulse-indicator">● LIVE</span>
          </div>

          {auction.status === 'ACTIVE' ? (
            <div className="console-body">
              {isSeller || isSellerRole ? (
                <div className="seller-notice-box">
                  <ShieldAlert size={20} />
                  <div>
                    <strong>Seller Restricted</strong>
                    <p>
                      {isSeller
                        ? 'You created this auction. Sellers cannot bid on their own listings.'
                        : 'Seller accounts cannot place bids. Sign in with a Bidder account to participate.'}
                    </p>
                  </div>
                </div>
              ) : (
                <form onSubmit={handlePlaceBid} className="bid-form">
                  <div className="bid-guidance">
                    <span className="guidance-label">Minimum Next Bid:</span>
                    <span className="guidance-value">{formatCurrency(minRequiredBid)}</span>
                  </div>

                  <div className="form-group">
                    <label htmlFor="bidInput">Enter Bid Amount</label>
                    <div className="currency-input-wrapper">
                      <span className="currency-prefix">₹</span>
                      <input
                        id="bidInput"
                        type="number"
                        step="100"
                        min={minRequiredBid}
                        placeholder={`e.g. ${minRequiredBid}`}
                        value={bidAmount}
                        onChange={(e) => setBidAmount(e.target.value)}
                        required
                        className="bid-input"
                      />
                    </div>
                  </div>

                  {/* Quick Bid Suggestion Chips */}
                  <div className="quick-bid-chips">
                    {[1000, 5000, 10000].map((inc) => (
                      <button
                        type="button"
                        key={inc}
                        onClick={() => setBidAmount(String(currentBidPrice + inc))}
                        className="quick-chip"
                      >
                        +{formatCurrency(inc)}
                      </button>
                    ))}
                  </div>

                  <button
                    type="submit"
                    className="btn-place-bid"
                    disabled={submittingBid}
                  >
                    {submittingBid ? (
                      <span>Submitting Bid...</span>
                    ) : (
                      <>
                        <span className="btn-rupee">₹</span>
                        <span>PLACE BID</span>
                      </>
                    )}
                  </button>

                  <p className="bid-terms-note">
                    By placing a bid, you commit to purchasing the item at the bid amount if
                    you are the highest bidder upon clearance.
                  </p>
                </form>
              )}
            </div>
          ) : auction.status === 'UPCOMING' ? (
            <div className="console-body console-disabled">
              <div className="disabled-icon-wrap">
                <Clock size={36} color="#f59e0b" />
              </div>
              <h4>Bidding Has Not Started</h4>
              <p>This auction is currently UPCOMING. Bids can only be placed once the auction starts.</p>
              <div className="countdown-pill">
                <span>Opens: {formatDateTime(auction.startTime)}</span>
              </div>
              <button disabled className="btn-place-bid disabled-btn">
                BIDDING OPENS SOON
              </button>
            </div>
          ) : (
            <div className="console-body console-disabled">
              <div className="disabled-icon-wrap">
                <Lock size={36} color="#94a3b8" />
              </div>
              <h4>Auction Closed</h4>
              <p>
                This auction has reached its conclusion. Clearance settlement is finalized.
              </p>
              <div className="final-clearing-box">
                <span className="clearing-lbl">Final Clearance Price:</span>
                <span className="clearing-val">{formatCurrency(auction.currentHighestBid)}</span>
              </div>
              <button disabled className="btn-place-bid disabled-btn">
                BIDDING CLOSED
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
