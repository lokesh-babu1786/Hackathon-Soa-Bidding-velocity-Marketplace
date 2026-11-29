import React, { useState } from 'react';
import { useNavigate, Link } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { useAuth } from '../hooks/useAuth';
import { PlusCircle, ArrowLeft, AlertCircle, Calendar, Tag, FileText, Image } from 'lucide-react';

export const CreateAuction = () => {
  const { user, isAuthenticated } = useAuth();
  const navigate = useNavigate();

  // Default times: start now, end in 2 hours
  const formatForInput = (d) => {
    const pad = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  };

  const now = new Date();
  const later = new Date(now.getTime() + 2 * 60 * 60 * 1000);

  const [itemName, setItemName] = useState('');
  const [description, setDescription] = useState('');
  const [imageUrl, setImageUrl] = useState('');
  const [startingPrice, setStartingPrice] = useState('');
  const [startTime, setStartTime] = useState(formatForInput(now));
  const [endTime, setEndTime] = useState(formatForInput(later));
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');

    if (!isAuthenticated) {
      navigate('/login');
      return;
    }

    const price = parseFloat(startingPrice);
    if (isNaN(price) || price <= 0) {
      setError('Starting price must be a valid positive number.');
      return;
    }

    if (new Date(endTime) <= new Date(startTime)) {
      setError('End time must be after start time.');
      return;
    }

    try {
      setLoading(true);
      const auctionData = {
        itemName: itemName.trim(),
        description: description.trim(),
        imageUrl: imageUrl.trim() || undefined,
        startingPrice: price,
        sellerId: Number(user.userId),
        startTime: startTime + ':00',
        endTime: endTime + ':00',
      };

      const created = await auctionService.createAuction(auctionData);
      navigate(`/auctions/${created.id}`);
    } catch (err) {
      console.error('Failed to create auction:', err);
      setError(
        err.response?.data?.error ||
          err.response?.data?.message ||
          'Failed to create auction. Please check all fields.'
      );
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="page-container form-page-container">
      <div className="form-card">
        <div className="form-header">
          <Link to="/auctions" className="back-link">
            <ArrowLeft size={16} />
            <span>Back to Auctions</span>
          </Link>
          <h2 className="form-title">List New Item for Auction</h2>
          <p className="form-subtitle">
            Create an auction listing with custom reserve starting price and clearance timeline.
          </p>
        </div>

        {error && (
          <div className="alert-error">
            <AlertCircle size={18} />
            <span>{error}</span>
          </div>
        )}

        <form onSubmit={handleSubmit} className="standard-form">
          <div className="form-group">
            <label htmlFor="itemName">Item Name</label>
            <div className="input-wrapper">
              <Tag className="input-icon" size={17} />
              <input
                id="itemName"
                type="text"
                placeholder="e.g. BMW 3 Series Sedan, Rolex Submariner..."
                value={itemName}
                onChange={(e) => setItemName(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="form-group">
            <label htmlFor="description">Description</label>
            <div className="input-wrapper textarea-wrapper">
              <FileText className="input-icon" size={17} />
              <textarea
                id="description"
                rows={4}
                placeholder="Describe condition, specifications, provenance, and clearance terms..."
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="form-group">
            <label htmlFor="imageUrl">Product Image URL (Optional)</label>
            <div className="input-wrapper">
              <Image className="input-icon" size={17} />
              <input
                id="imageUrl"
                type="url"
                placeholder="https://example.com/item-photo.jpg"
                value={imageUrl}
                onChange={(e) => setImageUrl(e.target.value)}
              />
            </div>
          </div>

          <div className="form-group">
            <label htmlFor="startingPrice">Starting Price (₹)</label>
            <div className="currency-input-wrapper">
              <span className="currency-prefix">₹</span>
              <input
                id="startingPrice"
                type="number"
                step="0.01"
                min="1"
                placeholder="e.g. 500000"
                value={startingPrice}
                onChange={(e) => setStartingPrice(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="form-row-2">
            <div className="form-group">
              <label htmlFor="startTime">Start Time</label>
              <div className="input-wrapper">
                <Calendar className="input-icon" size={17} />
                <input
                  id="startTime"
                  type="datetime-local"
                  value={startTime}
                  onChange={(e) => setStartTime(e.target.value)}
                  required
                />
              </div>
            </div>

            <div className="form-group">
              <label htmlFor="endTime">End Time</label>
              <div className="input-wrapper">
                <Calendar className="input-icon" size={17} />
                <input
                  id="endTime"
                  type="datetime-local"
                  value={endTime}
                  onChange={(e) => setEndTime(e.target.value)}
                  required
                />
              </div>
            </div>
          </div>

          <div className="form-actions">
            <Link to="/auctions" className="btn-secondary">
              Cancel
            </Link>
            <button
              type="submit"
              className="btn-primary"
              disabled={loading}
            >
              {loading ? (
                <span>Publishing Listing...</span>
              ) : (
                <>
                  <PlusCircle size={17} />
                  <span>Publish Auction</span>
                </>
              )}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
