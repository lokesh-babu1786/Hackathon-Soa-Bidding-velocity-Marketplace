import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveApiBaseUrl } from '../services/api.js';
import {
  TOKEN_KEY,
  USER_KEY,
  TAB_OWNER_KEY,
  initializeTabSession,
  getStoredToken,
  getStoredUser,
  saveTabSession,
  clearTabSession,
  decodeJwtPayload,
  isJwtExpired,
  getDefaultRouteForRole,
  hasRequiredRole,
} from './authSession.js';

function makeFakeJwt(payloadObj) {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(JSON.stringify(payloadObj)).toString('base64url');
  return `${header}.${payload}.fakesig`;
}

function createMemoryStorage(initialEntries = {}) {
  const store = new Map(Object.entries(initialEntries));
  return {
    getItem: (key) => (store.has(key) ? store.get(key) : null),
    setItem: (key, value) => store.set(key, String(value)),
    removeItem: (key) => store.delete(key),
    snapshot: () => Object.fromEntries(store.entries()),
  };
}

function createSimulatedTab(initialWindowName = '', initialStorage = {}) {
  const sessionStorage = createMemoryStorage(initialStorage);
  const win = {
    name: initialWindowName,
    sessionStorage,
    opener: null,
  };
  initializeTabSession(win, sessionStorage);
  return { win, sessionStorage };
}

function simulateTabRefresh(tab) {
  // Browser reload preserves both window.name and sessionStorage for the same tab
  const refreshedWin = {
    name: tab.win.name,
    sessionStorage: tab.sessionStorage,
    opener: null,
  };
  initializeTabSession(refreshedWin, tab.sessionStorage);
  return { win: refreshedWin, sessionStorage: tab.sessionStorage };
}

function simulateDuplicateTab(sourceTab) {
  // Duplicating a tab clones sessionStorage, while window.name resets to ""
  const clonedStorage = createMemoryStorage(sourceTab.sessionStorage.snapshot());
  const duplicatedWin = {
    name: '',
    sessionStorage: clonedStorage,
    opener: null,
  };
  const initResult = initializeTabSession(duplicatedWin, clonedStorage);
  return { win: duplicatedWin, sessionStorage: clonedStorage, initResult };
}

test('decodeJwtPayload decodes userId, sub, and role from URL-safe JWT', () => {
  const token = makeFakeJwt({ sub: 'alice', userId: 42, role: 'BIDDER', exp: 9999999999 });
  const decoded = decodeJwtPayload(token);
  assert.equal(decoded.sub, 'alice');
  assert.equal(decoded.userId, 42);
  assert.equal(decoded.role, 'BIDDER');
});

test('isJwtExpired detects valid, expired, missing-exp, and malformed tokens', () => {
  const nowSec = Math.floor(Date.now() / 1000);
  const validToken = makeFakeJwt({ sub: 'alice', exp: nowSec + 3600 });
  const expiredToken = makeFakeJwt({ sub: 'alice', exp: nowSec - 60 });
  const noExpToken = makeFakeJwt({ sub: 'alice' });

  assert.equal(isJwtExpired(validToken), false);
  assert.equal(isJwtExpired(expiredToken), true);
  assert.equal(isJwtExpired(noExpToken), true);
  assert.equal(isJwtExpired('not.a.jwt'), true);
  assert.equal(isJwtExpired(null), true);
});

test('getDefaultRouteForRole maps ADMIN, SELLER, and BIDDER to role dashboards', () => {
  assert.equal(getDefaultRouteForRole('ADMIN'), '/admin');
  assert.equal(getDefaultRouteForRole('admin'), '/admin');
  assert.equal(getDefaultRouteForRole('SELLER'), '/my-auctions');
  assert.equal(getDefaultRouteForRole('BIDDER'), '/dashboard');
  assert.equal(getDefaultRouteForRole(undefined), '/dashboard');
});

test('TEST 1-8: Three tabs maintain independent ADMIN, BIDDER, and SELLER sessions across logins, refreshes, API tokens, and logouts', () => {
  const nowSec = Math.floor(Date.now() / 1000);
  const adminToken = makeFakeJwt({ sub: 'admin1', userId: 1, role: 'ADMIN', exp: nowSec + 3600 });
  const bidderToken = makeFakeJwt({ sub: 'bidder1', userId: 2, role: 'BIDDER', exp: nowSec + 3600 });
  const sellerToken = makeFakeJwt({ sub: 'seller1', userId: 3, role: 'SELLER', exp: nowSec + 3600 });

  let tab1 = createSimulatedTab();
  let tab2 = createSimulatedTab();
  let tab3 = createSimulatedTab();

  // TEST 1: Tab 1 logs in as ADMIN
  saveTabSession({ token: adminToken, userId: 1, username: 'admin1', role: 'ADMIN' }, tab1.win, tab1.sessionStorage);
  assert.equal(getStoredToken(tab1.win, tab1.sessionStorage), adminToken);
  assert.equal(getStoredUser(tab1.win, tab1.sessionStorage).role, 'ADMIN');
  assert.equal(getDefaultRouteForRole(getStoredUser(tab1.win, tab1.sessionStorage).role), '/admin');

  // TEST 2: Tab 2 logs in as BIDDER
  saveTabSession({ token: bidderToken, userId: 2, username: 'bidder1', role: 'BIDDER' }, tab2.win, tab2.sessionStorage);
  assert.equal(getStoredToken(tab2.win, tab2.sessionStorage), bidderToken);
  assert.equal(getStoredUser(tab2.win, tab2.sessionStorage).role, 'BIDDER');
  assert.equal(getDefaultRouteForRole(getStoredUser(tab2.win, tab2.sessionStorage).role), '/dashboard');

  // TEST 3: Tab 3 logs in as SELLER
  saveTabSession({ token: sellerToken, userId: 3, username: 'seller1', role: 'SELLER' }, tab3.win, tab3.sessionStorage);
  assert.equal(getStoredToken(tab3.win, tab3.sessionStorage), sellerToken);
  assert.equal(getStoredUser(tab3.win, tab3.sessionStorage).role, 'SELLER');
  assert.equal(getDefaultRouteForRole(getStoredUser(tab3.win, tab3.sessionStorage).role), '/my-auctions');

  // TEST 4 & TEST 8: All three tabs retain distinct JWTs and identities simultaneously
  assert.equal(getStoredToken(tab1.win, tab1.sessionStorage), adminToken);
  assert.equal(getStoredToken(tab2.win, tab2.sessionStorage), bidderToken);
  assert.equal(getStoredToken(tab3.win, tab3.sessionStorage), sellerToken);
  assert.equal(getStoredUser(tab1.win, tab1.sessionStorage).username, 'admin1');
  assert.equal(getStoredUser(tab2.win, tab2.sessionStorage).username, 'bidder1');
  assert.equal(getStoredUser(tab3.win, tab3.sessionStorage).username, 'seller1');

  // TEST 5: Refreshing all three tabs preserves each tab's own session
  tab1 = simulateTabRefresh(tab1);
  tab2 = simulateTabRefresh(tab2);
  tab3 = simulateTabRefresh(tab3);
  assert.equal(getStoredToken(tab1.win, tab1.sessionStorage), adminToken);
  assert.equal(getStoredUser(tab1.win, tab1.sessionStorage).role, 'ADMIN');
  assert.equal(getStoredToken(tab2.win, tab2.sessionStorage), bidderToken);
  assert.equal(getStoredUser(tab2.win, tab2.sessionStorage).role, 'BIDDER');
  assert.equal(getStoredToken(tab3.win, tab3.sessionStorage), sellerToken);
  assert.equal(getStoredUser(tab3.win, tab3.sessionStorage).role, 'SELLER');

  // TEST 6: Log out from Tab 2 -> Tabs 1 and 3 remain logged in
  clearTabSession(tab2.win, tab2.sessionStorage);
  assert.equal(getStoredToken(tab2.win, tab2.sessionStorage), null);
  assert.equal(getStoredUser(tab2.win, tab2.sessionStorage), null);
  assert.equal(getStoredToken(tab1.win, tab1.sessionStorage), adminToken);
  assert.equal(getStoredToken(tab3.win, tab3.sessionStorage), sellerToken);

  // TEST 7: Log out from Tab 1 -> Tab 3 remains logged in
  clearTabSession(tab1.win, tab1.sessionStorage);
  assert.equal(getStoredToken(tab1.win, tab1.sessionStorage), null);
  assert.equal(getStoredUser(tab1.win, tab1.sessionStorage), null);
  assert.equal(getStoredToken(tab3.win, tab3.sessionStorage), sellerToken);
  assert.equal(getStoredUser(tab3.win, tab3.sessionStorage).role, 'SELLER');
});

test('TEST 9: Role-based route restrictions enforce ADMIN, BIDDER, and SELLER boundaries', () => {
  // /admin route
  assert.equal(hasRequiredRole('ADMIN', ['ADMIN']), true);
  assert.equal(hasRequiredRole('BIDDER', ['ADMIN']), false);
  assert.equal(hasRequiredRole('SELLER', ['ADMIN']), false);

  // /dashboard, /my-bids, /payments routes
  assert.equal(hasRequiredRole('BIDDER', ['BIDDER', 'ADMIN']), true);
  assert.equal(hasRequiredRole('ADMIN', ['BIDDER', 'ADMIN']), true);
  assert.equal(hasRequiredRole('SELLER', ['BIDDER', 'ADMIN']), false);

  // /my-auctions, /create-auction routes
  assert.equal(hasRequiredRole('SELLER', ['SELLER', 'BIDDER', 'ADMIN']), true);
  assert.equal(hasRequiredRole('BIDDER', ['SELLER', 'BIDDER', 'ADMIN']), true);
  assert.equal(hasRequiredRole('ADMIN', ['SELLER', 'BIDDER', 'ADMIN']), true);
});

test('TEST 10: Opening a fresh tab or duplicating an authenticated tab never inherits existing session', () => {
  const nowSec = Math.floor(Date.now() / 1000);
  const adminToken = makeFakeJwt({ sub: 'admin1', userId: 1, role: 'ADMIN', exp: nowSec + 3600 });

  const sourceTab = createSimulatedTab();
  saveTabSession({ token: adminToken, userId: 1, username: 'admin1', role: 'ADMIN' }, sourceTab.win, sourceTab.sessionStorage);

  // Fresh tab (Ctrl+T) has empty sessionStorage
  const freshTab = createSimulatedTab();
  assert.equal(getStoredToken(freshTab.win, freshTab.sessionStorage), null);
  assert.equal(getStoredUser(freshTab.win, freshTab.sessionStorage), null);

  // Duplicated tab clones sessionStorage, but window.name resets -> inherited session cleared
  const duplicatedTab = simulateDuplicateTab(sourceTab);
  assert.equal(duplicatedTab.initResult.clearedInheritedSession, true);
  assert.equal(getStoredToken(duplicatedTab.win, duplicatedTab.sessionStorage), null);
  assert.equal(getStoredUser(duplicatedTab.win, duplicatedTab.sessionStorage), null);
  assert.equal(duplicatedTab.sessionStorage.getItem(TOKEN_KEY), null);
  assert.equal(duplicatedTab.sessionStorage.getItem(USER_KEY), null);
  assert.equal(duplicatedTab.sessionStorage.getItem(TAB_OWNER_KEY), null);

  // Source tab remains completely unaffected
  assert.equal(getStoredToken(sourceTab.win, sourceTab.sessionStorage), adminToken);
  assert.equal(getStoredUser(sourceTab.win, sourceTab.sessionStorage).role, 'ADMIN');
});

test('resolveApiBaseUrl supports Docker /gateway proxy, explicit URLs, and dynamic LAN hostnames without hardcoded localhost', () => {
  assert.equal(resolveApiBaseUrl('/gateway', undefined), '/gateway');
  assert.equal(resolveApiBaseUrl('/gateway/', undefined), '/gateway');
  assert.equal(resolveApiBaseUrl('/', undefined), '');
  assert.equal(resolveApiBaseUrl('http://192.168.1.50:8000/', undefined), 'http://192.168.1.50:8000');
  assert.equal(
    resolveApiBaseUrl(undefined, { location: { protocol: 'http:', hostname: '192.168.1.50' } }),
    'http://192.168.1.50:8000'
  );
  assert.equal(resolveApiBaseUrl(undefined, undefined), 'http://localhost:8000');
});
