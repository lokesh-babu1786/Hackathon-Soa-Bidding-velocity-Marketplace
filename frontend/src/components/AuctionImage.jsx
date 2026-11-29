import React, { useState } from 'react';
import { Gavel } from 'lucide-react';

export const AuctionImage = ({ itemName, imageUrl, height = 190 }) => {
  const [imgError, setImgError] = useState(false);
  const showCustomImage = Boolean(imageUrl && imageUrl.trim() && !imgError);

  const initials = (itemName || 'BV')
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((word) => word[0].toUpperCase())
    .join('');

  return (
    <div
      style={{
        width: '100%',
        height: `${height}px`,
        borderRadius: '12px',
        overflow: 'hidden',
        position: 'relative',
        background:
          'linear-gradient(135deg, rgba(99, 102, 241, 0.22) 0%, rgba(139, 92, 246, 0.16) 50%, rgba(15, 23, 42, 0.9) 100%)',
        border: '1px solid rgba(255, 255, 255, 0.08)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        marginBottom: '1rem',
      }}
    >
      {showCustomImage ? (
        <img
          src={imageUrl}
          alt={itemName || 'Auction Item'}
          onError={() => setImgError(true)}
          style={{
            width: '100%',
            height: '100%',
            objectFit: 'cover',
            display: 'block',
          }}
        />
      ) : (
        <div
          style={{
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '0.45rem',
            padding: '1rem',
            textAlign: 'center',
          }}
        >
          <div
            style={{
              width: '54px',
              height: '54px',
              borderRadius: '14px',
              background: 'rgba(99, 102, 241, 0.22)',
              border: '1px solid rgba(129, 140, 248, 0.35)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              color: '#c7d2fe',
              fontWeight: 700,
              fontSize: '1.1rem',
            }}
          >
            {initials || <Gavel size={24} />}
          </div>
          <span
            style={{
              fontSize: '0.75rem',
              letterSpacing: '0.06em',
              textTransform: 'uppercase',
              color: '#94a3b8',
              fontWeight: 600,
            }}
          >
            Verified Marketplace Lot
          </span>
        </div>
      )}
    </div>
  );
};
