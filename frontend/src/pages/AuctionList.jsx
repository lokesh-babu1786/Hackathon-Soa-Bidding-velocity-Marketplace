import React, { useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { AuctionCard } from '../components/AuctionCard';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import { useAuth } from '../hooks/useAuth';
import { Search, PlusCircle, RefreshCw, AlertCircle, Sparkles } from 'lucide-react';

export const AuctionList = () => {
  const [auctions, setAuctions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [search, setSearch] = useState('');
  const [filterStatus, setFilterStatus] = useState('ALL');
  const [sortBy, setSortBy] = useState('DEFAULT');
  const { isAuthenticated } = useAuth();

  const fetchAuctions = useCallback(async () => {
    try {
      const data = await auctionService.getAllAuctions();
      setAuctions(data || []);
      setError('');
    } catch (err) {
      console.error('Failed to fetch auctions:', err);
      setError('Could not connect to Auction Service via Gateway.');
    } finally {
      setLoading(false);
    }
  }, []);

  // Poll every 4 seconds for live auction updates
  usePeriodicRefresh(fetchAuctions, 4000, true);

  const filteredAuctions = auctions
    .filter((a) => {
      const matchesSearch =
        (a.itemName || '').toLowerCase().includes(search.toLowerCase()) ||
        (a.description || '').toLowerCase().includes(search.toLowerCase());

      if (filterStatus === 'ALL') return matchesSearch;
      return matchesSearch && a.status === filterStatus;
    })
    .sort((a, b) => {
      if (sortBy === 'PRICE_DESC') {
        const priceA = a.currentHighestBid || a.startingPrice || 0;
        const priceB = b.currentHighestBid || b.startingPrice || 0;
        return priceB - priceA;
      }
      if (sortBy === 'PRICE_ASC') {
        const priceA = a.currentHighestBid || a.startingPrice || 0;
        const priceB = b.currentHighestBid || b.startingPrice || 0;
        return priceA - priceB;
      }
      if (sortBy === 'ENDING_SOON') {
        return new Date(a.endTime || 0) - new Date(b.endTime || 0);
      }
      return (b.id || 0) - (a.id || 0);
    });

  const activeCount = auctions.filter((a) => a.status === 'ACTIVE').length;
  const upcomingCount = auctions.filter((a) => a.status === 'UPCOMING').length;
  const closedCount = auctions.filter((a) => a.status === 'CLOSED').length;

  return (
    <div className="page-container">
      {/* Hero Header */}
      <section className="marketplace-hero">
        <div className="hero-content">
          <div className="hero-pill">
            <Sparkles size={14} />
            <span>High-Velocity Real-Time Clearance Engine</span>
          </div>
          <h1 className="hero-title">
            Live Distributed <span className="gradient-text">Auctions & Bidding</span>
          </h1>
          <p className="hero-desc">
            Place bids in real-time with sub-millisecond clearance, bank-grade JWT security,
            and automated clearance settlement.
          </p>

          <div className="hero-actions">
            {isAuthenticated && (
              <Link to="/create-auction" className="btn-primary">
                <PlusCircle size={18} />
                <span>List New Auction</span>
              </Link>
            )}
          </div>
        </div>

        {/* Live Metrics Counter */}
        <div className="hero-stats">
          <div className="stat-card">
            <span className="stat-num">{activeCount}</span>
            <span className="stat-label">Active Auctions</span>
          </div>
          <div className="stat-card">
            <span className="stat-num">{upcomingCount}</span>
            <span className="stat-label">Upcoming</span>
          </div>
          <div className="stat-card">
            <span className="stat-num">{closedCount}</span>
            <span className="stat-label">Cleared / Closed</span>
          </div>
        </div>
      </section>

      {/* Filter and Search Bar */}
      <div className="toolbar-container">
        <div className="search-bar">
          <Search size={18} className="search-icon" />
          <input
            type="text"
            placeholder="Search items by name or description..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          {search && (
            <button className="clear-search" onClick={() => setSearch('')}>
              ×
            </button>
          )}
        </div>

        <div className="filter-controls">
          <div className="filter-tabs">
            {['ALL', 'ACTIVE', 'UPCOMING', 'CLOSED'].map((st) => (
              <button
                key={st}
                onClick={() => setFilterStatus(st)}
                className={`filter-tab ${filterStatus === st ? 'active' : ''}`}
              >
                {st}
                {st === 'ALL' && ` (${auctions.length})`}
                {st === 'ACTIVE' && ` (${activeCount})`}
                {st === 'UPCOMING' && ` (${upcomingCount})`}
                {st === 'CLOSED' && ` (${closedCount})`}
              </button>
            ))}
          </div>

          <select
            value={sortBy}
            onChange={(e) => setSortBy(e.target.value)}
            className="sort-dropdown"
          >
            <option value="DEFAULT">Sort by: Newest</option>
            <option value="PRICE_DESC">Price: High to Low</option>
            <option value="PRICE_ASC">Price: Low to High</option>
            <option value="ENDING_SOON">Ending Soon</option>
          </select>
        </div>
      </div>

      {/* Main Grid */}
      {loading && auctions.length === 0 ? (
        <LoadingSpinner message="Loading live auctions from BidVelocity Gateway..." />
      ) : error && auctions.length === 0 ? (
        <div className="error-banner">
          <AlertCircle size={20} />
          <span>{error}</span>
          <button onClick={fetchAuctions} className="btn-secondary-sm">
            <RefreshCw size={14} /> Retry
          </button>
        </div>
      ) : filteredAuctions.length === 0 ? (
        <div className="empty-state">
          <div className="empty-icon-wrap">
            <Search size={32} />
          </div>
          <h3>No auctions found</h3>
          <p>
            {search
              ? `No auctions match "${search}" with status "${filterStatus}".`
              : 'There are currently no auctions in this category.'}
          </p>
          {isAuthenticated && (
            <Link to="/create-auction" className="btn-primary" style={{ marginTop: '1rem' }}>
              <PlusCircle size={16} /> Create the First Auction
            </Link>
          )}
        </div>
      ) : (
        <div className="auctions-grid">
          {filteredAuctions.map((auction) => (
            <AuctionCard key={auction.id} auction={auction} />
          ))}
        </div>
      )}
    </div>
  );
};
