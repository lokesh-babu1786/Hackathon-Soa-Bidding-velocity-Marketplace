export const formatCurrency = (amount) => {
  if (amount === null || amount === undefined || isNaN(amount)) {
    return '₹0';
  }
  const num = Number(amount);
  return '₹' + num.toLocaleString('en-IN', {
    maximumFractionDigits: 2,
    minimumFractionDigits: num % 1 !== 0 ? 2 : 0,
  });
};

export const formatDateTime = (dateStr) => {
  if (!dateStr) return 'N/A';
  try {
    const d = new Date(dateStr);
    return d.toLocaleString('en-IN', {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return dateStr;
  }
};

export const formatTimeOnly = (dateStr) => {
  if (!dateStr) return 'N/A';
  try {
    const d = new Date(dateStr);
    return d.toLocaleTimeString('en-IN', {
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return dateStr;
  }
};

export const getTimeRemaining = (endTimeStr) => {
  if (!endTimeStr) return { isExpired: true, text: 'Ended' };
  const total = Date.parse(endTimeStr) - Date.now();
  if (total <= 0) {
    return { isExpired: true, text: 'Auction Closed', hours: 0, minutes: 0, seconds: 0 };
  }
  const seconds = Math.floor((total / 1000) % 60);
  const minutes = Math.floor((total / 1000 / 60) % 60);
  const hours = Math.floor((total / (1000 * 60 * 60)) % 24);
  const days = Math.floor(total / (1000 * 60 * 60 * 24));

  const text = days > 0
    ? `${days}d ${hours}h ${minutes}m`
    : `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;

  return { isExpired: false, text, days, hours, minutes, seconds };
};

export const maskBidderId = (bidderId) => {
  if (!bidderId) return 'Anonymous';
  const str = String(bidderId);
  if (str.length <= 2) return `Bidder #*${str}`;
  return `Bidder #***${str.slice(-2)}`;
};
