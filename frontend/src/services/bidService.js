import api from './api';

export const bidService = {
  async placeBid({ auctionId, bidderId, amount }) {
    const response = await api.post('/api/bids', {
      auctionId: Number(auctionId),
      bidderId: Number(bidderId),
      amount: Number(amount),
    });
    return response.data;
  },

  async getAuctionBids(auctionId) {
    const response = await api.get(`/api/bids/auction/${auctionId}`);
    return response.data;
  },

  async getHighestBid(auctionId) {
    const response = await api.get(`/api/bids/auction/${auctionId}/highest`);
    return response.data;
  },

  async getBidsByBidder(bidderId) {
    const response = await api.get(`/api/bids/bidder/${bidderId}`);
    return response.data;
  },

  async getAllBidsForAdmin() {
    const response = await api.get('/api/bids/admin/all');
    return response.data;
  },
};
