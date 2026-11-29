import api from './api';

export const paymentService = {
  async createPayment({ auctionId, winnerId, amount }) {
    const response = await api.post('/api/payments', {
      auctionId: Number(auctionId),
      winnerId: Number(winnerId),
      amount: Number(amount),
    });
    return response.data;
  },

  async processPayment(paymentId, outcome = 'SUCCESS') {
    const response = await api.put(`/api/payments/${paymentId}/process`, null, {
      params: outcome ? { outcome } : undefined,
    });
    return response.data;
  },

  async getPayment(paymentId) {
    const response = await api.get(`/api/payments/${paymentId}`);
    return response.data;
  },

  async getPaymentsByWinner(winnerId) {
    const response = await api.get(`/api/payments/winner/${winnerId}`);
    return response.data;
  },

  async getPaymentsByAuction(auctionId) {
    const response = await api.get(`/api/payments/auction/${auctionId}`);
    return response.data;
  },

  async getAllPaymentsForAdmin() {
    const response = await api.get('/api/payments/admin/all');
    return response.data;
  },
};
