import axios from 'axios';
import { getStoredToken, clearTabSession } from '../utils/authSession.js';

export const resolveApiBaseUrl = (
  configuredUrl = import.meta?.env?.VITE_API_URL,
  win = typeof window !== 'undefined' ? window : undefined
) => {
  if (configuredUrl !== undefined && configuredUrl !== null) {
    const trimmed = String(configuredUrl).trim();
    if (trimmed === '' || trimmed === '/') {
      return '';
    }
    if (trimmed.startsWith('/')) {
      return trimmed.replace(/\/+$/, '');
    }
    return trimmed.replace(/\/+$/, '');
  }

  if (win?.location?.hostname) {
    const protocol = win.location.protocol || 'http:';
    return `${protocol}//${win.location.hostname}:8000`;
  }

  return 'http://localhost:8000';
};

let unauthorizedHandler = null;
let isHandlingUnauthorized = false;

export const registerUnauthorizedHandler = (handler) => {
  unauthorizedHandler = handler;
  return () => {
    if (unauthorizedHandler === handler) {
      unauthorizedHandler = null;
    }
  };
};

export const clearStoredSession = () => {
  clearTabSession();
};

const api = axios.create({
  baseURL: resolveApiBaseUrl(),
  headers: {
    'Content-Type': 'application/json',
  },
});

api.interceptors.request.use(
  (config) => {
    const token = getStoredToken();
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    } else if (config.headers?.Authorization) {
      delete config.headers.Authorization;
    }
    return config;
  },
  (error) => Promise.reject(error)
);

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status;
    const requestUrl = error.config?.url || '';
    const isPublicAuthRequest =
      requestUrl.includes('/auth/login') || requestUrl.includes('/auth/register');

    // Only handle 401 Unauthorized on non-login/register requests for the current tab.
    // Do NOT log out on 403 Forbidden or 5xx server errors.
    if (status === 401 && !isPublicAuthRequest) {
      const hadAuthToken =
        Boolean(error.config?.headers?.Authorization) ||
        Boolean(getStoredToken());

      clearStoredSession();

      if (!isHandlingUnauthorized) {
        isHandlingUnauthorized = true;
        if (typeof unauthorizedHandler === 'function') {
          unauthorizedHandler();
        }
        const currentPath = window.location.pathname;
        if (hadAuthToken && currentPath !== '/login' && currentPath !== '/register') {
          window.location.replace('/login');
        }
        setTimeout(() => {
          isHandlingUnauthorized = false;
        }, 1000);
      }
    }
    return Promise.reject(error);
  }
);

export default api;
