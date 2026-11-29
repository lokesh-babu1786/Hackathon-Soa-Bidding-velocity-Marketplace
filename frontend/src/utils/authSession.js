export const TOKEN_KEY = 'bv_token';
export const USER_KEY = 'bv_user';
export const TAB_OWNER_KEY = 'bv_tab_owner';
export const TAB_NAME_PREFIX = 'bv_tab:';

const generateTabId = () => {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  return `tab-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
};

/**
 * Returns a persistent tab identifier stored on window.name.
 * window.name survives same-tab refreshes (F5) while resetting to "" in newly opened
 * or browser-duplicated tabs, allowing us to detect cloned sessionStorage.
 */
export const getOrCreateTabId = (win = typeof window !== 'undefined' ? window : undefined) => {
  if (!win) return 'server-tab';

  const currentName = typeof win.name === 'string' ? win.name : '';
  if (currentName.startsWith(TAB_NAME_PREFIX) && currentName.length > TAB_NAME_PREFIX.length) {
    return currentName.slice(TAB_NAME_PREFIX.length);
  }

  const newTabId = generateTabId();
  try {
    win.name = `${TAB_NAME_PREFIX}${newTabId}`;
  } catch {
    // Ignore read-only window.name environments
  }
  return newTabId;
};

const resolveStorage = (win, storage) => {
  if (storage) return storage;
  try {
    return win?.sessionStorage || null;
  } catch {
    return null;
  }
};

/**
 * Ensures each browser tab owns an isolated sessionStorage auth state.
 * If a tab was duplicated or opened with a cloned sessionStorage from another tab,
 * its window.name tabId will not match bv_tab_owner, so the inherited auth keys are cleared
 * in this tab only without affecting the source tab.
 */
export const initializeTabSession = (
  win = typeof window !== 'undefined' ? window : undefined,
  storageArg
) => {
  const storage = resolveStorage(win, storageArg);
  const tabId = getOrCreateTabId(win);

  if (!storage) {
    return { tabId, clearedInheritedSession: false };
  }

  const storedOwner = storage.getItem(TAB_OWNER_KEY);
  const hasStoredAuth = Boolean(storage.getItem(TOKEN_KEY) || storage.getItem(USER_KEY));

  if ((storedOwner && storedOwner !== tabId) || (!storedOwner && hasStoredAuth)) {
    storage.removeItem(TOKEN_KEY);
    storage.removeItem(USER_KEY);
    storage.removeItem(TAB_OWNER_KEY);
    return { tabId, clearedInheritedSession: true };
  }

  return { tabId, clearedInheritedSession: false };
};

export const getStoredToken = (
  win = typeof window !== 'undefined' ? window : undefined,
  storageArg
) => {
  const storage = resolveStorage(win, storageArg);
  if (!storage) return null;
  initializeTabSession(win, storage);
  return storage.getItem(TOKEN_KEY) || null;
};

export const getStoredUser = (
  win = typeof window !== 'undefined' ? window : undefined,
  storageArg
) => {
  const storage = resolveStorage(win, storageArg);
  if (!storage) return null;
  initializeTabSession(win, storage);
  const rawUser = storage.getItem(USER_KEY);
  if (!rawUser) return null;
  try {
    return JSON.parse(rawUser);
  } catch {
    return null;
  }
};

export const saveTabSession = (
  userData,
  win = typeof window !== 'undefined' ? window : undefined,
  storageArg
) => {
  const storage = resolveStorage(win, storageArg);
  if (!storage || !userData?.token) return null;
  const tabId = getOrCreateTabId(win);
  storage.setItem(TAB_OWNER_KEY, tabId);
  storage.setItem(TOKEN_KEY, userData.token);
  storage.setItem(USER_KEY, JSON.stringify(userData));
  return tabId;
};

export const clearTabSession = (
  win = typeof window !== 'undefined' ? window : undefined,
  storageArg
) => {
  const storage = resolveStorage(win, storageArg);
  if (!storage) return;
  storage.removeItem(TOKEN_KEY);
  storage.removeItem(USER_KEY);
  storage.removeItem(TAB_OWNER_KEY);
};

export const decodeJwtPayload = (token) => {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  try {
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    const jsonPayload = decodeURIComponent(
      atob(padded)
        .split('')
        .map((c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
        .join('')
    );
    return JSON.parse(jsonPayload);
  } catch {
    return null;
  }
};

export const isJwtExpired = (token, nowMs = Date.now()) => {
  const payload = decodeJwtPayload(token);
  if (!payload || typeof payload.exp !== 'number') {
    return true;
  }
  return payload.exp * 1000 <= nowMs;
};

export const getDefaultRouteForRole = (role) => {
  switch ((role || '').toUpperCase()) {
    case 'ADMIN':
      return '/admin';
    case 'SELLER':
      return '/my-auctions';
    case 'BIDDER':
    default:
      return '/dashboard';
  }
};

export const hasRequiredRole = (userRole, allowedRoles) => {
  if (!allowedRoles || allowedRoles.length === 0) {
    return true;
  }
  const normalizedRole = (userRole || '').toUpperCase();
  return allowedRoles.map((r) => String(r).toUpperCase()).includes(normalizedRole);
};
