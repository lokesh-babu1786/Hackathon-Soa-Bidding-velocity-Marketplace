import React from 'react';
import { BrowserRouter as Router, Routes, Route, Navigate, Link, useLocation } from 'react-router-dom';
import { AuthProvider, getDefaultRouteForRole } from './context/AuthContext';
import { hasRequiredRole } from './utils/authSession';
import { useAuth } from './hooks/useAuth';
import { Navbar } from './components/Navbar';
import { Login } from './pages/Login';
import { Register } from './pages/Register';
import { Dashboard } from './pages/Dashboard';
import { AuctionList } from './pages/AuctionList';
import { AuctionDetails } from './pages/AuctionDetails';
import { CreateAuction } from './pages/CreateAuction';
import { EditAuction } from './pages/EditAuction';
import { MyBids } from './pages/MyBids';
import { MyAuctions } from './pages/MyAuctions';
import { PaymentPage } from './pages/PaymentPage';
import { AdminDashboard } from './pages/AdminDashboard';
import { ShieldAlert, ArrowLeft } from 'lucide-react';

export const UnauthorizedAccess = ({ userRole }) => (
  <div className="page-container">
    <div className="error-card">
      <ShieldAlert size={40} color="#f43f5e" />
      <h2>403 — Access Denied</h2>
      <p>
        Your current role (<strong>{userRole || 'GUEST'}</strong>) does not have permission to view this page.
      </p>
      <Link to={getDefaultRouteForRole(userRole)} className="btn-secondary">
        <ArrowLeft size={16} /> Return to Your Dashboard
      </Link>
    </div>
  </div>
);

export const ProtectedRoute = ({ children, allowedRoles }) => {
  const { user, isAuthenticated, loading } = useAuth();
  const location = useLocation();

  if (loading) return null;

  if (!isAuthenticated) {
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  if (!hasRequiredRole(user?.role, allowedRoles)) {
    return <UnauthorizedAccess userRole={user?.role} />;
  }

  return children;
};

export function App() {
  return (
    <AuthProvider>
      <Router>
        <div className="app-layout">
          <Navbar />
          <main className="main-content">
            <Routes>
              {/* Public Routes */}
              <Route path="/" element={<Navigate to="/auctions" replace />} />
              <Route path="/auctions" element={<AuctionList />} />
              <Route path="/auctions/:id" element={<AuctionDetails />} />
              <Route path="/login" element={<Login />} />
              <Route path="/register" element={<Register />} />

              {/* Protected Routes with Role Enforcement */}
              <Route
                path="/dashboard"
                element={
                  <ProtectedRoute allowedRoles={['BIDDER', 'ADMIN']}>
                    <Dashboard />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/create-auction"
                element={
                  <ProtectedRoute allowedRoles={['SELLER', 'BIDDER', 'ADMIN']}>
                    <CreateAuction />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/edit-auction/:id"
                element={
                  <ProtectedRoute allowedRoles={['SELLER', 'BIDDER', 'ADMIN']}>
                    <EditAuction />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/my-bids"
                element={
                  <ProtectedRoute allowedRoles={['BIDDER', 'ADMIN']}>
                    <MyBids />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/my-auctions"
                element={
                  <ProtectedRoute allowedRoles={['SELLER', 'BIDDER', 'ADMIN']}>
                    <MyAuctions />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/payments"
                element={
                  <ProtectedRoute allowedRoles={['BIDDER', 'ADMIN']}>
                    <PaymentPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboard />
                  </ProtectedRoute>
                }
              />

              {/* Catch-all */}
              <Route path="*" element={<Navigate to="/auctions" replace />} />
            </Routes>
          </main>
        </div>
      </Router>
    </AuthProvider>
  );
}

export default App;
