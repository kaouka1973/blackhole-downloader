import React from 'react';
import ReactDOM from 'react-dom/client';
import App from './App';
import './index.css';

// تسجيل Service Worker لتفعيل وضع التطبيق القابل للتثبيت (PWA)
if (
  'serviceWorker' in navigator &&
  window.location.protocol !== 'capacitor:' &&
  !window.Capacitor?.isNativePlatform?.()
) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').catch(() => {
      // تجاهل أخطاء التسجيل في بيئات التطوير غير المدعومة
    });
  });
}

ReactDOM.createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);
