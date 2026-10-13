import { useEffect } from 'react';
import { App as AntdApp } from 'antd';
import { RouterProvider } from 'react-router-dom';
import { router } from './router';

export default function App() {
  const { message } = AntdApp.useApp();
  useEffect(() => {
    const onError = (event: Event) => { if (event instanceof CustomEvent && typeof event.detail === 'string') void message.error(event.detail); };
    window.addEventListener('jixue:request-error', onError);
    return () => window.removeEventListener('jixue:request-error', onError);
  }, [message]);
  return <RouterProvider router={router} future={{ v7_startTransition: true }} />;
}
