import React from 'react';
import { Link } from 'react-router-dom';
import { StatusBadge } from './StatusBadge';
import { AuctionImage } from './AuctionImage';
import { formatCurrency, getTimeRemaining } from '../utils/formatters';
import { Clock, TrendingUp, Tag, ArrowRight } from 'lucide-react';

export const AuctionCard = ({ auction }) => {
  const currentPrice = auction.currentHighestBid || auction.startingPrice;
  const timeInfo = getTimeRemaining(auction.endTime);
  const isUpcoming = auction.status === 'UPCOMING';

  return (
    <div className="auction-card">
      <div className="auction-card-header">
        <StatusBadge status={auction.status} />
        <div className="time-badge" title={`Ends at: ${auction.endTime}`}>
          <Clock size={13} />
          <span>{isUpcoming ? 'Starts soon' : timeInfo.text}</span>
        </div>
      </div>

      <div className="auction-card-body">
        <AuctionImage itemName={auction.itemName} imageUrl={auction.imageUrl} height={150} />
        <h3 className="auction-card-title">{auction.itemName}</h3>
        <p className="auction-card-desc">{auction.description}</p>

        <div className="auction-price-grid">
          <div className="price-item">
            <span className="price-label">
              <TrendingUp size={13} />
              Current Bid
            </span>
            <span className="price-value highlight">{formatCurrency(currentPrice)}</span>
          </div>

          <div className="price-item">
            <span className="price-label">
              <Tag size={13} />
              Starting Price
            </span>
            <span className="price-value">{formatCurrency(auction.startingPrice)}</span>
          </div>
        </div>
      </div>

      <div className="auction-card-footer">
        <Link to={`/auctions/${auction.id}`} className="btn-view-auction">
          <span>View Auction</span>
          <ArrowRight size={15} />
        </Link>
      </div>
    </div>
  );
};
