/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,jsx}'],
  darkMode: 'class',
  theme: {
    extend: {
      fontFamily: {
        arabic: ['Cairo', 'system-ui', '-apple-system', 'sans-serif'],
      },
      colors: {
        obsidian: {
          950: '#06060b',
          900: '#0c0d16',
          850: '#121321',
          800: '#181a2c',
        },
        hole: {
          violet: '#7c3aed',
          fuchsia: '#c026d3',
          cyan: '#06b6d4',
        },
      },
      boxShadow: {
        glow: '0 0 36px -8px rgba(124, 58, 237, 0.45)',
        'glow-cyan': '0 0 30px -8px rgba(6, 182, 212, 0.4)',
      },
      animation: {
        'spin-slow': 'spin 12s linear infinite',
        'pulse-soft': 'pulseSoft 3.5s ease-in-out infinite',
        'slide-up': 'slideUp 0.3s ease-out',
        indeterminate: 'indeterminate 1.5s infinite linear',
      },
      keyframes: {
        pulseSoft: {
          '0%, 100%': { opacity: '0.55', transform: 'scale(1)' },
          '50%': { opacity: '0.9', transform: 'scale(1.04)' },
        },
        slideUp: {
          '0%': { opacity: '0', transform: 'translateY(12px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
        indeterminate: {
          '0%': { transform: 'translateX(100%)' },
          '100%': { transform: 'translateX(-100%)' },
        },
      },
    },
  },
  plugins: [],
};
