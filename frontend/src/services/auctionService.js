import api from './api';

export const auctionService = {
  async getAllAuctions() {
    const response = await api.get('/auctions');
    return response.data;
  },

  async getAuctionById(id) {
    const response = await api.get(`/auctions/${id}`);
    return response.data;
  },

  async getAuctionsBySeller(sellerId) {
    const response = await api.get(`/auctions/seller/${sellerId}`);
    return response.data;
  },

  async createAuction(auctionData) {
    const response = await api.post('/auctions', auctionData);
    return response.data;
  },

  async updateAuction(id, auctionData) {
    const response = await api.put(`/auctions/${id}`, auctionData);
    return response.data;
  },

  async deleteAuction(id) {
    const response = await api.delete(`/auctions/${id}`);
    return response.data;
  },

  async startAuction(id) {
    const response = await api.post(`/auctions/${id}/start`);
    return response.data;
  },

  async closeAuction(id) {
    const response = await api.post(`/auctions/${id}/close`);
    return response.data;
  },

  async getAuctionStatus(id) {
    const response = await api.get(`/auctions/${id}/status`);
    return response.data;
  },
};
