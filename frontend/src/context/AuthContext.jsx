import React, { createContext, useState, useEffect, useCallback, useRef } from 'react';
import { authService } from '../services/authService';
import { clearStoredSession, registerUnauthorizedHandler } from '../services/api';
import {
  initializeTabSession,
  getStoredToken,
  saveTabSession,
  decodeJwtPayload,
  isJwtExpired,
  getDefaultRouteForRole,
} from '../utils/authSession';

export { decodeJwtPayload, isJwtExpired, getDefaultRouteForRole };

export const AuthContext = createContext(null);

export const AuthProvider = ({ children }) => {
  // Ensure this tab has its own unique tab identity before reading any stored session
  useState(() => {
    initializeTabSession();
    return true;
  });

  // Never trust cached user before validating tab-scoped JWT and backend /auth/profile
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [sessionExpired, setSessionExpired] = useState(false);

  const activeTokenRef = useRef(null);
  const validatingRequestRef = useRef(null);

  const clearSessionState = useCallback((markExpired = false) => {
    clearStoredSession();
    activeTokenRef.current = null;
    validatingRequestRef.current = null;
    setUser(null);
    if (markExpired) {
      setSessionExpired(true);
    }
  }, []);

  const validateAndHydrateSession = useCallback(async (tokenToValidate) => {
    if (!tokenToValidate || isJwtExpired(tokenToValidate)) {
      clearSessionState(Boolean(tokenToValidate));
      return null;
    }

    // Reuse in-flight profile validation promise for the exact same token (StrictMode safe)
    if (validatingRequestRef.current?.token === tokenToValidate) {
      return validatingRequestRef.current.promise;
    }

    const validationPromise = (async () => {
      try {
        const profile = await authService.getProfile();
        // Abort if this tab's token changed while request was in flight
        const latestToken = getStoredToken();
        if (latestToken !== tokenToValidate) {
          return null;
        }

        if (!profile || !profile.userId || !profile.username || !profile.role) {
          clearSessionState(true);
          return null;
        }

        const verifiedUser = {
          token: tokenToValidate,
          userId: profile.userId,
          username: profile.username,
          email: profile.email,
          role: profile.role,
        };
        saveTabSession(verifiedUser);
        activeTokenRef.current = tokenToValidate;
        setSessionExpired(false);
        setUser(verifiedUser);
        return verifiedUser;
      } catch (err) {
        const status = err?.response?.status;
        if (status === 401 || status === 403 || !err?.response) {
          clearSessionState(true);
        } else {
          clearSessionState(false);
        }
        return null;
      } finally {
        if (validatingRequestRef.current?.token === tokenToValidate) {
          validatingRequestRef.current = null;
        }
      }
    })();

    validatingRequestRef.current = { token: tokenToValidate, promise: validationPromise };
    return validationPromise;
  }, [clearSessionState]);

  // Register centralized 401 handler from axios interceptor (scoped strictly to this tab)
  useEffect(() => {
    return registerUnauthorizedHandler(() => {
      clearSessionState(true);
    });
  }, [clearSessionState]);

  // Validate this tab's session once on page load / refresh
  useEffect(() => {
    let mounted = true;

    const initAuth = async () => {
      initializeTabSession();
      const token = getStoredToken();
      if (!token) {
        clearStoredSession();
        if (mounted) {
          activeTokenRef.current = null;
          setUser(null);
          setLoading(false);
        }
        return;
      }

      if (isJwtExpired(token)) {
        clearSessionState(true);
        if (mounted) {
          setLoading(false);
        }
        return;
      }

      await validateAndHydrateSession(token);
      if (mounted) {
        setLoading(false);
      }
    };

    initAuth();
    return () => {
      mounted = false;
    };
  }, [validateAndHydrateSession, clearSessionState]);

  const login = useCallback(async (username, password) => {
    // Clear only this tab's prior session before establishing the new user's session
    clearSessionState(false);

    const data = await authService.login({ username, password });
    const userData = {
      token: data.token,
      username: data.username,
      role: data.role,
      userId: data.userId,
    };

    saveTabSession(userData);
    activeTokenRef.current = data.token;
    setSessionExpired(false);
    setUser(userData);
    return userData;
  }, [clearSessionState]);

  const register = useCallback(async (username, email, password) => {
    return await authService.register({ username, email, password });
  }, []);

  const logout = useCallback(() => {
    clearSessionState(false);
  }, [clearSessionState]);

  const value = {
    user,
    loading,
    sessionExpired,
    isAuthenticated: Boolean(user && user.token && !isJwtExpired(user.token)),
    login,
    register,
    logout,
  };

  return (
    <AuthContext.Provider value={value}>
      {!loading && children}
    </AuthContext.Provider>
  );
};
