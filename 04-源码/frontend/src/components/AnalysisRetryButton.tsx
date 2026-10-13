import { App as AntdApp, Button } from 'antd';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { teacherApi } from '@/api/teacher.api';

export function AnalysisRetryButton({ submissionId }: { submissionId: string }) {
  const { message } = AntdApp.useApp();
  const queryClient = useQueryClient();
  const retry = useMutation({
    mutationFn: () => teacherApi.retryAnalysis(submissionId),
    onSuccess: () => {
      message.success('已重新排队分析，请等待结果');
      for (const key of ['teacher-review-inbox', 'task-submissions', 'teacher-risk-board', 'teacher-submission', 'teacher-analysis-status']) {
        void queryClient.invalidateQueries({ queryKey: [key] });
      }
    },
    onError: (error: Error) => message.error(error.message || '重新分析失败，请重试'),
  });
  return <Button type="link" loading={retry.isPending} onClick={(event) => { event.stopPropagation(); retry.mutate(); }}>重试分析</Button>;
}
