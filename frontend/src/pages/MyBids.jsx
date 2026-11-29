import React, { useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { bidService } from '../services/bidService';
import { auctionService } from '../services/auctionService';
import { useAuth } from '../hooks/useAuth';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { StatusBadge } from '../components/StatusBadge';
import { formatCurrency, formatDateTime } from '../utils/formatters';
import { History, ArrowRight, Gavel, ExternalLink, AlertCircle, Trophy, TrendingDown } from 'lucide-react';

export const MyBids = () => {
  const { user } = useAuth();
  const [bids, setBids] = useState([]);
  const [auctionsMap, setAuctionsMap] = useState({});
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const fetchBids = useCallback(async () => {
    if (!user?.userId) return;
    try {
      const [bidData, auctionData] = await Promise.all([
        bidService.getBidsByBidder(user.userId),
        auctionService.getAllAuctions().catch(() => [])
      ]);
      setBids(bidData || []);

      const map = {};
      (auctionData || []).forEach(a => {
        map[a.id] = a;
      });
      setAuctionsMap(map);
      setError('');
    } catch (err) {
      console.error('Failed to load user bids:', err);
      setError('Could not retrieve bid history from Bidding Service.');
    } finally {
      setLoading(false);
    }
  }, [user?.userId]);

  React.useEffect(() => {
    setBids([]);
    setAuctionsMap({});
    setError('');
    setLoading(Boolean(user?.userId));
  }, [user?.userId]);

  usePeriodicRefresh(fetchBids, 4000, Boolean(user?.userId));

  return (
    <div className="page-container">
      <div className="page-header-box">
        <div className="header-title-wrap">
          <History className="header-icon" size={26} />
          <div>
            <h1 className="page-title">My Bidding Activity</h1>
            <p className="page-subtitle">
              Track all bids placed across the distributed marketplace
            </p>
          </div>
        </div>
      </div>

      {error && (
        <div className="alert-error" style={{ marginBottom: '1.5rem' }}>
          <AlertCircle size={18} />
          <span>{error}</span>
        </div>
      )}

      {loading && bids.length === 0 ? (
        <LoadingSpinner message="Loading your bidding history..." />
      ) : bids.length === 0 ? (
        <div className="empty-state">
          <div className="empty-icon-wrap">
            <Gavel size={32} />
          </div>
          <h3>No bids placed yet</h3>
          <p>Explore live auctions and start participating in real-time clearance.</p>
          <Link to="/auctions" className="btn-primary" style={{ marginTop: '1rem' }}>
            <span>Browse Active Auctions</span>
            <ArrowRight size={16} />
          </Link>
        </div>
      ) : (
        <div className="table-card">
          <div className="table-responsive">
            <table className="standard-table">
              <thead>
                <tr>
                  <th>Bid ID</th>
                  <th>Auction Item</th>
                  <th>Auction Status</th>
                  <th>My Bid</th>
                  <th>Time of Placement</th>
                  <th>Bid Status</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {bids.map((b) => {
                  const auction = auctionsMap[b.auctionId];
                  const isWinning = auction && Number(auction.highestBidder) === Number(user.userId) &&
                                    Number(auction.currentHighestBid) === Number(b.amount);
                  const isClosed = auction && auction.status === 'CLOSED';

                  let statusPillClass = 'valid-pill';
                  let statusText = b.status || 'VALID';
                  let icon = null;

                  if (auction) {
                    if (isClosed && isWinning) {
                      statusPillClass = 'pill-success';
                      statusText = 'WON AUCTION';
                      icon = <Trophy size={12} style={{ marginRight: 4 }} />;
                    } else if (isWinning) {
                      statusPillClass = 'pill-active';
                      statusText = 'HIGHEST BID';
                      icon = <Trophy size={12} style={{ marginRight: 4 }} />;
                    } else if (Number(auction.currentHighestBid) > Number(b.amount)) {
                      statusPillClass = 'pill-outbid';
                      statusText = 'OUTBID';
                      icon = <TrendingDown size={12} style={{ marginRight: 4 }} />;
                    }
                  }

                  return (
                    <tr key={b.id}>
                      <td className="code-text">#{b.id}</td>
                      <td>
                        <span className="font-semibold">
                          {auction?.itemName ? `${auction.itemName} (#${b.auctionId})` : `Auction #${b.auctionId}`}
                        </span>
                      </td>
                      <td>
                        {auction?.status ? (
                          <StatusBadge status={auction.status} />
                        ) : (
                          <span className="text-muted-sm">UNKNOWN</span>
                        )}
                      </td>
                      <td className="amount-cell text-primary-gradient">
                        {formatCurrency(b.amount)}
                      </td>
                      <td>{formatDateTime(b.bidTime)}</td>
                      <td>
                        <span className={`status-pill ${statusPillClass}`} style={{ display: 'inline-flex', alignItems: 'center' }}>
                          {icon}
                          <span>{statusText}</span>
                        </span>
                      </td>
                      <td>
                        <Link
                          to={`/auctions/${b.auctionId}`}
                          className="btn-table-action"
                        >
                          <span>View</span>
                          <ExternalLink size={13} />
                        </Link>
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
