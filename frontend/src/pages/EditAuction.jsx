import React, { useState, useEffect } from 'react';
import { useParams, useNavigate, Link } from 'react-router-dom';
import { auctionService } from '../services/auctionService';
import { useAuth } from '../hooks/useAuth';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { StatusBadge } from '../components/StatusBadge';
import {
  Edit3,
  ArrowLeft,
  AlertCircle,
  Calendar,
  Tag,
  FileText,
  Save,
  Lock,
  ShieldAlert
} from 'lucide-react';

export const EditAuction = () => {
  const { id } = useParams();
  const { user, isAuthenticated } = useAuth();
  const navigate = useNavigate();

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [auction, setAuction] = useState(null);

  const [itemName, setItemName] = useState('');
  const [description, setDescription] = useState('');
  const [imageUrl, setImageUrl] = useState('');
  const [startingPrice, setStartingPrice] = useState('');
  const [startTime, setStartTime] = useState('');
  const [endTime, setEndTime] = useState('');

  // Format Date string "YYYY-MM-DDTHH:mm:ss" into "YYYY-MM-DDTHH:mm" for input datetime-local
  const formatForInput = (dateStr) => {
    if (!dateStr) return '';
    try {
      const d = new Date(dateStr);
      if (isNaN(d.getTime())) return dateStr.slice(0, 16);
      const pad = (n) => String(n).padStart(2, '0');
      return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
    } catch {
      return dateStr.slice(0, 16);
    }
  };

  useEffect(() => {
    const fetchAuction = async () => {
      try {
        setLoading(true);
        setError('');
        const data = await auctionService.getAuctionById(id);
        setAuction(data);
        setItemName(data.itemName || '');
        setDescription(data.description || '');
        setImageUrl(data.imageUrl || '');
        setStartingPrice(data.startingPrice != null ? String(data.startingPrice) : '');
        setStartTime(formatForInput(data.startTime));
        setEndTime(formatForInput(data.endTime));
      } catch (err) {
        console.error('Failed to load auction for editing:', err);
        setError(
          err.response?.data?.error ||
            err.response?.data?.message ||
            'Failed to load auction details.'
        );
      } finally {
        setLoading(false);
      }
    };

    if (id) {
      fetchAuction();
    }
  }, [id]);

  if (loading) {
    return <LoadingSpinner message="Loading auction details for editing..." size="large" />;
  }

  const isOwner = Boolean(user && auction && Number(user.userId) === Number(auction.sellerId));
  const isAdmin = user?.role === 'ADMIN';
  const isAuthorized = isOwner || isAdmin;
  const isUpcoming = auction?.status === 'UPCOMING';
  const hasBids = auction && (auction.highestBidder != null || Number(auction.currentHighestBid) > Number(auction.startingPrice));

  if (!auction && error) {
    return (
      <div className="page-container form-page-container">
        <div className="form-card">
          <div className="alert-error">
            <AlertCircle size={20} />
            <span>{error}</span>
          </div>
          <Link to="/auctions" className="btn-secondary" style={{ marginTop: '1rem', display: 'inline-flex' }}>
            <ArrowLeft size={16} /> Back to Auctions
          </Link>
        </div>
      </div>
    );
  }

  if (!isAuthorized) {
    return (
      <div className="page-container form-page-container">
        <div className="form-card">
          <div className="alert-error">
            <ShieldAlert size={20} />
            <span>You do not have permission to edit this auction. Only the owner or an administrator can edit auctions.</span>
          </div>
          <Link to={`/auctions/${id}`} className="btn-secondary" style={{ marginTop: '1rem', display: 'inline-flex' }}>
            <ArrowLeft size={16} /> Return to Auction
          </Link>
        </div>
      </div>
    );
  }

  if (!isUpcoming || hasBids) {
    return (
      <div className="page-container form-page-container">
        <div className="form-card">
          <div className="alert-error">
            <Lock size={20} />
            <span>
              This auction cannot be edited because its status is <strong>{auction?.status}</strong>
              {hasBids ? ' and bidding has already commenced.' : '. Only UPCOMING auctions can be edited.'}
            </span>
          </div>
          <Link to={`/auctions/${id}`} className="btn-secondary" style={{ marginTop: '1rem', display: 'inline-flex' }}>
            <ArrowLeft size={16} /> Return to Auction
          </Link>
        </div>
      </div>
    );
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');

    if (!isAuthenticated) {
      navigate('/login');
      return;
    }

    if (!itemName.trim()) {
      setError('Item name is required.');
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
      setSaving(true);
      const updateData = {
        itemName: itemName.trim(),
        description: description.trim(),
        imageUrl: imageUrl.trim(),
        startingPrice: price,
        sellerId: auction.sellerId, // Preserved immutable sellerId
        startTime: startTime.length === 16 ? startTime + ':00' : startTime,
        endTime: endTime.length === 16 ? endTime + ':00' : endTime,
      };

      await auctionService.updateAuction(id, updateData);
      navigate(`/auctions/${id}`);
    } catch (err) {
      console.error('Failed to update auction:', err);
      setError(
        err.response?.data?.error ||
          err.response?.data?.message ||
          'Failed to update auction. Please verify all fields.'
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="page-container form-page-container">
      <div className="form-card">
        <div className="form-header">
          <Link to={`/auctions/${id}`} className="back-link">
            <ArrowLeft size={16} />
            <span>Back to Auction Details</span>
          </Link>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '1rem', marginTop: '0.5rem' }}>
            <h2 className="form-title" style={{ margin: 0 }}>Edit Auction Listing</h2>
            <StatusBadge status={auction.status} />
          </div>
          <p className="form-subtitle">
            Update listing details for Auction #{auction.id}. Immutable fields like Seller ID and Status are protected.
          </p>
        </div>

        {error && (
          <div className="alert-error">
            <AlertCircle size={18} />
            <span>{error}</span>
          </div>
        )}

        {/* Immutable Fields Notice */}
        <div style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))',
          gap: '0.75rem',
          padding: '0.75rem 1rem',
          background: 'rgba(255, 255, 255, 0.04)',
          borderRadius: '8px',
          marginBottom: '1.5rem',
          border: '1px solid rgba(255, 255, 255, 0.08)',
          fontSize: '0.85rem'
        }}>
          <div>
            <span style={{ color: 'var(--text-muted)', display: 'block' }}>Auction ID:</span>
            <strong>#{auction.id}</strong>
          </div>
          <div>
            <span style={{ color: 'var(--text-muted)', display: 'block' }}>Seller ID:</span>
            <strong>User #{auction.sellerId}</strong>
          </div>
          <div>
            <span style={{ color: 'var(--text-muted)', display: 'block' }}>Lifecycle Status:</span>
            <strong>{auction.status}</strong>
          </div>
        </div>

        <form onSubmit={handleSubmit} className="standard-form">
          <div className="form-group">
            <label htmlFor="itemName">Item Name</label>
            <div className="input-wrapper">
              <Tag className="input-icon" size={17} />
              <input
                id="itemName"
                type="text"
                placeholder="e.g. BMW 3 Series Sedan"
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
                placeholder="Describe condition, specifications, provenance..."
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="form-group">
            <label htmlFor="imageUrl">Product Image URL (Optional)</label>
            <div className="input-wrapper">
              <Tag className="input-icon" size={17} />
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
            <Link to={`/auctions/${id}`} className="btn-secondary">
              Cancel
            </Link>
            <button
              type="submit"
              className="btn-primary"
              disabled={saving}
            >
              {saving ? (
                <span>Saving Changes...</span>
              ) : (
                <>
                  <Save size={17} />
                  <span>Save Changes</span>
                </>
              )}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
