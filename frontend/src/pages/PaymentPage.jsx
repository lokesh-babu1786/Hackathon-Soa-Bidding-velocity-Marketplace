import React, { useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { paymentService } from '../services/paymentService';
import { useAuth } from '../hooks/useAuth';
import { usePeriodicRefresh } from '../hooks/usePeriodicRefresh';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { formatCurrency, formatDateTime } from '../utils/formatters';
import { CreditCard, CheckCircle2, Clock, AlertCircle, ShieldCheck, XCircle, RefreshCw } from 'lucide-react';

export const PaymentPage = () => {
  const { user } = useAuth();
  const [payments, setPayments] = useState([]);
  const [loading, setLoading] = useState(true);
  const [processingId, setProcessingId] = useState(null);
  const [error, setError] = useState('');
  const [successMsg, setSuccessMsg] = useState('');

  const fetchPayments = useCallback(async () => {
    if (!user?.userId) return;
    try {
      const data = await paymentService.getPaymentsByWinner(user.userId);
      setPayments(data || []);
      setError('');
    } catch (err) {
      console.error('Failed to load user payments:', err);
      setError('Could not retrieve payment history from Payment Service.');
    } finally {
      setLoading(false);
    }
  }, [user?.userId]);

  React.useEffect(() => {
    setPayments([]);
    setError('');
    setSuccessMsg('');
    setLoading(Boolean(user?.userId));
  }, [user?.userId]);

  usePeriodicRefresh(fetchPayments, 4000, Boolean(user?.userId));

  const handleProcess = async (paymentId, outcome = 'SUCCESS') => {
    try {
      setProcessingId(paymentId);
      setError('');
      setSuccessMsg('');
      const res = await paymentService.processPayment(paymentId, outcome);
      if (res.paymentStatus === 'SUCCESS') {
        setSuccessMsg(`Payment #${paymentId} successfully cleared! Status: ${res.paymentStatus}`);
      } else {
        setError(`Payment #${paymentId} marked as ${res.paymentStatus}. You may retry clearance.`);
      }
      await fetchPayments();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to process payment #${paymentId}`);
    } finally {
      setProcessingId(null);
    }
  };

  const handleRetryFailedPayment = async (failedPayment) => {
    try {
      setProcessingId(failedPayment.id);
      setError('');
      setSuccessMsg('');
      const newPayment = await paymentService.createPayment({
        auctionId: failedPayment.auctionId,
        winnerId: failedPayment.winnerId,
        amount: failedPayment.amount,
      });
      const res = await paymentService.processPayment(newPayment.id, 'SUCCESS');
      setSuccessMsg(`Retry payment #${res.id} cleared! Status: ${res.paymentStatus}`);
      await fetchPayments();
    } catch (err) {
      setError(err.response?.data?.error || `Failed to retry payment for auction #${failedPayment.auctionId}`);
    } finally {
      setProcessingId(null);
    }
  };

  return (
    <div className="page-container">
      <div className="page-header-box">
        <div className="header-title-wrap">
          <CreditCard className="header-icon" size={26} />
          <div>
            <h1 className="page-title">Clearance Settlements & Payments</h1>
            <p className="page-subtitle">
              Verify clearance transactions, receipts, and settlement statuses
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

      {successMsg && (
        <div className="alert-success" style={{ marginBottom: '1.5rem' }}>
          <CheckCircle2 size={18} />
          <span>{successMsg}</span>
        </div>
      )}

      {loading && payments.length === 0 ? (
        <LoadingSpinner message="Loading clearance payment records..." />
      ) : payments.length === 0 ? (
        <div className="empty-state">
          <div className="empty-icon-wrap">
            <CreditCard size={32} />
          </div>
          <h3>No payment records found</h3>
          <p>
            When you win an auction, clearance settlement records and payment receipts will appear here.
          </p>
          <Link to="/auctions" className="btn-primary" style={{ marginTop: '1rem' }}>
            <span>Explore Active Auctions</span>
          </Link>
        </div>
      ) : (
        <div className="table-card">
          <div className="table-responsive">
            <table className="standard-table">
              <thead>
                <tr>
                  <th>Payment ID</th>
                  <th>Transaction Reference</th>
                  <th>Auction</th>
                  <th>Amount</th>
                  <th>Date</th>
                  <th>Clearance Status</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {payments.map((p) => {
                  const status = (p.paymentStatus || '').toUpperCase();
                  const isSuccess = status === 'SUCCESS';
                  const isFailed = status === 'FAILED' || status === 'CANCELLED';
                  const hasActivePaymentForAuction = payments.some(
                    (other) =>
                      other.auctionId === p.auctionId &&
                      (other.paymentStatus === 'SUCCESS' || other.paymentStatus === 'PENDING')
                  );

                  return (
                    <tr key={p.id}>
                      <td className="code-text">#{p.id}</td>
                      <td>
                        <div className="txn-ref-wrapper">
                          <ShieldCheck size={14} color={isSuccess ? '#10b981' : isFailed ? '#f43f5e' : '#f59e0b'} />
                          <span className="code-text">{p.transactionReference}</span>
                        </div>
                      </td>
                      <td>
                        <Link
                          to={`/auctions/${p.auctionId}`}
                          className="link-inline"
                        >
                          Auction #{p.auctionId}
                        </Link>
                      </td>
                      <td className="amount-cell text-primary-gradient">
                        {formatCurrency(p.amount)}
                      </td>
                      <td>{formatDateTime(p.paymentDate)}</td>
                      <td>
                        <span
                          className={`status-pill ${
                            isSuccess ? 'pill-success' : isFailed ? 'pill-outbid' : 'pill-pending'
                          }`}
                        >
                          {isSuccess ? (
                            <>
                              <CheckCircle2 size={12} />
                              <span>CLEARED (SUCCESS)</span>
                            </>
                          ) : isFailed ? (
                            <>
                              <XCircle size={12} />
                              <span>{status}</span>
                            </>
                          ) : (
                            <>
                              <Clock size={12} />
                              <span>PENDING</span>
                            </>
                          )}
                        </span>
                      </td>
                      <td>
                        {isSuccess ? (
                          <span className="text-muted-sm">Settled</span>
                        ) : isFailed ? (
                          hasActivePaymentForAuction ? (
                            <span className="text-muted-sm">Superseded</span>
                          ) : (
                            <button
                              onClick={() => handleRetryFailedPayment(p)}
                              disabled={processingId === p.id}
                              className="btn-pay-clearance btn-table-compact"
                            >
                              <RefreshCw size={12} />
                              <span>{processingId === p.id ? 'Retrying...' : 'Retry Payment'}</span>
                            </button>
                          )
                        ) : (
                          <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                            <button
                              onClick={() => handleProcess(p.id, 'SUCCESS')}
                              disabled={processingId === p.id}
                              className="btn-pay-clearance btn-table-compact"
                            >
                              {processingId === p.id ? 'Processing...' : 'Process Payment'}
                            </button>
                            <button
                              onClick={() => handleProcess(p.id, 'FAILED')}
                              disabled={processingId === p.id}
                              className="btn-table-action text-danger"
                              title="Simulate Payment Failure"
                            >
                              Fail
                            </button>
                          </div>
                        )}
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
