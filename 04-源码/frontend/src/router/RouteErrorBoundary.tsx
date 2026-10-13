import { Button, Result, Space, Typography } from 'antd';
import { isRouteErrorResponse, useRouteError } from 'react-router-dom';
import { isChunkLoadError } from './chunkLoadRecovery';

function getErrorMessage(error: unknown) {
  if (isRouteErrorResponse(error)) {
    return `${error.status} ${error.statusText}`;
  }

  if (error instanceof Error && error.message) {
    return error.message;
  }

  if (typeof error === 'string' && error) {
    return error;
  }

  return '未知错误';
}

export function RouteErrorBoundary() {
  const error = useRouteError();
  const isRecoverableChunkError = isChunkLoadError(error);
  const title = isRecoverableChunkError ? '页面资源已更新或加载中断' : '页面加载失败';
  const subTitle = isRecoverableChunkError
    ? '服务器上的前端资源可能刚刚发布完成，或当前网络中断了懒加载分包请求。刷新页面后通常可以恢复。'
    : '当前页面在渲染过程中发生异常。请刷新页面后重试，若问题持续存在再继续排查接口或数据异常。';

  return (
    <div style={{ minHeight: '100vh', display: 'grid', placeItems: 'center', padding: 24 }}>
      <Result
        status={isRecoverableChunkError ? 'warning' : 'error'}
        title={title}
        subTitle={subTitle}
        extra={(
          <Space wrap>
            <Button type="primary" onClick={() => window.location.reload()}>
              刷新页面
            </Button>
            <Button onClick={() => window.location.assign('/login')}>
              返回登录页
            </Button>
          </Space>
        )}
      >
        <Typography.Paragraph style={{ marginBottom: 0 }}>
          <Typography.Text type="secondary">
            错误详情：{getErrorMessage(error)}
          </Typography.Text>
        </Typography.Paragraph>
      </Result>
    </div>
  );
}
