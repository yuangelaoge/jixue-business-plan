import { Alert, Button } from 'antd';

export function DataLoadError({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  return <Alert type="error" showIcon message="页面数据加载失败" description={error instanceof Error ? error.message : '请稍后重试'} action={<Button onClick={onRetry}>重新加载</Button>} />;
}
