import React from 'react';

export const StatusBadge = ({ status }) => {
  const normalized = (status || '').toUpperCase();

  const config = {
    ACTIVE: {
      label: 'ACTIVE',
      bg: 'rgba(16, 185, 129, 0.12)',
      color: '#34d399',
      border: 'rgba(52, 211, 153, 0.3)',
      dot: '#10b981',
      pulse: true,
    },
    UPCOMING: {
      label: 'UPCOMING',
      bg: 'rgba(245, 158, 11, 0.12)',
      color: '#fbbf24',
      border: 'rgba(251, 191, 36, 0.3)',
      dot: '#f59e0b',
      pulse: false,
    },
    CLOSED: {
      label: 'CLOSED',
      bg: 'rgba(148, 163, 184, 0.12)',
      color: '#94a3b8',
      border: 'rgba(148, 163, 184, 0.25)',
      dot: '#64748b',
      pulse: false,
    },
  }[normalized] || {
    label: normalized || 'UNKNOWN',
    bg: 'rgba(100, 116, 139, 0.12)',
    color: '#94a3b8',
    border: 'rgba(100, 116, 139, 0.2)',
    dot: '#64748b',
    pulse: false,
  };

  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: '6px',
        padding: '4px 10px',
        borderRadius: '9999px',
        fontSize: '0.72rem',
        fontWeight: '700',
        letterSpacing: '0.06em',
        textTransform: 'uppercase',
        backgroundColor: config.bg,
        color: config.color,
        border: `1px solid ${config.border}`,
        boxShadow: config.pulse ? '0 0 12px rgba(16, 185, 129, 0.2)' : 'none',
      }}
    >
      <span
        style={{
          width: '6px',
          height: '6px',
          borderRadius: '50%',
          backgroundColor: config.dot,
          animation: config.pulse ? 'pulse-dot 1.8s infinite ease-in-out' : 'none',
        }}
      />
      {config.label}
    </span>
  );
};
