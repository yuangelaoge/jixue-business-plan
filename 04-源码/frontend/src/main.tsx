import React from 'react';
import ReactDOM from 'react-dom/client';
import { ConfigProvider, App as AntdApp } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { QueryClientProvider } from '@tanstack/react-query';
import App from './App';
import { queryClient } from './lib/queryClient';
import './styles/tokens.css';

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <ConfigProvider
      locale={zhCN}
      theme={{
        token: {
          colorPrimary: '#183D35',
          colorLink: '#183D35',
          colorSuccess: '#387254',
          colorWarning: '#9E5A22',
          colorError: '#B74336',
          colorText: '#101815',
          colorTextSecondary: '#667068',
          colorBorder: '#D8DBCF',
          colorBgContainer: '#FEFDF8',
          colorBgElevated: '#FEFDF8',
          borderRadius: 8,
          fontFamily:
            '"Noto Sans SC", "PingFang SC", "Microsoft YaHei", sans-serif',
        },
        components: {
          Button: { primaryShadow: 'none', controlHeight: 38 },
          Input: { activeShadow: '0 0 0 3px rgb(24 61 53 / 8%)' },
          Modal: { borderRadiusLG: 16 },
        },
      }}
    >
      <AntdApp>
        <QueryClientProvider client={queryClient}>
          <App />
        </QueryClientProvider>
      </AntdApp>
    </ConfigProvider>
  </React.StrictMode>,
);
