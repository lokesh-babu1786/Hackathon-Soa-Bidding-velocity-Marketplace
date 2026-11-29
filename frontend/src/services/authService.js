import api from './api';

export const authService = {
  async register({ username, email, password }) {
    const response = await api.post('/auth/register', { username, email, password });
    return response.data;
  },

  async login({ username, password }) {
    const response = await api.post('/auth/login', { username, password });
    return response.data;
  },

  async getProfile() {
    const response = await api.get('/auth/profile');
    return response.data;
  },

  async getAdminUsers() {
    const response = await api.get('/auth/admin/users');
    return response.data;
  },

  async checkHealth() {
    const response = await api.get('/auth/health');
    return response.data;
  },
};
