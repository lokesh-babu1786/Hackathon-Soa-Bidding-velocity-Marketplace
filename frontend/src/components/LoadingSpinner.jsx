import React from 'react';

export const LoadingSpinner = ({ message = 'Loading...', size = 'medium' }) => {
  const sizePx = size === 'small' ? '20px' : size === 'large' ? '48px' : '32px';

  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '3rem 1rem',
        gap: '1rem',
      }}
    >
      <div
        style={{
          width: sizePx,
          height: sizePx,
          border: '3px solid rgba(99, 102, 241, 0.2)',
          borderTopColor: '#6366f1',
          borderRadius: '50%',
          animation: 'spin 0.8s linear infinite',
        }}
      />
      {message && (
        <span
          style={{
            color: '#94a3b8',
            fontSize: '0.875rem',
            fontWeight: 500,
            letterSpacing: '0.02em',
          }}
        >
          {message}
        </span>
      )}
    </div>
  );
};
